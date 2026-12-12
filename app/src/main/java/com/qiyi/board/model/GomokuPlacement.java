package com.qiyi.board.model;

/**
 * 五子棋摆棋的「两步落子」状态机：第一下只在空点显示预选标记，第二下同一点才真正落子。
 *
 * <p>纯 Java，不依赖 Android，可直接在 JVM 单元测试中验证。
 *
 * <p>行为约定：
 * <ul>
 *   <li>点空点：只设预选标记，盘面不变、轮次不变（即便是有禁手模式下的禁手点，首次也允许预选）；</li>
 *   <li>再点同一点：确认落子。若为连珠有禁手模式且落黑子判定为禁手，则返回 {@link Result.Kind#FORBIDDEN}，
 *       不落子、不换手、不写撤销历史，并携带禁手原因；若合法则真正落子并按 sideToMove 自动换手
 *       （落子与换手合成一次撤销）；</li>
 *   <li>点其他空点：改预选，盘面不变；</li>
 *   <li>点已占点：只提示，绝不覆盖、也不翻转轮次；</li>
 *   <li>擦除：两步确认，不影响轮次。</li>
 * </ul>
 */
public final class GomokuPlacement {

    /** 一次点击的结果，供视图层决定重画与提示。 */
    public static final class Result {
        /** 结果种类。 */
        public enum Kind {
            /** 什么都不用做（点已有棋子等）。 */
            IGNORED,
            /** 预选位置变化。 */
            PENDING,
            /** 真正落子。 */
            PLACED,
            /** 连珠禁手，禁止落子。 */
            FORBIDDEN
        }

        private final Kind kind;
        private final int row;
        private final int col;
        private final String forbiddenReason;

        Result(Kind kind, int row, int col) {
            this(kind, row, col, null);
        }

        Result(Kind kind, int row, int col, String forbiddenReason) {
            this.kind = kind;
            this.row = row;
            this.col = col;
            this.forbiddenReason = forbiddenReason;
        }

        public Kind kind() {
            return kind;
        }

        /** 禁手原因（如“长连禁手”、“双四禁手”、“双三禁手”）；非禁手时为 null。 */
        public String forbiddenReason() {
            return forbiddenReason;
        }

        public boolean boardChanged() {
            return kind == Kind.PLACED;
        }

        public boolean repaintNeeded() {
            return kind != Kind.IGNORED;
        }

        public int row() {
            return row;
        }

        public int col() {
            return col;
        }
    }

    private final GomokuBoard board;

    private int pendingRow = -1;
    private int pendingCol = -1;

    public GomokuPlacement(GomokuBoard board) {
        this.board = board;
    }

    public boolean hasPending() {
        return pendingRow >= 0;
    }

    public int pendingRow() {
        return pendingRow;
    }

    public int pendingCol() {
        return pendingCol;
    }

    /** 清掉预选标记（切换棋种、清空、导入等场合调用）。 */
    public void clearPending() {
        pendingRow = -1;
        pendingCol = -1;
    }

