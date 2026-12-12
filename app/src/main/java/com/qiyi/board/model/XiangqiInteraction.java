package com.qiyi.board.model;

/**
 * 象棋的「两步操作」状态机：第一下选中起点，第二下确认落点。
 *
 * <p>纯 Java，不依赖 Android，可直接在 JVM 单元测试中验证。视图层只负责把点击坐标交给它，
 * 并按 {@link #selectedRow()} / {@link #selectedCol()} / {@link #pendingRow()} 高亮。
 *
 * <p>行为约定（摆棋分析工具，不校验走法是否合法）：
 * <ul>
 *   <li>点已有棋子：第一下只选中（高亮），盘面不变；</li>
 *   <li>再点同一点：取消选中；</li>
 *   <li>点另一个同方棋子：改选（不落子）；</li>
 *   <li>点不同方棋子：按「确认移动」处理（吃掉目标点上的棋子）；</li>
 *   <li>点空点且已有选中：第二下确认，把选中棋子移到该点（不是复制）；</li>
 *   <li>无选中时点空点：视为选中一个待放置的素材（摆棋），需再点同一点确认。</li>
 * </ul>
 *
 * <p>一次移动（含吃子与换手）只压入一条撤销记录，因此一次 {@link #cancel()} 之外的
 * {@link #undo()} 就能把源点、目标点与行棋方一起还原。
 */
public final class XiangqiInteraction {

    /** 一次点击的结果，供视图层决定刷新与提示。 */
    public static final class Result {
        private final boolean changed;
        private final boolean selectionChanged;
        private final boolean pendingChanged;
        private final int committedRow;
        private final int committedCol;
        private final boolean invalidMove;
        private final String invalidReason;

        Result(boolean changed, boolean selectionChanged, boolean pendingChanged,
                int committedRow, int committedCol) {
            this(changed, selectionChanged, pendingChanged, committedRow, committedCol, false, null);
        }

        Result(boolean changed, boolean selectionChanged, boolean pendingChanged,
                int committedRow, int committedCol, boolean invalidMove, String invalidReason) {
            this.changed = changed;
            this.selectionChanged = selectionChanged;
            this.pendingChanged = pendingChanged;
            this.committedRow = committedRow;
            this.committedCol = committedCol;
            this.invalidMove = invalidMove;
            this.invalidReason = invalidReason;
        }

        /** 盘面是否被改动（只在确认落子那一击为 true）。 */
        public boolean boardChanged() {
            return changed;
        }

        /** 选中点是否变化（需要重画棋盘）。 */
        public boolean selectionChanged() {
            return selectionChanged;
        }

        /** 预选框是否变化（需要重画棋盘）。 */
        public boolean pendingChanged() {
            return pendingChanged;
        }

        /** 本次确认落子的目标点；未落子时为 -1。 */
        public int committedRow() {
            return committedRow;
        }

        public int committedCol() {
            return committedCol;
        }

        /** 是否因为违反规则而被拒绝（仅规则对局模式）。 */
        public boolean isInvalidMove() {
            return invalidMove;
        }

        /** 非法移动的原因（如"车不能拐弯"、"马被蹩腿"、"不能吃己方棋子"）。 */
        public String invalidReason() {
            return invalidReason;
        }
    }

    private static final Result NOTHING = new Result(false, false, false, -1, -1);

    private final XiangqiBoard board;

    private int selectedRow = -1;
    private int selectedCol = -1;

    /** 摆棋素材（新增棋子）：{@code null} 表示当前是「移动已有棋子」模式。 */
    private Piece palette;

    private int pendingRow = -1;
    private int pendingCol = -1;

    private boolean hasSelection;

    /**
     * 当前局势提示（将军 + 安全吃子标记）的缓存。
     *
     * <p>只在局面或轮次发生变化时重算（{@link #refreshHints()}），渲染路径只读缓存，
     * 不在每帧穷举着法。{@link #hintsStale} 用于标记「缓存与盘面可能不一致」。
     */
    private XiangqiHint hints = XiangqiHint.compute(null, false);
    private boolean hintsStale = true;

    public XiangqiInteraction(XiangqiBoard board) {
        this.board = board;
    }

