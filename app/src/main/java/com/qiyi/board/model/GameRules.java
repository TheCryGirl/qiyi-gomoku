package com.qiyi.board.model;

/**
 * 棋种规则常量。这里只描述“棋盘几何”，不包含任何搜索或胜负引擎。
 */
public final class GameRules {

    private GameRules() {
    }

    /** 五子棋：15×15 交叉点。 */
    public static final int GOMOKU_SIZE = 15;

    /** 象棋：9 列（纵线）。 */
    public static final int XIANGQI_COLS = 9;

    /** 象棋：10 行（横线）。 */
    public static final int XIANGQI_ROWS = 10;
}
