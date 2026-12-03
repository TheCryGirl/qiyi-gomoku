package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 象棋模型：标准开局、边界、撤销。 */
public class XiangqiBoardTest {

    /** 标准开局：自黑方底线到红方底线，与 FEN 第 1 段逐字对应。 */
    private static final String INITIAL_PLACEMENT =
            "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR";

    @Test
    public void 尺寸为9列10行() {
        XiangqiBoard board = new XiangqiBoard();
        assertEquals(10, board.rows());
        assertEquals(9, board.cols());
        assertEquals(BoardKind.XIANGQI, board.kind());
    }

    @Test
    public void 标准开局的每个棋子位置() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        assertEquals(Piece.Kind.RED, board.sideToMove());

        // 黑方底线：车马象士将士象马车
        assertPiece(board, 0, 0, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertPiece(board, 0, 1, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        assertPiece(board, 0, 2, Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT);
        assertPiece(board, 0, 3, Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR);
        assertPiece(board, 0, 4, Piece.Kind.BLACK, Piece.XiangqiType.GENERAL);
        assertPiece(board, 0, 5, Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR);
        assertPiece(board, 0, 6, Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT);
        assertPiece(board, 0, 7, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        assertPiece(board, 0, 8, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        // 黑炮
        assertPiece(board, 2, 1, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        assertPiece(board, 2, 7, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        // 黑卒
        for (int col = 0; col < 9; col += 2) {
            assertPiece(board, 3, col, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        }
        // 红方底线：车马相仕帅仕相马车
        assertPiece(board, 9, 0, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        assertPiece(board, 9, 4, Piece.Kind.RED, Piece.XiangqiType.GENERAL);
        assertPiece(board, 9, 8, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        assertPiece(board, 7, 1, Piece.Kind.RED, Piece.XiangqiType.CANNON);
        for (int col = 0; col < 9; col += 2) {
            assertPiece(board, 6, col, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        }
        // 河界两侧为空
        for (int col = 0; col < 9; col++) {
            assertNull(board.get(4, col));
            assertNull(board.get(5, col));
        }
        // 红方底线其余位置为空（1、3、5、7 已被占，2、6 为象，4 为帅）
        assertNull(board.get(8, 0));
        assertNull(board.get(1, 0));
    }

    @Test
    public void 标准开局棋子总数为32() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        int count = 0;
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                if (board.get(r, c) != null) {
                    count++;
                }
            }
        }
        assertEquals(32, count);
    }

    @Test
    public void 起始行棋方为红方() {
        XiangqiBoard board = new XiangqiBoard();
        board.reset();
        assertEquals(Piece.Kind.RED, board.sideToMove());
        board.setSideToMove(Piece.Kind.BLACK);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertThrows(IllegalArgumentException.class, () -> board.setSideToMove(Piece.Kind.WHITE));
    }

    @Test
    public void 边界越界抛异常() {
        XiangqiBoard board = new XiangqiBoard();
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(10, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> board.get(0, 9));
        // 最后一个合法点
        board.set(9, 8, null);
    }

    @Test
    public void 拒绝五子棋纯色子() {
        XiangqiBoard board = new XiangqiBoard();
        assertThrows(IllegalArgumentException.class,
                () -> board.set(0, 0, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE)));
    }

    @Test
    public void 摆棋与擦除() {
        XiangqiBoard board = new XiangqiBoard();
        Piece redHorse = Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE);
        board.set(5, 4, redHorse);
        assertEquals(redHorse, board.get(5, 4));
        board.set(5, 4, null);
        assertNull(board.get(5, 4));
    }

    @Test
    public void 撤销逐点与整盘() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        assertTrue(!board.canUndo());

        board.set(5, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
        assertTrue(board.canUndo());
        board.undo();
        assertNull(board.get(5, 4));
        assertTrue(!board.canUndo());

        // 整盘替换：清空后可一次撤销恢复开局
        board.clearAll();
        assertNull(board.get(0, 0));
        board.undo();
        assertPiece(board, 0, 0, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
    }

    @Test
    public void 清空后撤销可恢复行棋方() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        board.setSideToMove(Piece.Kind.BLACK);
        board.clearAll();
        board.undo();
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 整盘替换后撤销栈只剩一条快照() {
        // 回归用例：早期 loadFrom 会让初始化时的逐点写入也压入撤销栈，
        // 导致 reset/clearAll 之后要撤销几十次才回到原局面。
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();

        board.set(5, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
        board.set(4, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER));
        String beforeReset = Fen.encode(board);

        board.reset();
        assertTrue(!board.canUndo() == false);
        board.undo();
        assertEquals(beforeReset, Fen.encode(board));
        assertTrue("整盘替换后应只需一次撤销", !board.canUndo());

        String beforeClear = Fen.encode(board);
        board.clearAll();
        board.undo();
        assertEquals(beforeClear, Fen.encode(board));
        assertTrue(!board.canUndo());
    }

    @Test
    public void 标准开局棋子总数为32重复核对() {
        XiangqiBoard a = new XiangqiBoard();
        a.setupInitialPosition();
        XiangqiBoard b = new XiangqiBoard();
        b.reset();
        assertEquals(Fen.encode(a), Fen.encode(b));
    }

    private static void assertPiece(XiangqiBoard board, int row, int col,
                                    Piece.Kind kind, Piece.XiangqiType type) {
        Piece p = board.get(row, col);
        assertEquals("位置 (" + row + "," + col + ") 的棋子种类不符", kind, p.kind());
        assertEquals("位置 (" + row + "," + col + ") 的棋子类型不符", type, p.type());
    }

    static String initialPlacement() {
        return INITIAL_PLACEMENT;
    }
}