    /**
     * 局势提示缓存。若缓存已失效（盘面被外部改动或刚构造），这里会按当前盘面重算一次。
     *
     * <p>调用方在每次移动 / 撤销 / 重置 / 换轮 / 导入 / 模式与棋种切换后调用
     * {@link #refreshHints()}，即可让渲染只依赖缓存。
     */
    public XiangqiHint hints() {
        if (hintsStale) {
            rebuildHints();
        }
        return hints;
    }

    /** 按当前盘面与轮次重算提示缓存；非规则对局模式产出空提示。 */
    public void refreshHints() {
        rebuildHints();
    }

    private void rebuildHints() {
        hints = XiangqiHint.compute(board, board.playMode() == PlayMode.RULE_BASED);
        hintsStale = false;
    }

    /** 盘面可能被外部改动时把缓存作废，下次读取再重算（避免无谓的重复计算）。 */
    private void invalidateHints() {
        hintsStale = true;
    }

    /** 当前摆棋素材；{@code null} 表示选中已有棋子进行移动。 */
    public Piece palette() {
        return palette;
    }

    /** 是否处于摆棋素材模式（false = 移动已有棋子）。 */
    public boolean hasPalette() {
        return palette != null;
    }

    /**
     * 设置摆棋素材（用户点了棋子面板）。设置素材只改变后续落子内容，
     * <b>不动盘面</b>，并且会清掉上一次的预选，避免用旧素材确认到新位置。
     */
    public void setPalette(Piece piece) {
        this.palette = piece;
        clearPending();
        clearSelection();
    }

    /** 放弃素材选择（用户点了「擦除」或不需要素材），保留盘面不动。 */
    public void clearPalette() {
        setPalette(null);
    }

    private boolean samePalette(Piece a, Piece b) {
        return a == null ? b == null : a.equals(b);
    }

    public boolean hasSelection() {
        return hasSelection;
    }

    public int selectedRow() {
        return selectedRow;
    }

