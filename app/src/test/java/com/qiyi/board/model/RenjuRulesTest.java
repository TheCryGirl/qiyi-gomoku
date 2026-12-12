package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.engine.PositionValidator;
import com.qiyi.board.engine.SearchRequest;

import org.junit.Test;

/**
 * 连珠有禁手规则完整测试。纯 Java 真实行为验证，绝无字符串伪判。
 */
public class RenjuRulesTest {

    private static Piece black() {
        return Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
    }

    private static Piece white() {
        return Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);
    }

    @Test
    public void 白棋无禁手且长连算胜() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 构造黑棋双三骨架：(7, 6), (7, 8), (6, 7), (8, 7)
        board.set(7, 6, black());
        board.set(7, 8, black());
        board.set(6, 7, black());
        board.set(8, 7, black());

        // 轮到白棋走：在黑棋双三点 (7, 7) 走白子完全豁免，不会被判禁手
        board.setSideToMove(Piece.Kind.WHITE);
        GomokuPlacement placement = new GomokuPlacement(board);
        GomokuPlacement.Result r1 = placement.tap(7, 7, null);
        assertEquals(GomokuPlacement.Result.Kind.PENDING, r1.kind());
        GomokuPlacement.Result r2 = placement.tap(7, 7, null);
        assertEquals(GomokuPlacement.Result.Kind.PLACED, r2.kind());
        assertNull(r2.forbiddenReason());
        assertEquals(Piece.Kind.WHITE, board.get(7, 7).kind());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());

        // 白棋长连落子测试：白棋在 (0, 0..4) 放 5 颗，再走 (0, 5) 形成 6 连长连
        GomokuBoard boardOverline = new GomokuBoard();
        boardOverline.setRule(GomokuRule.RENJU);
        boardOverline.setPlayMode(PlayMode.FREE_SETUP);
        for (int c = 0; c <= 4; c++) {
            boardOverline.set(0, c, white());
        }
        boardOverline.setSideToMove(Piece.Kind.WHITE);
        GomokuPlacement pOverline = new GomokuPlacement(boardOverline);
        pOverline.tap(0, 5, null);
        GomokuPlacement.Result rOverline = pOverline.tap(0, 5, null);
        assertEquals(GomokuPlacement.Result.Kind.PLACED, rOverline.kind());
        assertEquals(Piece.Kind.WHITE, boardOverline.get(0, 5).kind());
        // 白棋长连在连珠中合法成胜，hasFiveInARow 应为 true
        assertTrue(boardOverline.hasFiveInARow());
    }

    @Test
    public void 黑棋长连禁手() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        for (int c = 2; c <= 6; c++) {
            board.set(7, c, black());
        }
        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.OVERLINE, v);
        assertEquals("长连禁手", v.reason());
        assertTrue(v.isForbidden());
    }

    @Test
    public void 黑棋标准双四禁手() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 横向冲四：(7, 5), (7, 6), (7, 8)，落 (7, 7) 成四
        board.set(7, 5, black());
        board.set(7, 6, black());
        board.set(7, 8, black());
        // 纵向冲四：(5, 7), (6, 7), (8, 7)，落 (7, 7) 成四
        board.set(5, 7, black());
        board.set(6, 7, black());
        board.set(8, 7, black());

        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.DOUBLE_FOUR, v);
        assertEquals("双四禁手", v.reason());
    }

    @Test
    public void 黑棋同行同线双四反例() {
        // 同行 r7 黑列 {3, 5, 7, 9}，落 (7, 6)
        // 四1: {3, 5, 6, 7}（补 4 成五）；四2: {5, 6, 7, 9}（补 8 成五）
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        board.set(7, 3, black());
        board.set(7, 5, black());
        board.set(7, 7, black());
        board.set(7, 9, black());

        ForbiddenVerdict v = board.checkForbidden(7, 6);
        assertEquals(ForbiddenVerdict.DOUBLE_FOUR, v);
    }

    @Test
    public void 单一直活四两端不误判为双四() {
        // 横向 {4, 5, 6}，落 (7, 7) 成 _XXXX_，两端 3 和 8 均成五但属于同一四集合
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        board.set(7, 4, black());
        board.set(7, 5, black());
        board.set(7, 6, black());

        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.NONE, v);
    }

    @Test
    public void 黑棋标准双三禁手() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 横向连三：(7, 6), (7, 8)，落 (7, 7) 成 _XXX_
        board.set(7, 6, black());
        board.set(7, 8, black());
        // 纵向连三：(6, 7), (8, 7)，落 (7, 7) 成 _XXX_
        board.set(6, 7, black());
        board.set(8, 7, black());

        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.DOUBLE_THREE, v);
        assertEquals("双三禁手", v.reason());
    }

    @Test
    public void 边缘假三排除() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 根在 (7, 1)：
        // 横向黑 (7, 0), (7, 2)，落 (7, 1) 成横向 (7, 0..2)
        // 因列 0 为棋盘最左边界，左端无法开放成活四，故横向为假三（冲三）
        board.set(7, 0, black());
        board.set(7, 2, black());
        // 纵向合法活三：(6, 1), (8, 1)，落 (7, 1) 纵向成 _XXX_（行 5 与 9 均在盘内且为空）
        board.set(6, 1, black());
        board.set(8, 1, black());

        ForbiddenVerdict v = board.checkForbidden(7, 1);
        // 仅有一个真三，不构成双三禁手，应为 NONE
        assertEquals(ForbiddenVerdict.NONE, v);

        // 镜像对照：若横向挪离边界，根在 (7, 3)，横向 (7, 2), (7, 4)，纵向 (6, 3), (8, 3)
        // 此时两端均开放，两个真三形成双三禁手
        GomokuBoard control = new GomokuBoard();
        control.setRule(GomokuRule.RENJU);
        control.set(7, 2, black());
        control.set(7, 4, black());
        control.set(6, 3, black());
        control.set(8, 3, black());
        assertEquals(ForbiddenVerdict.DOUBLE_THREE, control.checkForbidden(7, 3));
    }

    @Test
    public void 封闭三假三排除() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 白棋堵在 (7, 5)，黑棋 (7, 6), (7, 8)，落 (7, 7) 横向被白棋封闭成冲三（无法成活四）
        board.set(7, 5, white());
        board.set(7, 6, black());
        board.set(7, 8, black());
        // 纵向真活三：(6, 7), (8, 7)
        board.set(6, 7, black());
        board.set(8, 7, black());

        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.NONE, v);
    }

    @Test
    public void 延伸点同手成五假三排除() {
        // 根 (7, 7)，黑 (7, 6), (7, 8), (6, 7), (8, 7)
        // 列 5 与 9 分别放置行 3,4,5,6 的黑子
        // 横三仅能扩 (7, 5) 与 (7, 9)，两点落子均同手纵向达成 3..7 精确五连
        // 依 RIF 规则“without at the same time attaining five”，横向为假三
        // 纵向为真三，故根 (7, 7) 不是双三，应为 NONE
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        board.set(7, 6, black());
        board.set(7, 8, black());
        board.set(6, 7, black());
        board.set(8, 7, black());

        for (int r = 3; r <= 6; r++) {
            board.set(r, 5, black());
            board.set(r, 9, black());
        }

        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.NONE, v);
    }

    @Test
    public void 延伸点禁手假三排除() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 横向跳三：(7, 3), (7, 4), (7, 6)，落 (7, 7) 无用，只能在 (7, 5) 补成活四
        board.set(7, 3, black());
        board.set(7, 4, black());
        // 待测落子点设在 (7, 6)
        // 在列 5 构造纵向冲四：(5, 5), (6, 5), (8, 5)
        // 这样一旦黑棋在 (7, 5) 补子，(7, 5) 同时形成横向四与纵向四，是双四禁手！
        board.set(5, 5, black());
        board.set(6, 5, black());
        board.set(8, 5, black());

        // 另加一条纵向真活三：(5, 6), (8, 6)，落 (7, 6) 成纵向活三
        board.set(5, 6, black());
        board.set(8, 6, black());

        // 落 (7, 6)：横向因唯一冲四点 (7, 5) 为双四禁手，横向成假三；纵向是真活三
        ForbiddenVerdict v = board.checkForbidden(7, 6);
        assertEquals(ForbiddenVerdict.NONE, v);
    }

    @Test
    public void 五连优先于长连与禁手() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        // 横向精确成五：(7, 3), (7, 4), (7, 5), (7, 6)，落 (7, 7) 正好 5 颗
        board.set(7, 3, black());
        board.set(7, 4, black());
        board.set(7, 5, black());
        board.set(7, 6, black());
        // 纵向长连：(2, 7), (3, 7), (4, 7), (5, 7), (6, 7)，落 (7, 7) 会成 6 连长连
        for (int r = 2; r <= 6; r++) {
            board.set(r, 7, black());
        }

        // RIF 9.2 与 Rapfi 明确：成五优先！绝非长连禁手
        ForbiddenVerdict v = board.checkForbidden(7, 7);
        assertEquals(ForbiddenVerdict.NONE, v);
    }

    @Test
    public void 两步落子状态机在禁手时的行为() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        board.reset(); // 黑先

        // 构造双三局面，等待落 (7, 7)
        board.set(7, 6, black());
        board.set(7, 8, black());
        board.set(6, 7, black());
        board.set(8, 7, black());
        board.clearHistory();

        GomokuPlacement placement = new GomokuPlacement(board);

        // 第一次点 (7, 7)：允许预选！
        GomokuPlacement.Result r1 = placement.tap(7, 7, null);
        assertEquals(GomokuPlacement.Result.Kind.PENDING, r1.kind());
        assertTrue(placement.hasPending());
        assertEquals(7, placement.pendingRow());
        assertEquals(7, placement.pendingCol());
        assertTrue(board.isEmpty(7, 7));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse(board.canUndo());

        // 第二次点 (7, 7)：确认落子时拦截禁手！
        GomokuPlacement.Result r2 = placement.tap(7, 7, null);
        assertEquals(GomokuPlacement.Result.Kind.FORBIDDEN, r2.kind());
        assertEquals("双三禁手", r2.forbiddenReason());
        assertFalse(r2.boardChanged());
        assertTrue(board.isEmpty(7, 7)); // 未落子
        assertEquals(Piece.Kind.BLACK, board.sideToMove()); // 未换手
        assertFalse(board.canUndo()); // 未写撤销历史
        assertFalse(placement.hasPending()); // 预选标记已清除

        // 擦除与其他点仍然可编辑
        GomokuPlacement.Result r3 = placement.tap(0, 0, null);
        assertEquals(GomokuPlacement.Result.Kind.PENDING, r3.kind());
        assertEquals(0, placement.pendingRow());
    }

    @Test
    public void 快照与请求规则传递() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        board.set(7, 7, black());

        GomokuBoard copy = board.copy();
        assertEquals(GomokuRule.RENJU, copy.rule());
        assertNotNull(copy.get(7, 7));

        SearchRequest req = SearchRequest.builder(board, "7,7,1", 100L).build();
        assertEquals(GomokuRule.RENJU, req.gomokuRule());
        assertEquals(4, req.ruleCode());
    }

    @Test
    public void 局面校验器在连珠模式下的长连与五连() {
        GomokuBoard board = new GomokuBoard();
        board.setRule(GomokuRule.RENJU);
        board.reset();

        // 纯黑方 6 连长连（无五连，白棋分散不连五）：应拒绝且原因含长连禁手
        for (int c = 0; c < 6; c++) {
            board.set(7, c, black());
        }
        for (int c = 0; c < 5; c++) {
            board.set(8, c * 2, white());
        }
        board.setSideToMove(Piece.Kind.WHITE);

        PositionValidator.Result r1 = PositionValidator.validate(board);
        assertFalse(r1.ok());
        assertTrue(r1.message().contains("长连禁手"));
        assertFalse(r1.message().contains("连成五子"));

        // 黑方同时成五与长连（成五优先于长连禁手）：
        // 横向 (7, 5..9) 精确成五，纵向 (4..9, 7) 六连长连，交于 (7, 7)，共 10 颗黑子
        // 白方 9 颗分散子，轮到白走。应判“连成五子（终局）”而非“长连禁手（非法局面）”
        GomokuBoard boardFiveAndOverline = new GomokuBoard();
        boardFiveAndOverline.setRule(GomokuRule.RENJU);
        boardFiveAndOverline.reset();
        for (int c = 5; c <= 9; c++) {
            boardFiveAndOverline.set(7, c, black());
        }
        for (int r = 4; r <= 9; r++) {
            boardFiveAndOverline.set(r, 7, black());
        }
        int[][] whiteCoords = {
                {0, 0}, {0, 2}, {0, 4}, {0, 6}, {0, 8}, {0, 10}, {0, 12}, {1, 0}, {1, 2}
        };
        for (int[] wc : whiteCoords) {
            boardFiveAndOverline.set(wc[0], wc[1], white());
        }
        boardFiveAndOverline.setSideToMove(Piece.Kind.WHITE);

        PositionValidator.Result rBoth = PositionValidator.validate(boardFiveAndOverline);
        assertFalse(rBoth.ok());
        assertTrue(rBoth.message().contains("连成五子"));
        assertFalse(rBoth.message().contains("长连禁手"));

        // 白方 6 连在连珠中是合法成胜（终局）
        GomokuBoard boardWhite = new GomokuBoard();
        boardWhite.setRule(GomokuRule.RENJU);
        boardWhite.reset();
        // 黑方 6 颗分散子，不连成五子亦无禁手
        for (int c = 0; c < 6; c++) {
            boardWhite.set(0, c * 2, black());
        }
        for (int c = 0; c < 6; c++) {
            boardWhite.set(7, c, white());
        }
        boardWhite.setSideToMove(Piece.Kind.BLACK);

        PositionValidator.Result r2 = PositionValidator.validate(boardWhite);
        assertFalse(r2.ok());
        assertTrue(r2.message().contains("连成五子"));
    }
}
