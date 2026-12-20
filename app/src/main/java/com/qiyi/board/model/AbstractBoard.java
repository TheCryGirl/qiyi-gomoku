package com.qiyi.board.model;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/**
 * 棋盘实现。内部用一维数组保存棋子，并维护一份操作栈用于撤销。
 *
 * <p>撤销语义为「逐点回退」：每次 {@link #set}（含擦除）压入一条记录，
 * {@link #undo()} 弹出最后一条并还原该点；{@link #setSideToMove} 改变行棋方时
 * 同样压入一条记录，{@link #undo()} 一并还原行棋方。{@link #reset()} 与
 * {@link #loadFrom} 属于整体替换，会先把撤销栈清空并压入一条整盘快照，
 * 因此一次撤销即可回到替换之前的完整状态，不会出现“撤到一半”的中间态。
 */
public abstract class AbstractBoard implements Board {

    /**
     * 行棋方变更记录的行号标记。整盘快照用 {@code -1}，合并记录用 {@code -3}，
     * 逐点改动用 {@code row >= 0}。
     */
    private static final int ROW_SIDE_CHANGE = -2;

    /** 一次可撤销的改动。{@code row == -1} 表示整盘快照，{@code row == -2} 表示行棋方变更。 */
    private static final class Change {
        int played = -1;
        boolean renju;
        final int row;
        final int col;
        final Piece before;
        final Piece after;
        final Piece[] snapshot;
        /** 清盘前最后一段实战着法，不保留摆棋改动或更早的整盘快照。 */
        Deque<Change> previousMoves;
        final Piece.Kind sideBefore;
        /** 合并记录：按原顺序存放被合并的若干条记录。 */
        final Change[] merged;

        Change(int row, int col, Piece before, Piece after) {
            this.row = row;
            this.col = col;
            this.before = before;
            this.after = after;
            this.snapshot = null;
            this.sideBefore = null;
            this.merged = null;
        }

        Change(Change[] merged) {
            this.row = -3;
            this.col = -1;
            this.before = null;
            this.after = null;
            this.snapshot = null;
            this.sideBefore = null;
            this.merged = merged;
        }

        Change(Piece[] snapshot, Piece.Kind sideBefore) {
            this.row = -1;
            this.col = -1;
            this.before = null;
            this.after = null;
            this.snapshot = snapshot;
            this.sideBefore = sideBefore;
            this.merged = null;
        }

        /** 行棋方变更记录：{@code before} 为换手前的行棋方。 */
        Change(Piece.Kind sideBefore) {
            this.row = ROW_SIDE_CHANGE;
            this.col = -1;
            this.before = null;
            this.after = null;
            this.snapshot = null;
            this.sideBefore = sideBefore;
            this.merged = null;
        }

        boolean isWholeBoard() {
            return snapshot != null;
        }

        boolean isSideChange() {
            return row == ROW_SIDE_CHANGE;
        }

        boolean isMerged() {
            return merged != null;
        }
    }

    private final Piece[] cells;
    private final Deque<Change> history = new ArrayDeque<>();

    private Piece.Kind sideToMove;
    private long revision;
    final long revision() { return revision; }
    // 只比较栈顶记录身份，避免撤销后同深度的另一条分支冒充开局终点。
    final Object historyTop() { return history.peek(); }
    final int lastConfirmedCell() { return history.isEmpty() ? -1 : history.element().played; }

    /** 只有开局终点之后始终是正式着法，才能把开局决定接到当前棋谱前面。 */
    final boolean onlyMovesAfter(Object boundary) {
        for (Change change : history) {
            if (change == boundary) return true;
            if (change.played < 0) return false;
        }
        return boundary == null;
    }

    // Only a confirmed move can annotate a change. Static loads and setup edits are boundaries.
    final void markPlayed(int row, int col, boolean renju) {
        history.element().played = index(row, col);
        history.element().renju = renju;
    }

    private java.util.List<Integer> openingPrefix = java.util.Collections.emptyList();
    private boolean openingRenju;

    final void restoreOpeningPrefix(java.util.List<Integer> moves, boolean renju) {
        openingPrefix = moves;
        openingRenju = renju;
    }

    final java.util.List<Integer> recordedMoves(java.util.BitSet renjuCells) {
        java.util.List<Integer> result = new java.util.ArrayList<>();
        for (Change change : history) {
            if (change.played < 0) {
                java.util.Collections.reverse(result);
                return result;
            }
            result.add(change.played);
            if (renjuCells != null && change.renju) renjuCells.set(change.played);
        }
        java.util.Collections.reverse(result);
        result.addAll(0, openingPrefix);
        if (renjuCells != null && openingRenju) {
            for (int cell : openingPrefix) renjuCells.set(cell);
        }
        return result;
    }

    protected AbstractBoard() {
        this.cells = new Piece[rows() * cols()];
        // 构造即确定行棋方：空盘 + null 会被 PositionValidator 判为“没有设定轮到哪一方走棋”
        this.sideToMove = initialSideToMove();
    }

    @Override
    public final Piece get(int row, int col) {
        return cells[index(row, col)];
    }

