package com.qiyi.board.engine;

import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一个外部引擎进程的封装：启动、按行写命令、按行读 stdout、单独消费 stderr、优雅停止。
 *
 * <h2>为什么是 ProcessBuilder 而不是 JNI</h2>
 * 两个引擎上游都产出「读 stdin 写 stdout」的可执行文件，且
 * {@code nativeLibraryDir} 是 Android 上<b>唯一</b>保证有执行权限的目录。
 * 把它们作为 PIE 可执行文件放进 {@code jniLibs}（安装后即 {@code nativeLibraryDir}），
 * 用 {@link ProcessBuilder} 启动是改动最小的路径。
 * <b>绝不</b>从 {@code filesDir}/{@code assets} exec —— 那里受 W^X 限制。
 *
 * <h2>stdout / stderr 都必须消费</h2>
 * <b>协议输出的是 stdout</b>：Rapfi 的 {@code MESSAGEL}/{@code ERRORL} 都走
 * {@code sync_cout()}（{@code core/iohelper.h:66}、{@code :69}），
 * Pikafish 也走 {@code sync_cout}。因此<b>两条流都要解析错误前缀</b>，
 * 不能只在 stderr 里找错误。
 * <p>两条流都必须读干，否则管道缓冲区写满后子进程会<b>阻塞死锁</b> ——
 * 即使 stderr 平常没内容，也存在被引擎或运行时写入的可能。
 *
 * <h2>停止语义</h2>
 * 两个引擎的停止都是<b>异步</b>的：Pikafish 的 {@code stop} 只置位
 * （{@code src/engine.cpp:134}），Rapfi 的 {@code STOP} 同样只置位
 * （{@code searchengine.h:197}）。因此 {@link #stop()} 只负责「发停止命令 + 限时等待 + 必要时强杀」，
 * 调用方仍必须靠 requestToken 丢弃迟到输出。
 */
public final class EngineProcess {

    private static final String TAG = "EngineProcess";
    /** 等待引擎正常退出的时间；超时则强杀，避免留下失控进程。 */
    private static final long DESTROY_GRACE_MS = 2_000;

    /**
     * 收到一行输出时的回调。在读取线程上触发，调用方负责切线程。
     *
     * <p>刻意只有<b>一个</b>抽象方法，这样可以用 lambda 直接赋值
     * （早期版本写了两个方法却用两参数 lambda 赋值，无法编译）。
     */
    public interface LineListener {
        /** @param fromStdErr true 表示该行来自 stderr（协议输出在 stdout）。 */
        void onLine(String line, boolean fromStdErr);
    }

    /** 进程退出回调，可选。 */
    public interface ExitListener {
        /** {@code exitCode} 为 -1 表示被强制终止或等待被打断。 */
        void onExit(int exitCode);
    }

    /** 写命令用的锁：stop 线程发停止命令可能与工作线程写命令撞车，必须串行化。 */
    private final Object writeLock = new Object();

    private final File executable;
    private final File workingDirectory;
    private volatile LineListener listener;
    private volatile ExitListener exitListener;

    private Process process;
    private BufferedWriter stdin;
    private Thread stdoutThread;
    private Thread stderrThread;
    private final AtomicBoolean running = new AtomicBoolean(false);
    /** 已进入收尾流程（stop/destroyNow）：此时写命令失败是预期行为，不该吵。 */
    private final AtomicBoolean closing = new AtomicBoolean(false);
    private volatile int exitCode = Integer.MIN_VALUE;

    /**
     * @param executable       引擎可执行文件（应位于 {@code nativeLibraryDir}）
     * @param workingDirectory 进程工作目录；Rapfi 需要它来找到 config.toml 与权重
     * @param listener         输出回调；可传 {@code null}，随后用
     *                         {@link #setLineListener(LineListener)} 设置
     */
    public EngineProcess(File executable, File workingDirectory, LineListener listener) {
        this.executable = executable;
        this.workingDirectory = workingDirectory;
        this.listener = listener;
    }

    /** 替换输出回调。必须在 {@link #start()} 之前调用，否则会漏掉早期输出。 */
    public void setLineListener(LineListener listener) {
        this.listener = listener;
    }

    /** 设置退出回调（可选）。 */
    public void setExitListener(ExitListener listener) {
        this.exitListener = listener;
    }

    /** 启动进程。失败时抛出带可读原因的异常，调用方应原样展示，不做静默回退。 */
    public void start() throws IOException {
        if (running.get()) {
            throw new IllegalStateException("进程已在运行");
        }
        if (executable == null || !executable.isFile()) {
            throw new IOException("引擎可执行文件不存在：" + executable);
        }
        if (!executable.canExecute()) {
            throw new IOException("引擎可执行文件没有执行权限（必须位于 nativeLibraryDir）："
                    + executable);
        }
        ProcessBuilder builder = new ProcessBuilder(executable.getAbsolutePath());
        if (workingDirectory != null && workingDirectory.isDirectory()) {
            builder.directory(workingDirectory);
        }
        // 注意：不合并 stderr 到 stdout。两者格式不同（Rapfi 的 ERROR/MESSAGE 走 stderr），
        // 合并后无法区分「引擎输出」与「诊断信息」，容易把错误行当成结果解析。
        builder.redirectErrorStream(false);

        process = builder.start();
        running.set(true);
        exitCode = Integer.MIN_VALUE;
        stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(),
                StandardCharsets.UTF_8));

        stdoutThread = new Thread(() -> pump(process.getInputStream(), false), "engine-stdout");
        stderrThread = new Thread(() -> pump(process.getErrorStream(), true), "engine-stderr");
        stdoutThread.setDaemon(true);
        stderrThread.setDaemon(true);
        stdoutThread.start();
        stderrThread.start();

        Thread waiter = new Thread(this::awaitExit, "engine-waiter");
        waiter.setDaemon(true);
        waiter.start();
    }

    private void pump(InputStream stream, boolean fromStdErr) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                LineListener l = listener;
                if (l != null) {
                    l.onLine(line, fromStdErr);
                }
            }
        } catch (IOException e) {
            // 进程被杀时读流会抛异常，属正常收尾
            Log.d(TAG, "输出流结束(" + (fromStdErr ? "stderr" : "stdout") + "): " + e.getMessage());
        }
    }

    private void awaitExit() {
        Process p = process;
        if (p == null) {
            return;
        }
        int code;
        try {
            code = p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            code = -1;
        }
        exitCode = code;
        running.set(false);
        ExitListener l = exitListener;
        if (l != null) {
            l.onExit(code);
        }
    }

    /** 写一行命令（自动补换行并 flush）。进程已结束或写失败时返回 false。 */
    public boolean send(String command) {
        BufferedWriter writer = stdin;
        // 收尾阶段（stop() 关掉 stdin 之后）仍在写的命令属于正常竞态，不必记成告警
        if (!running.get() || closing.get() || writer == null) {
            return false;
        }
        // 串行化：stop 线程与工作线程可能同时写同一个 writer
        synchronized (writeLock) {
            try {
                writer.write(command);
                writer.write('\n');
                writer.flush();
                return true;
            } catch (IOException e) {
                if (closing.get() || !running.get()) {
                    Log.d(TAG, "进程正在收尾，丢弃命令: " + command);
                } else {
                    Log.w(TAG, "写入引擎失败: " + command, e);
                }
                return false;
            }
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    /** 进程退出码；尚未退出返回 {@link Integer#MIN_VALUE}。 */
    public int exitCode() {
        return exitCode;
    }

    /**
     * 停止：先尝试关闭 stdin（让引擎读到 EOF 自行退出），限时等待，超时强杀。
     *
     * <p>调用方如需协议级停止（UCI {@code stop} / Rapfi {@code STOP}），
     * 应先自行 {@link #send(String)}，再调用本方法 —— 分开是因为
     * 「请求停止」与「确保进程回收」是两件事。
     */
    public void stop() {
        Process p = process;
        if (p == null) {
            return;
        }
        closing.set(true);
        if (!p.isAlive()) {
            running.set(false);
            return;
        }
        try {
            if (stdin != null) {
                stdin.close();
            }
        } catch (IOException ignored) {
            // 关不掉也无妨，下面还有强杀兜底
        }
        try {
            if (!p.waitFor(DESTROY_GRACE_MS, TimeUnit.MILLISECONDS)) {
                Log.w(TAG, "引擎未在 " + DESTROY_GRACE_MS + "ms 内退出，强制终止");
                p.destroy();
                if (!p.waitFor(DESTROY_GRACE_MS, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
        } finally {
            running.set(false);
        }
    }

    /** 强制终止（生命周期收尾用；只作用于本 App 自己启动的进程）。 */
    public void destroyNow() {
        closing.set(true);
        Process p = process;
        if (p != null) {
            try {
                if (stdin != null) {
                    stdin.close();
                }
            } catch (IOException ignored) {
                // 忽略
            }
            p.destroyForcibly();
        }
        running.set(false);
    }
}
