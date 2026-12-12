package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 第三批回归：行棋方进入撤销栈后的语义。 */
public class SideChangeUndoTest {

    @Test
    public void 换手可撤销且逐点回退不受影响() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        board.clearHistory();
        assertFalse(board.canUndo());

        board.setSideToMove(Piece.Kind.WHITE);
        assertTrue(board.canUndo());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        board.undo();
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse(board.canUndo());
    }

    @Test
    public void 落子与换手各自一条记录() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        board.clearHistory();
        board.set(7, 7, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.setSideToMove(Piece.Kind.WHITE);

        board.undo(); // 先回退行棋方
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(Piece.Kind.BLACK, board.get(7, 7).kind());
        board.undo(); // 再回退棋子
        assertNull(board.get(7, 7));
        assertFalse(board.canUndo());
    }

    @Test
    public void 设成相同值不入栈() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        board.clearHistory();
        board.setSideToMove(Piece.Kind.BLACK); // 与当前一致
        assertFalse(board.canUndo());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 构造后行棋方已初始化() {
        assertEquals(Piece.Kind.BLACK, new GomokuBoard().sideToMove());
        assertEquals(Piece.Kind.RED, new XiangqiBoard().sideToMove());
    }

    @Test
    public void 整盘替换仍是一次撤销() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        board.setSideToMove(Piece.Kind.BLACK);
        board.clearAll(); // loadFrom 会清空撤销栈，只留快照
        assertTrue(board.canUndo());
        board.undo();
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse("清空后应只需一次撤销", board.canUndo());
    }
}
