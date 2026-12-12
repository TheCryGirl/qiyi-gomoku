package com.qiyi.board.model;

/**
 * 五子棋盘面：15×15，支持无禁手（Freestyle）与有禁手（连珠 Renju）。
 *
 * <p>默认规则为 {@link GomokuRule#FREESTYLE}，默认对局模式为 {@link PlayMode#RULE_BASED}。
 */
public final class GomokuBoard extends AbstractBoard {

    private GomokuRule rule = GomokuRule.FREESTYLE;
    private PlayMode playMode = PlayMode.RULE_BASED;

    public java.util.List<Integer> playedCells() { return recordedMoves(); }

    public GomokuRule rule() {
        return rule;
    }

    public PlayMode playMode() {
        return playMode;
    }

    public void setPlayMode(PlayMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("playMode 不能为 null");
        }
        this.playMode = mode;
    }

    public void setRule(GomokuRule rule) {
        if (rule == null) {
            throw new IllegalArgumentException("rule 不能为 null");
        }
        this.rule = rule;
    }

    /** 复制盘面快照，包含棋子、行棋方与规则。 */
    public GomokuBoard copy() {
        GomokuBoard b = new GomokuBoard();
        for (int r = 0; r < rows(); r++) {
            for (int c = 0; c < cols(); c++) {
                Piece p = get(r, c);
                if (p != null) {
                    b.set(r, c, p);
                }
            }
        }
        b.setSideToMove(sideToMove());
        b.setRule(this.rule);
        b.clearHistory();
        return b;
    }

    /**
     * 检查在 (row, col) 落黑子是否为禁手。
     * 无禁手模式直接返回 {@link ForbiddenVerdict#NONE}。
     */
    public ForbiddenVerdict checkForbidden(int row, int col) {
        if (rule != GomokuRule.RENJU) {
            return ForbiddenVerdict.NONE;
        }
        if (!isEmpty(row, col)) {
            return ForbiddenVerdict.NONE;
        }
        return RenjuReferee.checkForbidden(this, row, col);
    }

    @Override
    public BoardKind kind() {
        return BoardKind.GOMOKU;
    }

    @Override
    public int rows() {
        return GameRules.GOMOKU_SIZE;
    }

    @Override
    public int cols() {
        return GameRules.GOMOKU_SIZE;
    }

    @Override
    protected boolean accepts(Piece piece) {
        return piece.type() == Piece.XiangqiType.NONE
                && (piece.kind() == Piece.Kind.BLACK || piece.kind() == Piece.Kind.WHITE);
    }

    @Override
    protected boolean isValidSide(Piece.Kind side) {
        return side == Piece.Kind.BLACK || side == Piece.Kind.WHITE;
    }

    @Override
    protected void fillInitialPosition() {
        // 五子棋起始为空盘，摆棋模式下完全由用户点击决定。
    }

    @Override
    protected Piece.Kind initialSideToMove() {
        return Piece.Kind.BLACK;
    }

    /** 该点是否为空的交叉点。 */
    public boolean isEmpty(int row, int col) {
        return get(row, col) == null;
    }

    /**
     * 盘面上是否至少存在一处连成五子。
     * 无禁手模式下五连及以上（含长连）均算五子；
     * 有禁手（连珠）模式下，黑棋必须恰好五连（长连不算），白棋五连或长连均算胜。
     */
    public boolean hasFiveInARow() {
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < rows(); r++) {
            for (int c = 0; c < cols(); c++) {
                Piece p = get(r, c);
                if (p == null) {
                    continue;
                }
                for (int[] d : dirs) {
                    int pr = r - d[0];
                    int pc = c - d[1];
                    if (inside(pr, pc) && p.equals(get(pr, pc))) {
                        continue; // 只从连线起点开始计数，避免重复
                    }
                    int count = 0;
                    int rr = r;
                    int cc = c;
                    while (inside(rr, cc) && p.equals(get(rr, cc))) {
                        count++;
                        rr += d[0];
                        cc += d[1];
                    }
                    if (rule == GomokuRule.RENJU && p.kind() == Piece.Kind.BLACK) {
                        if (count == 5) {
                            return true;
                        }
                    } else {
                        if (count >= 5) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean inside(int row, int col) {
        return row >= 0 && row < rows() && col >= 0 && col < cols();
    }
}
