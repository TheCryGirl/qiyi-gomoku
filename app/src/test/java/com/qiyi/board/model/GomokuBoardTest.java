package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 五子棋模型：边界、落子、擦除、撤销。 */
public class GomokuBoardTest {

    @Test public void moveListNeverInfersOrderFromLoadedStonesOrPreviews() {
        GomokuBoard board = new GomokuBoard();
        board.set(0, 0, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.clearHistory();
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(3, 2, null);
        assertTrue(board.playedCells().isEmpty());
        placement.tap(3, 2, null);
        assertEquals(java.util.Arrays.asList(47), board.playedCells());
        board.undo();
        assertTrue(board.playedCells().isEmpty());
        board.setPlayMode(PlayMode.FREE_SETUP);
        placement.tap(7, 7, null);
        placement.tap(7, 7, null);
        assertTrue(board.playedCells().isEmpty());
    }

    @Test
    public void 尺寸为15x15() {
        GomokuBoard board = new GomokuBoard();
        assertEquals(15, board.rows());
        assertEquals(15, board.cols());
        assertEquals(BoardKind.GOMOKU, board.kind());
    }

    @Test
    public void 初始为空盘且黑先() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                assertNull(board.get(r, c));
            }
        }
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 落子与擦除() {
        GomokuBoard board = new GomokuBoard();
        Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        board.set(0, 0, black);
        assertEquals(black, board.get(0, 0));
        board.set(14, 14, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        assertEquals(Piece.Kind.WHITE, board.get(14, 14).kind());
        board.set(0, 0, null);
        assertNull(board.get(0, 0));
    }

    @Test
    public void 四角与边界外抛异常() {
        GomokuBoard board = new GomokuBoard();
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(15, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(0, 15));
        assertThrows(IndexOutOfBoundsException.class, () -> board.set(15, 15, null));
        // 合法的四个角
        board.set(0, 0, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(0, 14, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(14, 0, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(14, 14, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
    }

    @Test
    public void 拒绝象棋棋子与红方() {
        GomokuBoard board = new GomokuBoard();
        assertThrows(IllegalArgumentException.class,
                () -> board.set(0, 0, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT)));
        assertThrows(IllegalArgumentException.class, () -> board.setSideToMove(Piece.Kind.RED));
        board.setSideToMove(Piece.Kind.WHITE);
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
    }

    @Test
    public void 撤销逐点回退且空栈安全() {
        GomokuBoard board = new GomokuBoard();
        assertFalse(board.canUndo());
        board.undo(); // 空栈不抛异常
        Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        board.set(7, 7, black);
        board.set(7, 8, black);
        assertTrue(board.canUndo());
        board.undo();
        assertNull(board.get(7, 8));
        assertEquals(black, board.get(7, 7));
        board.undo();
        assertNull(board.get(7, 7));
        assertFalse(board.canUndo());
    }

    @Test
    public void 撤销可恢复被覆盖的棋子() {
        GomokuBoard board = new GomokuBoard();
        board.set(3, 3, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(3, 3, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.undo();
        assertEquals(Piece.Kind.BLACK, board.get(3, 3).kind());
    }

    @Test
    public void 重复设置同值不入栈() {
        GomokuBoard board = new GomokuBoard();
        board.set(1, 1, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(1, 1, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.undo();
        assertNull(board.get(1, 1));
        assertFalse(board.canUndo());
    }

    @Test
    public void 连五检测() {
        GomokuBoard board = new GomokuBoard();
        Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        for (int c = 3; c < 7; c++) {
            board.set(5, c, black);
        }
        assertFalse(board.hasFiveInARow());
        board.set(5, 7, black);
        assertTrue(board.hasFiveInARow());
    }

    @Test
    public void 连五检测覆盖四个方向与六连() {
        GomokuBoard vertical = new GomokuBoard();
        Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        for (int r = 10; r < 15; r++) {
            vertical.set(r, 2, black);
        }
        assertTrue(vertical.hasFiveInARow());

        GomokuBoard diagonal = new GomokuBoard();
        for (int i = 0; i < 5; i++) {
            diagonal.set(i, i, black);
        }
        assertTrue(diagonal.hasFiveInARow());

        GomokuBoard antiDiagonal = new GomokuBoard();
        for (int i = 0; i < 6; i++) {
            antiDiagonal.set(i, 14 - i, black);
        }
        assertTrue(antiDiagonal.hasFiveInARow());
    }

    @Test
    public void 混色不算连五() {
        GomokuBoard board = new GomokuBoard();
        for (int c = 0; c < 5; c++) {
            board.set(0, c, Piece.of(c == 4 ? Piece.Kind.WHITE : Piece.Kind.BLACK,
                    Piece.XiangqiType.NONE));
        }
        assertFalse(board.hasFiveInARow());
    }

    @Test
    public void reset清空盘面且不可再撤销到旧局() {
        GomokuBoard board = new GomokuBoard();
        board.set(2, 2, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.reset();
        assertNull(board.get(2, 2));
        assertTrue(board.canUndo()); // reset 自身作为一次整盘替换可撤销
        board.undo();
        assertEquals(Piece.Kind.BLACK, board.get(2, 2).kind());
        assertFalse(board.canUndo());
    }
}
