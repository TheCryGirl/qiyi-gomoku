package com.qiyi.board.view;

/** Width of a separate landscape board; zero selects the single scrolling layout. */
final class TableSize {
    private TableSize() {}

    static int boardColumn(int width, int height, float density, float aspect) {
        if (width < 600 * density || width <= height) return 0;
        int fit = Math.min(Math.round(height / aspect), width - Math.round(320 * density));
        return fit >= 240 * density ? fit : 0;
    }
}
