package com.qiyi.board.model;

/**
 * 象棋局势提示：将军、以及「安全吃子」标记。
 *
 * <p>纯 Java，不依赖 Android，也不修改传入的 {@link XiangqiBoard}：所有模拟都在临时网格上完成，
 * 盘面、行棋方与撤销历史都不受影响。
 *
 * <p>判定口径（保守，不做价值交换、也不做多层搜索）：
 * <ul>
 *   <li><b>安全吃子</b>：存在一步合法吃子着，且<b>吃子本身不能被对方立即合法回吃</b>。
 *       「合法」按真实走子规则判定：吃子方走完自家将帅必须安全（吃子解将成立），
 *       而回吃者被钉住、走出即自陷将军时不算数。兑子（吃下去会被回吃）因此不标记。</li>
 *   <li><b>对象</b>：敌方棋子被标记为「可被我方安全吃」，己方棋子被标记为「正被对方安全吃」。
 *       将帅不参与该标记：将军另行提示，吃掉对方将帅不是一步正常的可吃建议。</li>
 *   <li><b>将军</b>：单独判定，不参与上面的吃子标记。</li>
 *   <li><b>非规则对局</b>：只有 {@link PlayMode#RULE_BASED} 下有「轮到谁」的概念，
 *       因此非规则模式下不产出任何提示。</li>
 * </ul>
 *
 * <p>行棋方由 {@link #currentSide()} 固定为当前的 {@code board.sideToMove()}：调用方在换轮次、
 * 撤销、重置、导入、切换棋种或模式之后需要重新计算。
 */
public final class XiangqiHint {

    /** 安全吃子标记：我方目标标绿、我方受威胁标红；两者在同一局面下可以同时出现。 */
    public static final int NONE = 0;
    public static final int SAFE_TARGET = 1;
    public static final int UNDER_ATTACK = 2;

    private static final XiangqiHint EMPTY =
            new XiangqiHint(null, null, false, false, new int[0]);

    private final XiangqiBoard board;
    private final Piece.Kind side;
    private final boolean inCheck;
    private final boolean opponentInCheck;
    /** 每个点的标记，编码为 {@code (kind << 8) | attackWay}，0 表示无标记。 */
    private final int[] marks;

    private XiangqiHint(XiangqiBoard board, Piece.Kind side, boolean inCheck,
                        boolean opponentInCheck, int[] marks) {
        this.board = board;
        this.side = side;
        this.inCheck = inCheck;
        this.opponentInCheck = opponentInCheck;
        this.marks = marks;
    }

    /**
     * 计算提示。
     *
     * @param board   需要提示的局面；{@code null} 或空盘返回空提示
     * @param enabled 是否处于规则对局模式。为 {@code false} 时不产出任何提示 ——
     *                自由摆棋没有轮次语义，「我方 / 对方」无从谈起
     */
    public static XiangqiHint compute(XiangqiBoard board, boolean enabled) {
        if (board == null || !enabled || board.sideToMove() == null) {
            return EMPTY;
        }
        Piece.Kind side = board.sideToMove();
        Piece[][] position = XiangqiRules.toPosition(board);
        int[] marks = new int[board.rows() * board.cols()];
        // 本方视角的绿色是「我方能安全吃」，红色是「对方能安全吃我方」。
        // 将帅在 markSafeCaptures 内被直接跳过，因此这里不需要再按 check 事后清除。
        markSafeCaptures(marks, board.cols(), position, side, SAFE_TARGET);
        markSafeCaptures(marks, board.cols(), position, opposite(side), UNDER_ATTACK);
        // 将军单独判定，不参与上面的吃子标记。
        boolean inCheck = XiangqiRules.isInCheck(position, side);
        boolean opponentInCheck = XiangqiRules.isInCheck(position, opposite(side));
        return new XiangqiHint(board, side, inCheck, opponentInCheck, marks);
    }

