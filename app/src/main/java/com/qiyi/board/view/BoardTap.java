package com.qiyi.board.view;

/** 只接受同一次单指按下、抬起命中同一交叉点的轻触。一次越界滑动不能靠滑回原处恢复。 */
final class BoardTap {
    private final float slopSquared;
    private BoardFrame downFrame;
    private int[] downCell;
    private int pointer;
    private float downX, downY;

    BoardTap(float touchSlop) {
        slopSquared = touchSlop * touchSlop;
    }

    void down(BoardFrame frame, int id, float x, float y) {
        downFrame = frame;
        downCell = frame.locate(x, y);
        pointer = id;
        downX = x;
        downY = y;
    }

    void move(int id, float x, float y) {
        if (downCell == null) return;
        float dx = x - downX, dy = y - downY;
        if (id != pointer || dx * dx + dy * dy > slopSquared) cancel();
    }

    int[] up(BoardFrame frame, int id, float x, float y) {
        // 快速滑动可能没有单独的 MOVE；按下后重排或翻转也不能沿用原坐标。
        move(id, x, y);
        int[] start = downCell;
        boolean sameFrame = frame == downFrame;
        cancel();
        if (start == null || !sameFrame) return null;
        int[] end = frame.locate(x, y);
        return end != null && end[0] == start[0] && end[1] == start[1] ? end : null;
    }

    void cancel() {
        downCell = null;
        downFrame = null;
    }
}
