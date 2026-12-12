package com.qiyi.board.model;

/**
 * 中国象棋盘面：9 列 × 10 行手工摆棋，支持标准开局与 FEN 往返。
 *
 * <p>支持自由摆棋与规则对局两种模式。规则对局模式下强制走子规则和轮次交替。
 */
public final class XiangqiBoard extends AbstractBoard {

    private PlayMode playMode = PlayMode.RULE_BASED;

    public PlayMode playMode() {
        return playMode;
    }

    public void setPlayMode(PlayMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("playMode 不能为 null");
        }
        this.playMode = mode;
    }

    @Override
    public BoardKind kind() {
        return BoardKind.XIANGQI;
    }

    @Override
    public int rows() {
        return GameRules.XIANGQI_ROWS;
    }

    @Override
    public int cols() {
        return GameRules.XIANGQI_COLS;
    }

    @Override
    protected boolean accepts(Piece piece) {
        return piece.type() != Piece.XiangqiType.NONE
                && (piece.kind() == Piece.Kind.RED || piece.kind() == Piece.Kind.BLACK);
    }

    @Override
    protected boolean isValidSide(Piece.Kind side) {
        return side == Piece.Kind.RED || side == Piece.Kind.BLACK;
    }

    @Override
    protected void fillInitialPosition() {
        // 黑方（上方）
        put(0, 0, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        put(0, 1, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        put(0, 2, Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT);
        put(0, 3, Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR);
        put(0, 4, Piece.Kind.BLACK, Piece.XiangqiType.GENERAL);
        put(0, 5, Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR);
        put(0, 6, Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT);
        put(0, 7, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        put(0, 8, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        put(2, 1, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        put(2, 7, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        for (int col = 0; col < GameRules.XIANGQI_COLS; col += 2) {
            put(3, col, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        }
        // 红方（下方）
        put(9, 0, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        put(9, 1, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        put(9, 2, Piece.Kind.RED, Piece.XiangqiType.ELEPHANT);
        put(9, 3, Piece.Kind.RED, Piece.XiangqiType.ADVISOR);
        put(9, 4, Piece.Kind.RED, Piece.XiangqiType.GENERAL);
        put(9, 5, Piece.Kind.RED, Piece.XiangqiType.ADVISOR);
        put(9, 6, Piece.Kind.RED, Piece.XiangqiType.ELEPHANT);
        put(9, 7, Piece.Kind.RED, Piece.XiangqiType.HORSE);
        put(9, 8, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        put(7, 1, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        put(7, 7, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        for (int col = 0; col < GameRules.XIANGQI_COLS; col += 2) {
            put(6, col, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        }
    }

    @Override
    protected Piece.Kind initialSideToMove() {
        return Piece.Kind.RED;
    }

    /** 清空全部棋子（保留撤销点，可一次撤回）。 */
    public void clearAll() {
        Piece.Kind side = sideToMove() == null ? Piece.Kind.RED : sideToMove();
        loadFrom(XiangqiBoard::nothing, side);
    }

    private static void nothing() {
        // 空局面：loadFrom 已经把棋子全部清空，这里不需要再写入
    }

    /** 恢复标准开局（红先）。 */
    public void setupInitialPosition() {
        reset();
    }

    /**
     * 用已解析的二维棋子数组整体替换局面（供 {@link Fen} 使用）。
     * 会清空撤销栈并压入整盘快照，因此一次撤销即可回到替换前。
     */
    public void replacePosition(Piece[][] position, Piece.Kind side) {
        loadFrom(() -> {
            for (int row = 0; row < rows(); row++) {
                for (int col = 0; col < cols(); col++) {
                    set(row, col, position[row][col]);
                }
            }
        }, side);
    }

    private void put(int row, int col, Piece.Kind kind, Piece.XiangqiType type) {
        set(row, col, Piece.of(kind, type));
    }
}
