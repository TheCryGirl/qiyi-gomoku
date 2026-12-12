package com.qiyi.board.engine;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.GameRules;

import java.io.File;

/**
 * 引擎装配入口：把两个真实引擎挂到 {@link EngineRegistry} 上。
 *
 * <p>这是本轮补上的「初始化挂载点」。上一轮只有接口、没有任何地方调用
 * {@link EngineRegistry#install}，界面因此永远显示「引擎未接入」。
 * 现在界面在启动时调用 {@link #installAll}，挂载失败也不会中断界面 ——
 * 失败的引擎保留 {@link EngineRegistry} 的不可用占位，并给出可读原因。
 *
 * <h2>可执行文件位置</h2>
 * 两个引擎是 PIE 可执行文件，放在 {@code jniLibs/arm64-v8a/}，
 * 安装后位于 {@link ApplicationInfo#nativeLibraryDir} ——
 * 这是 Android 上唯一保证有执行权限的目录。
 * <b>文件名约定</b>：Android 只会解压形如 {@code lib*.so} 的文件到该目录，
 * 因此引擎必须打成 {@code libpikafish.so} / {@code librapfi.so}（扩展名是 .so 但内容是 ELF 可执行文件）。
 */
public final class EngineInstaller {

    private static final String TAG = "EngineInstaller";

    /** Pikafish 可执行文件名（Android 只解压 lib*.so）。 */
    public static final String PIKAFISH_LIB = "libpikafish.so";
    /** Rapfi 可执行文件名。 */
    public static final String RAPFI_LIB = "librapfi.so";

    private EngineInstaller() {
    }

    /** 挂载结果，供界面显示。 */
    public static final class Installed {
        private final String pikafishStatus;
        private final String rapfiStatus;

        Installed(String pikafishStatus, String rapfiStatus) {
            this.pikafishStatus = pikafishStatus;
            this.rapfiStatus = rapfiStatus;
        }

        public String pikafishStatus() {
            return pikafishStatus;
        }

        public String rapfiStatus() {
            return rapfiStatus;
        }

        public boolean anyAvailable() {
            return EngineRegistry.hasEngine(BoardKind.XIANGQI)
                    || EngineRegistry.hasEngine(BoardKind.GOMOKU);
        }
    }

    /**
     * 装配两个引擎。必须在引擎数据（权重/配置）已安装到 filesDir 之后调用。
     */
    public static Installed installAll(Context context) {
        ApplicationInfo info = context.getApplicationInfo();
        File nativeDir = new File(info.nativeLibraryDir);
        EngineAssets assets = new EngineAssets(context);

        File pikafishExe = new File(nativeDir, PIKAFISH_LIB);
        File rapfiExe = new File(nativeDir, RAPFI_LIB);

        PikafishEngine pikafish = new PikafishEngine(pikafishExe, assets.pikafishDir(),
                assets.pikafishNnue());
        RapfiEngine rapfi = new RapfiEngine(rapfiExe, assets.rapfiDir(), GameRules.GOMOKU_SIZE);

        String pikafishStatus;
        if (pikafish.isAvailable()) {
            EngineRegistry.install(pikafish);
            pikafishStatus = "可用";
        } else {
            pikafishStatus = pikafish.unavailableReason();
            Log.w(TAG, "Pikafish 不可用: " + pikafishStatus);
        }

        String rapfiStatus;
        if (rapfi.isAvailable()) {
            EngineRegistry.install(rapfi);
            rapfiStatus = "可用";
        } else {
            rapfiStatus = rapfi.unavailableReason();
            Log.w(TAG, "Rapfi 不可用: " + rapfiStatus);
        }

        return new Installed(pikafishStatus, rapfiStatus);
    }
}
