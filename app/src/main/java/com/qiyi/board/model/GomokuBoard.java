package com.qiyi.board.model;

import java.util.BitSet;

/**
 * 五子棋盘面：15×15，支持无禁手（Freestyle）与有禁手（连珠 Renju）。
 *
 * <p>默认规则为 {@link GomokuRule#FREESTYLE}，默认对局模式为 {@link PlayMode#RULE_BASED}。
 */
public final class GomokuBoard extends AbstractBoard {

    /** 摆出的局面可能双方都已成五，不能按扫描顺序猜胜方。 */
    public enum Outcome { PLAYING, BLACK_WIN, WHITE_WIN, BOTH, FULL }

    private static final int[][] DIRECTIONS = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
    private final BitSet winningPoints = new BitSet();
    private long outcomeRevision = -1;
    private GomokuRule outcomeRule;
    private Outcome outcome;

    private GomokuRule rule = GomokuRule.FREESTYLE;
    private PlayMode playMode = PlayMode.RULE_BASED;

    public java.util.List<Integer> playedCells() { return recordedMoves(null); }

    /** 切换普通对局的禁手规则会保留盘面，旧着法仍须按当时的规则核验。 */
    void markPlayed(int row, int col) {
        markPlayed(row, col, rule == GomokuRule.RENJU);
    }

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
        refreshOutcome();
        return !winningPoints.isEmpty();
    }

    public BitSet winningPoints() {
        refreshOutcome();
        return (BitSet) winningPoints.clone();
    }

    public Outcome outcome() {
        refreshOutcome();
        return outcome;
    }

    /** 落子、摆棋、撤销和换规则后重算一次，棋桌和落子校验使用同一结果。 */
    private void refreshOutcome() {
        if (revision() == outcomeRevision && rule == outcomeRule) return;
        winningPoints.clear();
        boolean full = true, black = false, white = false;
        for (int r = 0; r < rows(); r++) {
            for (int c = 0; c < cols(); c++) {
                Piece p = get(r, c);
                if (p == null) {
                    full = false;
                    continue;
                }
                for (int[] d : DIRECTIONS) {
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
                    if (count < 5 || (count > 5 && rule == GomokuRule.RENJU
                            && p.kind() == Piece.Kind.BLACK)) continue;
                    if (p.kind() == Piece.Kind.BLACK) black = true;
                    else white = true;
                    for (int i = 0; i < count; i++) {
                        winningPoints.set((r + i * d[0]) * cols() + c + i * d[1]);
                    }
                }
            }
        }
        if (black && white) outcome = Outcome.BOTH;
        else if (black) outcome = Outcome.BLACK_WIN;
        else if (white) outcome = Outcome.WHITE_WIN;
        else outcome = full ? Outcome.FULL : Outcome.PLAYING;
        outcomeRevision = revision();
        outcomeRule = rule;
    }

    private boolean inside(int row, int col) {
        return row >= 0 && row < rows() && col >= 0 && col < cols();
    }
}
