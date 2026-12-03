package com.qiyi.board.engine;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 把 APK 内的引擎数据（权重 / 配置）从 {@code assets} 首次复制到 {@code filesDir}。
 *
 * <h2>为什么必须复制</h2>
 * <ul>
 *   <li>可执行文件本体放在 {@code jniLibs}，安装后位于 {@code nativeLibraryDir}，
 *       那里是<b>唯一</b>保证有执行权限的位置，因此引擎二进制从那里启动。</li>
 *   <li>但权重等数据不能只留在 assets 里 —— Pikafish 需要 {@code EvalFile} 的
 *       <b>绝对路径</b>（{@code src/nnue/network.cpp} 走文件系统读取），
 *       Rapfi 也走普通文件读取。所以要把它们落到 {@code filesDir} 下的真实文件。</li>
 * </ul>
 *
 * <h2>安全约定</h2>
 * <b>绝不</b>从 {@code filesDir} 或 {@code assets} 执行任何文件 ——
 * Android 10+ 对应用数据目录有 W^X 限制，那里 exec 会失败。
 * 本类只写数据文件，从不设置可执行位，也从不 exec。
 *
 * <h2>资源目录契约（与原生 Worker 对齐）</h2>
 * <pre>
 * assets/nnue/pikafish.nnue          → filesDir/engine/pikafish/pikafish.nnue
 * assets/rapfi/&lt;config.toml&gt;         → filesDir/engine/rapfi/&lt;config.toml&gt;
 * assets/rapfi/&lt;权重文件&gt;            → filesDir/engine/rapfi/&lt;权重文件&gt;
 * </pre>
 * Rapfi 解压目录同时作为进程工作目录（cwd），因为其
 * {@code getModelFullPath()}（{@code command/command.cpp:140-165}）会按
 * 「当前工作目录 → 配置文件所在目录 → 二进制所在目录」顺序找权重。
 */
public final class EngineAssets {

    private static final String TAG = "EngineAssets";

    /** Pikafish 权重在 assets 下的路径。 */
    public static final String PIKAFISH_NNUE_ASSET = "nnue/pikafish.nnue";
    /** Pikafish 权重落盘后的文件名（与 {@code EvalFileDefaultName} 一致）。 */
    public static final String PIKAFISH_NNUE_FILE = "pikafish.nnue";
    /** Rapfi 数据在 assets 下的目录。 */
    public static final String RAPFI_ASSET_DIR = "rapfi";
    /** Rapfi 数据落盘目录名（相对 {@code filesDir/engine}）。 */
    public static final String RAPFI_DIR = "rapfi";
    /** Pikafish 数据落盘目录名（相对 {@code filesDir/engine}）。 */
    public static final String PIKAFISH_DIR = "pikafish";

    /**
     * 进度回调，用于界面显示「正在准备引擎数据」。回调在调用线程（非主线程）触发。
     *
     * <p>刻意设计成只有<b>一个</b>抽象方法，这样可以用 lambda 直接赋值；
     * 结束通知通过 {@link #onFinished} 的默认实现单独承载。
     */
    public interface ProgressListener {
        /**
         * @param fileName 当前处理的文件（落盘相对路径）
         * @param index    第几个（从 1 开始）
         * @param total    总数
         */
        void onProgress(String fileName, int index, int total);

        /** 全部结束。默认空实现，便于只关心进度的调用方直接写 lambda。 */
        default void onFinished(boolean ok, String message) {
            // 默认不处理
        }
    }

    private final Context appContext;

