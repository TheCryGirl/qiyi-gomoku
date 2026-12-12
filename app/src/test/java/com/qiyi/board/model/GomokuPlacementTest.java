package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * 五子棋「两步落子」回归：第一下只预选、第二下同一点落子并换手、已占点不可覆盖。
 *
 * <p>直接驱动生产状态机 {@link GomokuPlacement}。
 */
public class GomokuPlacementTest {

    private GomokuBoard board;
    private GomokuPlacement placement;
    private final Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
    private final Piece white = Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);

    @Before
    public void setUp() {
        board = new GomokuBoard();
        board.reset();
        board.clearHistory();
        placement = new GomokuPlacement(board);
    }

    @Test
    public void 第一击只预选不改盘面不换手() {
        GomokuPlacement.Result r = placement.tap(7, 7, black);

        assertEquals(GomokuPlacement.Result.Kind.PENDING, r.kind());
        assertFalse(r.boardChanged());
        assertNull(board.get(7, 7));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse("预选不该产生可撤销记录", board.canUndo());
        assertTrue(placement.hasPending());
    }

    @Test
    public void 第二击同点落子并自动换手() {
        placement.tap(7, 7, black);
        GomokuPlacement.Result r = placement.tap(7, 7, black);

        assertEquals(GomokuPlacement.Result.Kind.PLACED, r.kind());
        assertTrue(r.boardChanged());
        assertEquals(black, board.get(7, 7));
        assertEquals("落子后应换成白方", Piece.Kind.WHITE, board.sideToMove());
        assertFalse(placement.hasPending());
    }

    @Test
    public void 一次撤销同时撤掉落子与换手() {
        placement.tap(7, 7, black);
        placement.tap(7, 7, black);

        assertTrue(board.canUndo());
        board.undo();
        assertNull("撤销一次就该少一个子", board.get(7, 7));
        assertEquals("撤销一次就该还原行棋方", Piece.Kind.BLACK, board.sideToMove());
        assertFalse(board.canUndo());
    }

    @Test
    public void 点其他空点改预选() {
        placement.tap(7, 7, black);
        GomokuPlacement.Result r = placement.tap(3, 4, black);

        assertEquals(GomokuPlacement.Result.Kind.PENDING, r.kind());
        assertEquals(3, placement.pendingRow());
        assertEquals(4, placement.pendingCol());
        assertNull(board.get(7, 7));
        assertNull(board.get(3, 4));
    }

    @Test
    public void 点已占点不覆盖不换轮次() {
        board.set(7, 7, black);
        board.clearHistory();
        board.setSideToMove(Piece.Kind.WHITE);
        board.clearHistory();

        GomokuPlacement.Result r = placement.tap(7, 7, white);

        assertEquals(GomokuPlacement.Result.Kind.IGNORED, r.kind());
        assertFalse(r.boardChanged());
        assertEquals(Piece.Kind.BLACK, board.get(7, 7).kind());
        assertEquals("点已占点不能翻转轮次", Piece.Kind.WHITE, board.sideToMove());
        assertFalse(board.canUndo());
        assertFalse(placement.hasPending());
    }

    @Test
    public void 已占点会清掉遗留预选() {
        placement.tap(5, 5, black);
        assertTrue(placement.hasPending());
        board.set(6, 6, white);

        GomokuPlacement.Result r = placement.tap(6, 6, black);
        assertEquals(GomokuPlacement.Result.Kind.IGNORED, r.kind());
        assertFalse("不能因为预选而把 (5,5) 落子", placement.hasPending());
        assertNull(board.get(5, 5));
    }

    @Test
    public void 自动换色连续三手黑白交替() {
        // 传 null = 完全按 sideToMove 自动取色（生产默认路径）
        assertEquals(Piece.Kind.BLACK, placement.nextPiece().kind());
        placement.tap(0, 0, null);
        placement.tap(0, 0, null);
        assertEquals(Piece.Kind.BLACK, board.get(0, 0).kind());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());

        assertEquals("第二手必须自动变白", Piece.Kind.WHITE, placement.nextPiece().kind());
        placement.tap(1, 1, null);
        placement.tap(1, 1, null);
        assertEquals(Piece.Kind.WHITE, board.get(1, 1).kind());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());

        assertEquals("第三手自动回黑", Piece.Kind.BLACK, placement.nextPiece().kind());
        placement.tap(2, 2, null);
        placement.tap(2, 2, null);
        assertEquals(Piece.Kind.BLACK, board.get(2, 2).kind());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
    }

    @Test
    public void 已占点在自动取色下同样不覆盖不换轮次() {
        board.set(4, 4, white);
        board.clearHistory();
        board.setSideToMove(Piece.Kind.BLACK);
        board.clearHistory();

        GomokuPlacement.Result r = placement.tap(4, 4, null);
        assertEquals(GomokuPlacement.Result.Kind.IGNORED, r.kind());
        assertEquals(Piece.Kind.WHITE, board.get(4, 4).kind());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse(board.canUndo());
    }

    @Test
    public void 连续多手逐次撤销回到空盘() {
        placement.tap(0, 0, null);
        placement.tap(0, 0, null);
        placement.tap(1, 1, null);
        placement.tap(1, 1, null);
        placement.tap(2, 2, null);
        placement.tap(2, 2, null);
        assertEquals(Piece.Kind.WHITE, board.sideToMove());

        board.undo();                 // 撤第 3 手（黑）：该记录的 sideBefore 是黑
        assertNull(board.get(2, 2));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        board.undo();                 // 撤第 2 手（白）：该记录的 sideBefore 是白
        assertNull(board.get(1, 1));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        board.undo();                 // 撤第 1 手（黑）
        assertNull(board.get(0, 0));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse(board.canUndo());
    }

    @Test
    public void 连续两手交替落子轮次正确() {
        placement.tap(0, 0, black);
        placement.tap(0, 0, black);
        assertEquals(Piece.Kind.WHITE, board.sideToMove());

        placement.tap(1, 1, white);
        placement.tap(1, 1, white);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());

        assertEquals(2, board.get(0, 0).kind() == Piece.Kind.BLACK ? 2 : -1);
        board.undo();
        assertNull(board.get(1, 1));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
    }

    @Test
    public void 擦除两步且不动轮次() {
        board.set(2, 2, black);
        board.clearHistory();

        GomokuPlacement.Result first = placement.eraseTap(2, 2);
        assertEquals(GomokuPlacement.Result.Kind.PENDING, first.kind());
        assertEquals(Piece.Kind.BLACK, board.get(2, 2).kind());

        GomokuPlacement.Result second = placement.eraseTap(2, 2);
        assertEquals(GomokuPlacement.Result.Kind.PLACED, second.kind());
        assertNull(board.get(2, 2));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 切换棋种清预选() {
        placement.tap(7, 7, black);
        placement.clearPending();
        assertFalse(placement.hasPending());
    }

    /**
     * 终局判定必须与棋盘同一口径：黑白两色在 4、5、6、8、9 位补上缺口 7 之后是六连，
     * 无禁手规则下六连同样算赢。旧实现只认「恰好五连」，补缺口后漏判终局。
     */
    @Test
    public void 补缺口成六连即终局且不可再落子() {
        for (Piece piece : new Piece[]{black, white}) {
            setUp();
            for (int col : new int[]{4, 5, 6, 8, 9}) {
                board.set(7, col, piece);
            }
            board.clearHistory();
            board.setSideToMove(piece.kind());
            board.clearHistory();

            placement.tap(7, 7, piece);
            assertEquals(GomokuPlacement.Result.Kind.PLACED, placement.tap(7, 7, piece).kind());
            assertEquals(piece, board.get(7, 7));
            assertTrue("补上 7 之后应连成五子（六连也算）", board.hasFiveInARow());

            // 终局后二击空点不能再落子：只得到 IGNORED，盘面与轮次都不变
            Piece.Kind side = board.sideToMove();
            placement.tap(0, 0, null);
            GomokuPlacement.Result blocked = placement.tap(0, 0, null);
            assertEquals(GomokuPlacement.Result.Kind.IGNORED, blocked.kind());
            assertFalse(blocked.boardChanged());
            assertNull("终局后不能再落子", board.get(0, 0));
            assertEquals(side, board.sideToMove());
            assertFalse(placement.hasPending());

            // 撤销可以继续：撤掉胜着后回到未终局，仍能正常落子
            board.undo();
            assertNull(board.get(7, 7));
            assertFalse(board.hasFiveInARow());
            placement.tap(0, 0, null);
            assertEquals(GomokuPlacement.Result.Kind.PLACED, placement.tap(0, 0, null).kind());
            assertEquals(piece.kind(), board.get(0, 0).kind());
        }
    }

    /** 连珠黑棋长连禁手、白棋无禁手；白棋六连同样直接终局。 */
    @Test
    public void 连珠白方六连即终局() {
        board.setRule(GomokuRule.RENJU);
        for (int col : new int[]{4, 5, 6, 8, 9}) {
            board.set(7, col, white);
        }
        board.clearHistory();
        board.setSideToMove(Piece.Kind.WHITE);
        board.clearHistory();

        placement.tap(7, 7, white);
        assertEquals(GomokuPlacement.Result.Kind.PLACED, placement.tap(7, 7, white).kind());
        assertTrue("白方无禁手，六连也算连五", board.hasFiveInARow());

        placement.tap(0, 0, null);
        assertEquals(GomokuPlacement.Result.Kind.IGNORED, placement.tap(0, 0, null).kind());
        assertNull(board.get(0, 0));
    }
}
