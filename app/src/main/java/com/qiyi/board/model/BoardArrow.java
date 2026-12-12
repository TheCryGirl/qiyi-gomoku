package com.qiyi.board.model;

import java.util.Objects;

/**
 * 一条棋盘标注：落在两个交叉点（或格点）之间的箭头，可带文字标签。
 *
 * <p>为后续「引擎推荐着法」预留的真实数据结构：给定起点和终点坐标即可绘制，
 * 不依赖任何引擎实现，也不产生任何评分或胜率数字。
 */
public final class BoardArrow {

    private final int fromRow;
    private final int fromCol;
    private final int toRow;
    private final int toCol;
    private final String label;
    private final int colorArgb;

    /**
     * @param label    箭头旁显示的文字，可为 {@code null}（不显示）
     * @param colorArgb ARGB 颜色，绘制方决定如何使用
     */
    public BoardArrow(int fromRow, int fromCol, int toRow, int toCol,
                      String label, int colorArgb) {
        this.fromRow = fromRow;
        this.fromCol = fromCol;
        this.toRow = toRow;
        this.toCol = toCol;
        this.label = label;
        this.colorArgb = colorArgb;
    }

    public int fromRow() {
        return fromRow;
    }

    public int fromCol() {
        return fromCol;
    }

    public int toRow() {
        return toRow;
    }

    public int toCol() {
        return toCol;
    }

    public String label() {
        return label;
    }

    public int colorArgb() {
        return colorArgb;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BoardArrow)) {
            return false;
        }
        BoardArrow other = (BoardArrow) o;
        return fromRow == other.fromRow && fromCol == other.fromCol
                && toRow == other.toRow && toCol == other.toCol
                && colorArgb == other.colorArgb
                && Objects.equals(label, other.label);
    }

    @Override
    public int hashCode() {
        return Objects.hash(fromRow, fromCol, toRow, toCol, label, colorArgb);
    }

    @Override
    public String toString() {
        return "(" + fromRow + "," + fromCol + ")->(" + toRow + "," + toCol + ")"
                + (label == null ? "" : " " + label);
    }
}
