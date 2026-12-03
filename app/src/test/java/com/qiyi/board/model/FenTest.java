package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 象棋 FEN 编解码：标准开局往返、边界与非法输入。 */
public class FenTest {

    private static final String INITIAL =
            "rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR w - - 0 1";

    @Test
    public void 标准开局编码() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        assertEquals(INITIAL, Fen.encode(board));
    }

    @Test
    public void 标准开局往返一致() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        String fen = Fen.encode(board);

        XiangqiBoard restored = new XiangqiBoard();
        Fen.decodeInto(fen, restored);
        assertEquals(fen, Fen.encode(restored));
        assertEquals(Piece.Kind.RED, restored.sideToMove());
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                assertEquals("位置 (" + r + "," + c + ") 不一致",
                        board.get(r, c), restored.get(r, c));
            }
        }
    }

    @Test
    public void 行棋方与字段个数容错() {
        XiangqiBoard board = new XiangqiBoard();
        Fen.decodeInto("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR b - - 7 42",
                board);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        // 只给棋盘与轮次也能解析
        Fen.decodeInto("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR b", board);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        // 只给棋盘时默认红先
        Fen.decodeInto("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9/RNBAKABNR", board);
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 空盘编码与解析() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        String fen = Fen.encode(board);
        assertTrue(fen.startsWith("9/9/9/9/9/9/9/9/9/9"));

        XiangqiBoard restored = new XiangqiBoard();
        Fen.decodeInto(fen, restored);
        for (int r = 0; r < restored.rows(); r++) {
            for (int c = 0; c < restored.cols(); c++) {
                assertNull(restored.get(r, c));
            }
        }
    }

    @Test
    public void 单段宽度边界与数字9() {
        // 每段 9 列，恰好填满；数字 9 表示整段空格
        XiangqiBoard board = new XiangqiBoard();
        Fen.decodeInto("9/9/9/9/9/9/9/3K5/9/4k4 w", board);
        assertEquals(Piece.XiangqiType.GENERAL, board.get(7, 3).type());
        assertEquals(Piece.Kind.RED, board.get(7, 3).kind());
        assertEquals(Piece.Kind.BLACK, board.get(9, 4).kind());
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 解析后的局面与编码完全对应() {
        XiangqiBoard board = new XiangqiBoard();
        String fen = "9/9/9/9/9/9/9/3K5/9/4k4 b - - 3 21";
        Fen.decodeInto(fen, board);
        assertEquals("9/9/9/9/9/9/9/3K5/9/4k4 b - - 0 1", Fen.encode(board));
    }

    @Test
    public void 非法段数被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        Fen.FenFormatException e = assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("9/9/9/9/9/9/9/9/9 w", board));
        assertTrue(e.getMessage().contains("10 段"));
    }

    @Test
    public void 段宽不足或超出被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("8/9/9/9/9/9/9/9/9/9 w", board));
        assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("10/9/9/9/9/9/9/9/9/9 w", board));
        assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("9/9/9/9/9/9/9/9/9/RNBAKABNRR w", board));
    }

    @Test
    public void 非法字符与非法行棋方被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        Fen.FenFormatException bad = assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("x8/9/9/9/9/9/9/9/9/9 w", board));
        assertTrue(bad.getMessage().contains("无法识别"));

        Fen.FenFormatException side = assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("9/9/9/9/9/9/9/9/9/9 x", board));
        assertTrue(side.getMessage().contains("行棋方"));
    }

    @Test
    public void 空输入被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        assertThrows(Fen.FenFormatException.class, () -> Fen.decodeInto(null, board));
        assertThrows(Fen.FenFormatException.class, () -> Fen.decodeInto("   ", board));
    }

    @Test
    public void 解析失败不破坏原局面() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        String before = Fen.encode(board);
        assertThrows(Fen.FenFormatException.class,
                () -> Fen.decodeInto("rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C5C1/9", board));
        assertEquals(before, Fen.encode(board));
    }

    @Test
    public void 导入后可一次撤销回原局面() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        String initial = Fen.encode(board);

        Fen.decodeInto("9/9/9/9/9/9/9/9/9/4k4 w", board);        assertNull(board.get(0, 0));
        assertTrue(board.canUndo());
        board.undo();
        assertEquals(initial, Fen.encode(board));
        assertTrue(!board.canUndo());
    }

    @Test
    public void 初始FEN常量与标准开局一致() {
        assertEquals(INITIAL, Fen.initialFen());
    }

    @Test
    public void 大写在红小写在黑() {
        XiangqiBoard board = new XiangqiBoard();
        Fen.decodeInto("9/9/9/9/9/9/9/9/9/K7k w", board);
        assertEquals(Piece.Kind.RED, board.get(9, 0).kind());
        assertEquals(Piece.Kind.BLACK, board.get(9, 8).kind());
        assertEquals("9/9/9/9/9/9/9/9/9/K7k w - - 0 1", Fen.encode(board));
    }
}
