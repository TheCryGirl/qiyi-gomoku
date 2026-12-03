package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * 撤销记录的合并语义回归：合并只占一次撤销，且还原顺序必须是最新 → 最早。
 *
 * <p>这些用例直接命中已封存的反例：
 * <ul>
 *   <li>同一格被改两次后合并，撤销要回到「最初的值」而不是中间值；</li>
 *   <li>遇到整盘快照时合并整体放弃，历史栈不能少记录。</li>
 * </ul>
 */
public class MergeUndoOrderTest {

    private GomokuBoard board;
    private final Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
    private final Piece white = Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);

    @Before
    public void setUp() {
        board = new GomokuBoard();
        board.reset();
        board.clearHistory();
    }

    @Test
    public void 同一格两次改写合并后撤销回到最初值() {
        // 空 → 黑（记录1）
        board.set(3, 3, black);
        // 黑 → 白（记录2）
        board.set(3, 3, white);
        assertEquals(white, board.get(3, 3));

        board.mergeLastChanges(2);
        assertTrue(board.canUndo());
        board.undo();

        assertNull("合并撤销必须回到最初的空点，而不是中间的黑子", board.get(3, 3));
        assertFalse("合并后只应剩一次撤销", board.canUndo());
    }

    @Test
    public void 合并记录同时还原行棋方() {
        board.set(3, 3, black);
        board.setSideToMove(Piece.Kind.WHITE);
        board.mergeLastChanges(2);
        board.undo();

        assertNull(board.get(3, 3));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 嵌套合并依旧按新到旧还原() {
        board.set(0, 0, black);      // 1: 空→黑
        board.set(0, 0, white);      // 2: 黑→白
        board.mergeLastChanges(2);   // A = [2, 1]
        board.set(1, 1, black);      // 3
        board.mergeLastChanges(2);   // B = [3, A]

        board.undo();                // 撤销 B
        assertNull(board.get(0, 0));
        assertNull(board.get(1, 1));
        assertFalse(board.canUndo());
    }

    @Test
    public void 遇整盘快照时合并不生效且历史不丢() {
        board.set(2, 2, black);          // 普通记录
        board.reset();                   // 整盘快照（reset 后棋盘为空）
        board.clearHistory();
        board.set(4, 4, white);          // 普通记录
        board.reset();                   // 整盘快照入栈，位于栈顶

        // 栈顶是整盘快照（reset 的 loadFrom 只留一条快照），合并必须整体放弃
        board.mergeLastChanges(2);
        assertTrue(board.canUndo());
        board.undo();
        // 撤销后必须回到 reset 之前的局面（含 (4,4) 的白子），说明历史没被吃掉
        assertEquals(white, board.get(4, 4));
    }

    @Test
    public void 普通记录与被快照隔开的记录不会跨快照合并() {
        board.set(1, 1, black);      // 普通记录
        board.set(1, 2, white);      // 普通记录
        board.reset();               // 快照把新记录与上面两条隔开

        // 快照 + 它下面的两条共有 3 条，但不能跨快照合并
        board.mergeLastChanges(2);
        assertTrue(board.canUndo());
        board.undo();                // 只应撤销快照本身
        assertEquals(black, board.get(1, 1));
        assertEquals(white, board.get(1, 2));
    }

    @Test
    public void 记录不足时合并不做任何事() {
        board.set(5, 5, black);
        board.mergeLastChanges(3);   // 只有 1 条
        board.undo();
        assertNull(board.get(5, 5));
        assertFalse(board.canUndo());
    }

    @Test
    public void 整盘替换后一次撤销回到替换前() {
        board.set(6, 6, black);
        board.reset();
        board.undo();
        assertEquals(black, board.get(6, 6));
    }
}
