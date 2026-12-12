package com.qiyi.board.model;

/**
 * 棋盘数据模型（纯 Java，无 Android 依赖，可直接在 JVM 单元测试中运行）。
 *
 * <p>坐标约定：
 * <ul>
 *   <li>五子棋：{@code rows == cols == 15}，索引 0..14，原点在左上，行列均为交叉点。</li>
 *   <li>象棋：{@code rows == 10}（自上而下为黑方底线 → 红方底线），{@code cols == 9}。
 *       黑方在行 0..4，红方在行 5..9；河界位于行 4 与行 5 之间。</li>
 * </ul>
 *
 * <p>本类只负责“局面摆放”与状态存取，包含棋盘没有合法走法判断等走棋规则。
 * 唯一的规则性计算是五子棋「连成五子」标记，它只用于摆棋时提示，不构成对局引擎。
 */
public interface Board {

    BoardKind kind();

    int rows();

    int cols();

    /** 行、列越界时抛 {@link IndexOutOfBoundsException}。 */
    Piece get(int row, int col);

    /** 放置棋子；{@code piece} 为 {@code null} 表示清空该点。 */
    void set(int row, int col, Piece piece);

    /** 当前轮到谁：五子棋为 BLACK/WHITE，象棋为 RED/BLACK。 */
    Piece.Kind sideToMove();

    /**
     * 变更行棋方。若与当前值相同则什么都不做；否则作为一次可撤销操作入栈，
     * 一次 {@link #undo()} 即可还原换手前的行棋方。
     */
    void setSideToMove(Piece.Kind side);

    /** 撤销上一步（含整盘替换），无可撤销内容时不做任何事。 */
    void undo();

    /** 是否还有可撤销的操作。 */
    boolean canUndo();

    /** 清空撤销历史（切换棋种或导入新局面前调用，避免跨局面误撤销）。 */
    void clearHistory();

    /**
     * 把最近 {@code count} 条改动记录合并成一条，使它们成为「一次撤销」。
     *
     * <p>用于把一次走子（源点、目标点、换手）当成一步来撤销。
     * 记录不足或含整盘快照时不做任何事。
     */
    void mergeLastChanges(int count);

    /** 清空全部棋子并复位到该棋种的初始状态（五子棋空盘、象棋标准开局）。 */
    void reset();
}