    /**
     * 点击一个交叉点。落子颜色由当前行棋方决定，确认后自动换色。
     *
     * @param manualPiece 手动指定颜色；传 {@code null}（默认）时按 {@code board.sideToMove()} 自动取色
     */
    public Result tap(int row, int col, Piece manualPiece) {
        Piece piece = manualPiece != null ? manualPiece : pieceForSideToMove();
        if (piece == null) {
            return new Result(Result.Kind.IGNORED, row, col);
        }
        if (!board.isEmpty(row, col)) {
            // 已占点：不覆盖、不换手，只把预选清掉避免误确认
            clearPending();
            return new Result(Result.Kind.IGNORED, row, col);
        }
        if (hasPending() && pendingRow == row && pendingCol == col) {
            // 第二下确认：终局后不再落子；仅在确认时检查禁手
            if (board.playMode() == PlayMode.RULE_BASED && alreadyWon()) {
                clearPending();
                return new Result(Result.Kind.IGNORED, row, col);
            }
            if (piece.kind() == Piece.Kind.BLACK && board.rule() == GomokuRule.RENJU) {
                ForbiddenVerdict verdict = board.checkForbidden(row, col);
                if (verdict.isForbidden()) {
                    clearPending();
                    return new Result(Result.Kind.FORBIDDEN, row, col, verdict.reason());
                }
            }
            board.set(row, col, piece);
            // 落子与换手合成一条撤销记录：撤销一次即同时还原棋子与轮次
            board.setSideToMove(opposite(board.sideToMove()));
            board.mergeLastChanges(2);
            if (board.playMode() == PlayMode.RULE_BASED) board.markPlayed(row, col);
            clearPending();
            return new Result(Result.Kind.PLACED, row, col);
        }
        // 第一下：允许预选
        pendingRow = row;
        pendingCol = col;
        return new Result(Result.Kind.PENDING, row, col);
    }

    /**
     * 擦除：同样两步。第二下对同一点确认时才真的擦掉；擦除不动轮次。
     */
    public Result eraseTap(int row, int col) {
        if (board.isEmpty(row, col)) {
            clearPending();
            return new Result(Result.Kind.IGNORED, row, col);
        }
        if (hasPending() && pendingRow == row && pendingCol == col) {
            board.set(row, col, null);
            clearPending();
            return new Result(Result.Kind.PLACED, row, col);
        }
        pendingRow = row;
        pendingCol = col;
        return new Result(Result.Kind.PENDING, row, col);
    }

    private static Piece.Kind opposite(Piece.Kind side) {
        return side == Piece.Kind.BLACK ? Piece.Kind.WHITE : Piece.Kind.BLACK;
    }

    /** 当前行棋方对应的棋子；五子棋只有黑/白。 */
    private Piece pieceForSideToMove() {
        Piece.Kind side = board.sideToMove();
        if (side == Piece.Kind.BLACK) {
            return Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        }
        if (side == Piece.Kind.WHITE) {
            return Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);
        }
        return null;
    }

    /** 下一手将要落的棋子颜色，供界面提示与高亮使用。 */
    public Piece nextPiece() {
        return pieceForSideToMove();
    }

    /** 规则对局里已经出现胜负（恰五；有禁手时白方长连也算）。 */
    private boolean alreadyWon() {
        boolean exact = hasRun(Piece.Kind.BLACK, true) || hasRun(Piece.Kind.WHITE, true);
        if (exact) {
            return true;
        }
        return board.rule() == GomokuRule.RENJU && longest(Piece.Kind.WHITE) >= 6;
    }

    private int longest(Piece.Kind kind) {
        int best = 0;
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                for (int[] d : dirs) {
                    int count = runFrom(kind, r, c, d[0], d[1]);
                    if (count > best) {
                        best = count;
                    }
                }
            }
        }
        return best;
    }

    private int runFrom(Piece.Kind kind, int row, int col, int dr, int dc) {
        int pr = row - dr;
        int pc = col - dc;
        if (inside(pr, pc)) {
            Piece prev = board.get(pr, pc);
            if (prev != null && prev.kind() == kind) {
                return 0;
            }
        }
        int count = 0;
        int rr = row;
        int cc = col;
        while (inside(rr, cc)) {
            Piece p = board.get(rr, cc);
            if (p == null || p.kind() != kind) {
                break;
            }
            count++;
            rr += dr;
            cc += dc;
        }
        return count;
    }

    private boolean hasRun(Piece.Kind kind, boolean exactFive) {
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                for (int[] d : dirs) {
                    int count = runFrom(kind, r, c, d[0], d[1]);
                    if (exactFive ? count == 5 : count >= 5) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean inside(int row, int col) {
        return row >= 0 && row < board.rows() && col >= 0 && col < board.cols();
    }
}