    /**
     * 把 {@code attacker} 一方的安全吃子着标记到 {@code marks}。
     *
     * <p>只遍历真实存在的攻击者与「攻击者可合法吃到的那一刻的所在格」，因此每个吃子着最多
     * 两次扫描，不做全盘 90×90 的着法枚举。
     */
    private static void markSafeCaptures(int[] marks, int cols, Piece[][] position,
                                         Piece.Kind attacker, int kind) {
        // 该方将帅已不在盘上（例如盘中被吃掉或本就没摆）时不产出提示：
        // XiangqiRules 按摆棋工具的口径允许缺将，此处不应把残缺局面说成「安全可吃」。
        if (!hasGeneral(position, attacker)) {
            return;
        }
        Piece[][] scratch = new Piece[position.length][];
        for (int row = 0; row < position.length; row++) {
            scratch[row] = position[row].clone();
        }
        for (int fromRow = 0; fromRow < position.length; fromRow++) {
            for (int fromCol = 0; fromCol < position[fromRow].length; fromCol++) {
                Piece moving = position[fromRow][fromCol];
                if (moving == null || moving.kind() != attacker) {
                    continue;
                }
                for (int toRow = 0; toRow < position.length; toRow++) {
                    for (int toCol = 0; toCol < position[toRow].length; toCol++) {
                        Piece target = position[toRow][toCol];
                        if (target == null || target.kind() == attacker
                                || !XiangqiRules.canMove(position, moving, fromRow, fromCol,
                                        toRow, toCol)) {
                            continue;
                        }
                        // 将帅不参与普通吃子标记：将军另行提示，且吃掉对方将帅不是
                        // 一步正常的「可吃」建议。这里直接跳过，不做「事后按 check 清除」。
                        if (target.type() == Piece.XiangqiType.GENERAL) {
                            continue;
                        }
                        // 在临时网格上走一步，然后判定这一步是否合法：
                        // 走完自家将帅必须安全（允许「吃子解将」），且吃子后的子不能被
                        // 对方合法回吃（真正的钉子回吃会被排除）。判定顺序不能提前到走子之前，
                        // 否则会误禁吃子解将、并放过「移动钉子自陷将」。
                        scratch[fromRow][fromCol] = null;
                        scratch[toRow][toCol] = moving;
                        boolean legal = XiangqiRules.isGeneralSafe(scratch, attacker)
                                && !XiangqiRules.isSquareAttackedLegally(scratch, toRow, toCol);
                        scratch[fromRow][fromCol] = moving;
                        scratch[toRow][toCol] = target;
                        if (legal) {
                            marks[toRow * cols + toCol] = kind << 8;
                        }
                    }
                }
            }
        }
    }

    private static boolean hasGeneral(Piece[][] position, Piece.Kind side) {
        for (Piece[] column : position) {
            for (Piece piece : column) {
                if (piece != null && piece.kind() == side
                        && piece.type() == Piece.XiangqiType.GENERAL) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 该点是否有提示。 */
    public boolean hasMark(int row, int col) {
        return kindAt(row, col) != NONE;
    }

    /** 该点的标记类型：{@link #NONE} / {@link #SAFE_TARGET} / {@link #UNDER_ATTACK}。 */
    public int kindAt(int row, int col) {
        if (board == null || row < 0 || col < 0
                || row >= board.rows() || col >= board.cols()) {
            return NONE;
        }
        return marks[row * board.cols() + col] >>> 8;
    }

    /** 固定为提示计算时的行棋方；空提示返回 {@code null}。 */
    public Piece.Kind currentSide() {
        return side;
    }

    /** 当前行棋方是否正被将军。 */
    public boolean inCheck() {
        return inCheck;
    }

    /** 对方是否正被将军。 */
    public boolean opponentInCheck() {
        return opponentInCheck;
    }

    /** 是否没有任何可用于绘制的信息（无标记且双方都没被将军）。 */
    public boolean isEmpty() {
        if (board == null) {
            return true;
        }
        if (inCheck || opponentInCheck) {
            return false;
        }
        for (int mark : marks) {
            if ((mark >>> 8) != NONE) {
                return false;
            }
        }
        return true;
    }

    private static Piece.Kind opposite(Piece.Kind side) {
        return side == Piece.Kind.BLACK ? Piece.Kind.RED : Piece.Kind.BLACK;
    }
}
