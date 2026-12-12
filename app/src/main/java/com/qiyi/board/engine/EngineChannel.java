package com.qiyi.board.engine;

import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 一条<b>长驻</b>引擎管道：一个 {@link EngineProcess} 加一个输出行队列。
 *
 * <h2>为什么需要这一层</h2>
 * 复用引擎进程（保留置换表）以后，「进程」与「一轮搜索」不再一一对应：
 * 同一进程会先后服务多轮，中途还要在轮间排空旧输出。把「读行」抽象成带超时的队列，
 * 才能实现「等握手标记」「停止后排空旧终局行」「轮间就绪屏障」这些同步点。
 *
 * <h2>队列刻意不设上限</h2>
 * 早期实现用 4096 的有界队列，队满时丢弃新行。对高频 {@code info} 行无害，
 * 但一旦把 {@code bestmove} / Rapfi 的落子坐标丢掉，本轮就永远等不到终局行，
 * 只能靠看门狗超时收场，进程也随之失步。这里改为无界队列：消费端（本轮解析或停止后的排空）
 * 一直在读，正常不会积压；宁可多占几 MB，也不丢终局行。
 */
public final class EngineChannel {

    /** 一行输出。 */
    public static final class Line {
        private final String text;
        private final boolean fromStdErr;

        Line(String text, boolean fromStdErr) {
            this.text = text;
            this.fromStdErr = fromStdErr;
        }

        /** 该行文本（不含换行）。 */
        public String text() {
            return text;
        }

        /** 是否来自 stderr（协议正文走 stdout）。 */
        public boolean fromStdErr() {
            return fromStdErr;
        }
    }

    private final EngineProcess process;
    private boolean closed;
    private final BlockingQueue<Line> queue = new LinkedBlockingQueue<>();

    /** @param process 尚未启动的引擎进程；构造后必须调用 {@link #open()} */
    public EngineChannel(EngineProcess process) {
        if (process == null) {
            throw new IllegalArgumentException("process 不能为 null");
        }
        this.process = process;
    }

    /** 挂上读行回调并启动进程。失败时抛 {@link IOException}，调用方原样展示原因。 */
    public synchronized void open() throws IOException {
        if (closed) throw new IOException("引擎已释放，取消本次启动");
        process.setLineListener((text, fromStdErr) -> queue.offer(new Line(text, fromStdErr)));
        process.start();
    }

    /** 写一行命令；进程已结束或写入失败返回 {@code false}。 */
    public boolean send(String command) {
        return process.send(command);
    }

    /**
     * 取一行输出。
     *
     * @param timeoutMillis 最长等待时间
     * @return 超时（或线程被中断）返回 {@code null}
     */
    public Line poll(long timeoutMillis) {
        try {
            return queue.poll(Math.max(1, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** 进程是否仍在运行。 */
    public boolean isAlive() {
        return process.isRunning();
    }

    /** 进程退出码；未退出为 {@link Integer#MIN_VALUE}。 */
    public int exitCode() {
        return process.exitCode();
    }

    /** 丢弃尚未被消费的输出（冷重启前清掉残留，避免带进下一轮）。 */
    public void clearPendingOutput() {
        queue.clear();
    }

    /**
     * 回收进程：先关 stdin 让引擎读到 EOF 自行退出，限时等待，超时强杀。
     *
     * <p>调用方应先用协议命令（UCI {@code quit} / Rapfi {@code END}）请求退出，
     * 这样引擎能自己收尾；本方法只是兜底。
     */
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        process.stop();
    }

    /** 立即强杀（只在收尾兜底时用）。 */
    public synchronized void destroyNow() {
        closed = true;
        process.destroyNow();
    }
}