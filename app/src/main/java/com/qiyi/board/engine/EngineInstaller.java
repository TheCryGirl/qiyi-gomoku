package com.qiyi.board.engine;

import android.content.Context;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.GameRules;
import java.io.File;

/** Each screen owns its bridge. A late startup must not replace another screen's engine. */
public final class EngineInstaller {
    private EngineInstaller() {}

    public static EngineBridge create(Context context, BoardKind kind) {
        return create(kind, new File(context.getApplicationInfo().nativeLibraryDir),
                new EngineAssets(context).engineRoot());
    }

    static EngineBridge create(BoardKind kind, File nativeDir, File root) {
        // Only the APK native directory contains executable files. The data root is never executable.
        if (kind == BoardKind.GOMOKU) {
            return new RapfiEngine(new File(nativeDir, "librapfi.so"),
                    new File(root, EngineAssets.RAPFI_DIR), GameRules.GOMOKU_SIZE);
        }
        File data = new File(root, EngineAssets.PIKAFISH_DIR);
        return new PikafishEngine(new File(nativeDir, "libpikafish.so"), data,
                new File(data, EngineAssets.PIKAFISH_NNUE_FILE));
    }
}