    public int selectedCol() {
        return selectedCol;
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

    /** 清掉选中与预选（切换棋种、导入 FEN、清空等场合调用）。 */
    public void clearSelection() {
        selectedRow = -1;
        selectedCol = -1;
        hasSelection = false;
        clearPending();
    }

    private void clearPending() {
        pendingRow = -1;
        pendingCol = -1;
    }

    private boolean select(int row, int col) {
        boolean changed = selectedRow != row || selectedCol != col;
        selectedRow = row;
        selectedCol = col;
        hasSelection = true;
        return changed;
    }

    /**
     * 第一击 / 第二击的统一入口。
     *
     * <p>约定：这一击只有在「选中已有棋子后点到不同点」或「预选后点到同一点」时才改盘面。
     */
    public Result tap(int row, int col) {
        Piece tapped = board.get(row, col);

        // 1) 棋盘上有选中点：以「选中的是盘上棋子（移动）」还是「选中点是空点（摆棋预选）」分派。
        //    不能只看 palette 是否为 null —— 棋盘上选中已有棋子时面板仍可能选着素材，
        //    此时用户点棋盘显然是移动。
        if (hasSelection && palette == null && board.get(selectedRow, selectedCol) != null) {
            if (selectedRow == row && selectedCol == col) {
                // 再点选中点 = 取消选中，盘面不动
                clearSelection();
                return new Result(false, true, false, -1, -1);
            }
            if (tapped != null && tapped.kind() == board.get(selectedRow, selectedCol).kind()) {
                // 同方棋子：改选，不落子
                return new Result(false, select(row, col), false, -1, -1);
            }
            return commitMove(row, col);
        }

        // 2) 有摆棋素材：第一触预选，第二触同一点才落子
        if (palette != null) {
            if (palette.equals(tapped)) {
                // 点到的就是当前素材本身（如已预选 4,4 后点盘上红马）：这不是「同一点第二击」，
                // 必须清掉旧 pending 并重新预选该点，否则一次误点就会落在旧位置上。
                clearPending();
                pendingRow = row;
                pendingCol = col;
                return new Result(false, select(row, col), true, -1, -1);
            }
            if (hasPending() && pendingRow == row && pendingCol == col) {
                return commitPalette(row, col);
            }
            clearPending();
            pendingRow = row;
            pendingCol = col;
            return new Result(false, select(row, col), true, -1, -1);
        }

        // 3) 无素材：点到的棋子先选中（第一下不改盘面）
        if (tapped != null) {
            return new Result(false, select(row, col), false, -1, -1);
        }
        return NOTHING;
    }

    /** 确认移动：源点被清空、目标点换成选中的棋子，并换手；整件事只占一条撤销记录。 */
    private Result commitMove(int row, int col) {
        int fromRow = selectedRow;
        int fromCol = selectedCol;
        Piece moving = board.get(fromRow, fromCol);
        if (moving == null) {
            // 选中点已被外部改动（如撤销/清空）：退化为重新选中
            clearSelection();
            return new Result(false, select(row, col), false, -1, -1);
        }

        // 规则对局模式：检查轮次和走子规则
        if (board.playMode() == PlayMode.RULE_BASED) {
            // 检查轮次：移动的棋子颜色必须与当前行棋方一致
            if (moving.kind() != board.sideToMove()) {
                clearSelection();
                String side = moving.kind() == Piece.Kind.RED ? "红方" : "黑方";
                String expected = board.sideToMove() == Piece.Kind.RED ? "红方" : "黑方";
                return new Result(false, true, false, -1, -1, true,
                        "现在轮到" + expected + "走棋，不能移动" + side + "的棋子");
            }

            // 检查走子规则
            if (!XiangqiRules.isValidMove(board, fromRow, fromCol, row, col)) {
                clearSelection();
                return new Result(false, true, false, -1, -1, true,
                        "不符合象棋规则的走法");
            }
        }

        Piece.Kind sideBefore = board.sideToMove();
        board.set(fromRow, fromCol, null);
        board.set(row, col, moving);
        board.setSideToMove(opposite(sideBefore));
        // 3 条底层记录（源点、目标点、行棋方）合并为一次撤销
        board.mergeLastChanges(3);
        clearSelection();
        refreshHints();
        return new Result(true, true, false, row, col);
    }

    /** 摆棋素材预选后的确认落子；空点放子、他方棋子换子。 */
    private Result commitPalette(int row, int col) {
        Piece target = board.get(row, col);
        if (target != null && target.equals(palette)) {
            clearPending();
            return NOTHING;
        }
        board.set(row, col, palette);
        clearSelection();
        refreshHints();
        return new Result(true, true, true, row, col);
    }

    /**
     * 擦除：同样必须是两步。第一下预选、第二下对同一点确认时才真的擦掉。
     */
    public Result eraseTap(int row, int col) {
        if (board.get(row, col) == null) {
            clearPending();
            clearSelection();
            return NOTHING;
        }
        if (hasPending() && pendingRow == row && pendingCol == col) {
            board.set(row, col, null);
            clearPending();
            clearSelection();
            refreshHints();
            return new Result(true, true, true, row, col);
        }
        clearPending();
        pendingRow = row;
        pendingCol = col;
        return new Result(false, false, true, -1, -1);
    }

    /**
     * 撤销一步：一次走子在 {@link #tap} 确认时已被合并成单条记录，
     * 因此这里只需调用一次底层 {@link Board#undo()}，就能同时还原源点、目标点与行棋方。
     *
     * @return 是否发生了撤销
     */
    public boolean undoTap() {
        clearSelection();
        if (!board.canUndo()) {
            return false;
        }
        board.undo();
        refreshHints();
        return true;
    }

    /** 外部改动（清空 / 标准开局 / 导入 FEN / 换边）后清理选择状态。 */
    public void onExternalBoardChange() {
        clearSelection();
        invalidateHints();
    }

    private static Piece.Kind opposite(Piece.Kind side) {
        if (side == Piece.Kind.RED) {
            return Piece.Kind.BLACK;
        }
        if (side == Piece.Kind.BLACK) {
            return Piece.Kind.RED;
        }
        return side == Piece.Kind.WHITE ? Piece.Kind.BLACK : Piece.Kind.WHITE;
    }
}