    @Override
    public final void set(int row, int col, Piece piece) {
        int i = index(row, col);
        if (piece != null && !accepts(piece)) {
            throw new IllegalArgumentException(
                    kind().label() + " 不接受该棋子：" + piece.displayName());
        }
        Piece before = cells[i];
        if (before == null && piece == null) {
            return;
        }
        if (before != null && before.equals(piece)) {
            return;
        }
        revision++;
        cells[i] = piece;
        history.push(new Change(row, col, before, piece));
    }

    @Override
    public final void undo() {
        Change c = history.poll();
        if (c == null) {
            return;
        }
        applyUndo(c);
        revision++;
    }

    /** 还原一条记录；合并记录按时间逆序（新 → 旧）逐条还原。 */
    private void applyUndo(Change c) {
        if (c.isMerged()) {
            // taken 按历史顺序存放：下标 0 是最新一条，下标 length-1 是最早一条。
            // 撤销必须从最新往最早回放，否则同一格被改两次时（如 黑→白 再 白→空）
            // 会先写回旧值、再被更旧的值覆盖，结果既不是白也不是空。
            for (int i = 0; i < c.merged.length; i++) {
                applyUndo(c.merged[i]);
            }
            return;
        }
        if (c.isSideChange()) {
            sideToMove = c.sideBefore;
            return;
        }
        if (c.isWholeBoard()) {
            System.arraycopy(c.snapshot, 0, cells, 0, cells.length);
            sideToMove = c.sideBefore;
            if (c.previousMoves != null) history.addAll(c.previousMoves);
            return;
        }
        cells[c.row * cols() + c.col] = c.before;
    }

    @Override
    public final boolean canUndo() {
        return !history.isEmpty();
    }

    /**
     * 把最近的 {@code count} 条记录合并成一条，使它们成为「一次撤销」。
     *
     * <p>用途：一次走子由源点清空、目标点写入、换手三条记录组成，用户心智里它是一步，
     * 撤销一次就该整体还原。合并保留逐点回退的语义（回退每个点的原值 + 行棋方），
     * 不引入整盘快照。
     *
     * <p>先对将要取走的 {@code count} 条做全量预检，只有它们都不是整盘快照时才真正出栈；
     * 否则原样返回，历史栈保持不动。这样不会出现「取走一半又放弃」导致记录丢失。
     */
    public final void mergeLastChanges(int count) {
        if (count < 2 || history.size() < count) {
            return;
        }
        // 预检：用迭代器只看不取，任何一条是整盘快照就整体放弃，历史保持原样
        java.util.Iterator<Change> probe = history.iterator();
        for (int i = 0; i < count; i++) {
            if (!probe.hasNext() || probe.next().isWholeBoard()) {
                return;
            }
        }
        java.util.ArrayList<Change> taken = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            taken.add(history.poll());
        }
        history.push(new Change(taken.toArray(new Change[0])));
    }

    @Override
    public final void clearHistory() {
        history.clear();
        openingPrefix = java.util.Collections.emptyList();
    }

    @Override
    public final Piece.Kind sideToMove() {
        return sideToMove;
    }

    @Override
    public final void setSideToMove(Piece.Kind side) {
        if (side == null) {
            throw new IllegalArgumentException("side 不能为 null");
        }
        if (!isValidSide(side)) {
            throw new IllegalArgumentException(kind().label() + " 不接受该行棋方：" + side);
        }
        Piece.Kind before = this.sideToMove;
        if (before == side) {
            return;
        }
        this.sideToMove = side;
        history.push(new Change(before));
    }

    @Override
    public final void reset() {
        Piece.Kind side = initialSideToMove();
        loadFrom(() -> {
            fillInitialPosition();
        }, side);
    }

    /**
     * 整体替换局面：清空撤销栈，压入替换前快照，再执行 {@code mutator} 初始化棋子。
     * 随后把行棋方设为 {@code side}。{@code mutator} 内部的逐点改动不会进入撤销栈，
     * 因此一次 {@link #undo()} 即可回到替换前的完整状态。
     */
    protected final void loadFrom(Runnable mutator, Piece.Kind side) {
        Change snapshot = new Change(cells.clone(), sideToMove);
        for (Change change : history) {
            if (change.played < 0) {
                openingPrefix = java.util.Collections.emptyList();
                break;
            }
            if (snapshot.previousMoves == null) snapshot.previousMoves = new ArrayDeque<>();
            snapshot.previousMoves.addLast(change);
        }
        revision++;
        Arrays.fill(cells, null);
        history.clear();
        mutator.run();
        history.clear();
        this.sideToMove = side;
        history.push(snapshot);
    }

    /** 该棋种是否接受这种棋子。 */
    protected abstract boolean accepts(Piece piece);

    /** 该棋种合法的行棋方取值。 */
    protected abstract boolean isValidSide(Piece.Kind side);

    /** 子类写入全部初始棋子，由 {@link #reset()} 调用。 */
    protected abstract void fillInitialPosition();

    /** 该棋种的起始行棋方。 */
    protected abstract Piece.Kind initialSideToMove();

    private int index(int row, int col) {
        if (row < 0 || row >= rows() || col < 0 || col >= cols()) {
            throw new IndexOutOfBoundsException("坐标越界: row=" + row + ", col=" + col
                    + "（合法范围：0 <= row < " + rows() + ", 0 <= col < " + cols() + "）");
        }
        return row * cols() + col;
    }
}