    public EngineAssets(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /** 引擎数据根目录：{@code filesDir/engine}。 */
    public File engineRoot() {
        return new File(appContext.getFilesDir(), "engine");
    }

    /** Pikafish 数据目录。 */
    public File pikafishDir() {
        return new File(engineRoot(), PIKAFISH_DIR);
    }

    /** Rapfi 数据目录（同时作为进程工作目录）。 */
    public File rapfiDir() {
        return new File(engineRoot(), RAPFI_DIR);
    }

    /** Pikafish 权重的绝对路径（无论是否存在都返回该路径）。 */
    public File pikafishNnue() {
        return new File(pikafishDir(), PIKAFISH_NNUE_FILE);
    }

    /**
     * 是否需要复制。
     *
     * <p>判据是<b>按清单逐项校验</b>（存在 + 大小 + SHA-256），而不是「有没有非空文件」——
     * 后者会让「权重缺失但配置存在」或「上次复制被截断」蒙混过关，直到真机搜索才失败。
     * 清单不一致（含 App 升级换了权重版本）即重装。
     */
    public boolean needsInstall() {
        return !verify().ok();
    }

    /** 按清单给出当前资源状态，供界面显示可读原因。 */
    public EngineManifest.Status verify() {
        EngineManifest manifest = EngineManifest.load(appContext.getAssets());
        return manifest.verify(engineRoot());
    }

    /**
     * 同步执行复制。调用方应放在工作线程。
     *
     * <p>逐项：写 {@code .part} → 校验大小与 SHA-256 → 原子改名覆盖。
     * 任何一步失败都会删掉 {@code .part} 并返回可读原因，<b>不会</b>留下半个文件冒充就绪；
     * 下次启动会因为清单校验不通过而自动重试。
     *
     * @return 失败原因；成功返回 {@code null}
     */
    public String install(ProgressListener listener) {
        AssetManager assets = appContext.getAssets();
        EngineManifest manifest = EngineManifest.load(assets);
        List<EngineManifest.Entry> entries = manifest.entries();
        if (entries.isEmpty()) {
            String msg = "assets 里没有任何引擎资源条目（缺少 " + EngineManifest.ASSET_PATH
                    + " 且默认项也为空）。APK 尚未包含引擎权重与配置。";
            notifyFinished(listener, false, msg);
            return msg;
        }

        int total = entries.size();
        int index = 0;
        for (EngineManifest.Entry entry : entries) {
            index++;
            notifyProgress(listener, entry.target(), index, total);
            String error = copyEntry(assets, entry);
            if (error != null) {
                notifyFinished(listener, false, error);
                return error;
            }
        }

        // 复制完成后按清单整体复验一次，避免「每项都写成功但整体不一致」
        EngineManifest.Status status = manifest.verify(engineRoot());
        if (!status.ok()) {
            String msg = "资源复制后复验未通过：" + status.reason();
            notifyFinished(listener, false, msg);
            return msg;
        }
        if (!manifest.fromAssets()) {
            notifyFinished(listener, true,
                    "引擎数据已写入（共 " + total + " 个文件）。注意：APK 内没有 "
                            + EngineManifest.ASSET_PATH + "（只会走到这里当清单读取失败时），"
                            + "本次未能按清单校验完整性。");
            return null;
        }
        notifyFinished(listener, true, "引擎数据已就绪并校验通过（共 " + total + " 个文件）");
        return null;
    }

    /** 复制并校验一个清单项。 */
    private String copyEntry(AssetManager assets, EngineManifest.Entry entry) {
        File target = new File(engineRoot(), entry.target());
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return "无法创建目录：" + parent.getAbsolutePath();
        }
        File tmp = new File(target.getAbsolutePath() + ".part");
        try (InputStream in = assets.open(entry.asset());
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            out.flush();
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return "复制 assets/" + entry.asset() + " 失败：" + e.getMessage();
        }

        // 先校验再改名：避免把损坏内容替换掉可能还可用的旧文件
        if (entry.bytes() > 0 && tmp.length() != entry.bytes()) {
            long actual = tmp.length();
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return "assets/" + entry.asset() + " 大小不符（期望 " + entry.bytes()
                    + "，实际 " + actual + "）";
        }
        if (!entry.sha256().isEmpty()) {
            String actual = EngineManifest.sha256(tmp);
            if (actual == null || !actual.equalsIgnoreCase(entry.sha256())) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return "assets/" + entry.asset() + " 校验和不符（期望 " + entry.sha256()
                        + "，实际 " + actual + "）";
            }
        }
        if (target.exists() && !target.delete()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return "无法覆盖已存在的文件：" + target.getAbsolutePath();
        }
        if (!tmp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return "无法重命名到目标文件：" + target.getAbsolutePath();
        }
        Log.i(TAG, "已安装 " + entry.asset() + " → " + target.getAbsolutePath()
                + "（" + target.length() + " 字节）");
        return null;
    }

    private static void notifyProgress(ProgressListener l, String name, int index, int total) {
        if (l != null) {
            l.onProgress(name, index, total);
        }
    }

    private static void notifyFinished(ProgressListener l, boolean ok, String message) {
        if (l != null) {
            l.onFinished(ok, message);
        }
    }
}
