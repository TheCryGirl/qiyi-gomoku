package com.qiyi.board.result;

import java.util.function.Consumer;

/** UI-thread only. Merge every candidate immediately, but paint a burst only once per frame. */
public final class AnalysisFrames {
    private final Consumer<Runnable> postFrame;
    private final Runnable draw;
    private Runnable pending;

    public AnalysisFrames(Consumer<Runnable> postFrame, Runnable draw) {
        this.postFrame = postFrame;
        this.draw = draw;
    }

    public void request() {
        if (pending != null) return;
        pending = new Runnable() {
            @Override public void run() {
                if (pending != this) return;
                pending = null;
                draw.run();
            }
        };
        postFrame.accept(pending);
    }

    /** The terminal or reset path paints synchronously. Ignore any queued older callback. */
    public void cancel() {
        pending = null;
    }
}
