package com.qiyi.board.view;

import com.qiyi.board.model.Board;

/**
 * 棋盘坐标接口：视图只负责把行列号映射为像素，交互回调只回传行列号，
 * UI 层不直接做坐标换算。
 */
public interface BoardGeometry {

    /** 该行列交叉点（象棋为落点中心）在视图内的 X 像素。 */
    float centerX(int col);

    /** 该行列交叉点（象棋为落点中心）在视图内的 Y 像素。 */
    float centerY(int row);

    /** 相邻交叉点的像素间距。 */
    float cellSize();

    /**
     * 把视图内坐标反解为最近的棋盘位置。
     *
     * @return 长度为 2 的数组 {row, col}；落在棋盘外太远时返回 {@code null}
     */
    int[] locate(float x, float y);

    /** 棋盘行列对应的中文坐标文字，如象棋「红炮二」这类标注之外的简洁形式。 */
    String coordinateLabel(int row, int col, Board board);
}
