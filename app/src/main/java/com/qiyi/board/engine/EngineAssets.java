package com.qiyi.board.engine;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;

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
        String error = AssetRepair.ensure(engineRoot(), manifest, assets::open, listener);
        if (listener != null) listener.onFinished(error == null, error == null ? "引擎资源已校验" : error);
        return error;
    }
}
