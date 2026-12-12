package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.BitSet;

import org.junit.Test;

/**
 * 比赛开局流程回归：Swap2 三子与三种选择、RIF 三手交换与五手两打、自由/连珠直接对局。
 *
 * <p>直接驱动生产状态机 {@link OpeningFlow} 与 {@link GomokuPlacement}，纯 JVM，不依赖 Android。
 */
public class OpeningFlowTest {

    @Test public void badArchiveNeverMutatesLiveStateOrUndo() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(1, 2).ok());
        String before = f.exportState();
        for (String bad : new String[]{before.split("\\|", -1)[0] + "|1|0|0|0|0|0|225",
                "NORMAL|x|0|0|0|0|1|", "FIFTH_PLACE|1|0|1|0|0|0|225",
                "FIFTH_PLACE|1|0|1|0|0|0|-1", "FIFTH_PLACE|1|0|1|0|0|0|112",
                "FIFTH_REMOVE|2|0|1|0|0|0|17,17", "FIFTH_REMOVE|2|0|1|0|0|0|17,31",
                "FIFTH_REMOVE|2|0|1|0|0|0|17", "SO_OFFERS|0|3|1|0|0|0|17",
                "FIFTH_PLACE|1|0|1|x|0|0|17", before + "|", before + ","}) {
            assertFalse(bad, f.importState(bad));
            assertEquals(before, f.exportState());
            org.junit.Assert.assertArrayEquals(new int[]{1,2}, f.pendingOffers());
        }
        assertTrue(f.undo());
        assertEquals(0, f.pendingOffers().length);
    }

    @Test public void rifRestoreCanDeleteThenUndoAndChooseAgain() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(1, 2).ok());
        assertTrue(f.tap(1, 3).ok());
        OpeningFlow restored = new OpeningFlow(board, f.mode());
        assertTrue(restored.importState(f.exportState()));
        assertTrue(restored.tap(1, 2).ok());
        assertEquals(black, board.get(1, 3));
        assertTrue(restored.undo());
        org.junit.Assert.assertArrayEquals(new int[]{1,2,1,3}, restored.pendingOffers());
        assertTrue(restored.tap(1, 3).ok());
        assertEquals(black, board.get(1, 2));
    }

    @Test public void undoOfferPreservesActualOpeningMovesNotCandidates() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(1, 2).ok());
        assertTrue(f.tap(1, 3).ok());
        assertTrue(f.undo());
        assertEquals(java.util.Arrays.asList(112,96,80,0), board.playedCells());
        assertTrue(f.undo());
        assertTrue(f.undo());
        assertEquals(java.util.Arrays.asList(112,96,80), board.playedCells());
    }

    @Test public void undoFourthDoesNotAlsoUndoSwap() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.undo());
        assertEquals(3, stoneCount());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue(f.swapDecided());
        assertTrue(f.undo());
        assertEquals(OpeningFlow.Phase.SWAP3, f.phase());
    }

    @Test public void declarationAndOfferCountsMustMatchStage() {
        OpeningFlow f = soosorvAtDeclare();
        assertTrue(f.declareFifthCount(2).ok());
        assertTrue(f.swap().ok());
        assertFalse(f.importState("SO_OFFERS|0|9|1|1|0|0|"));
        assertFalse(f.importState("SO_OFFERS|0|0|1|1|0|0|"));
        assertFalse(f.importState("SO_OFFERS|0|2|1|1|0|0|17,18"));
        assertFalse(f.importState("SO_CHOOSE|0|2|1|1|0|0|17"));
        assertTrue(f.importState("SO_CHOOSE|0|2|1|1|0|0|17,18"));
        assertTrue(f.tap(1, 2).ok());
    }

    @Test public void onlyLegacyMissingRifCoordinatesMayRestartOffers() {
        OpeningFlow f = rifAtFifthPlace();
        for (String stage : new String[]{"FIFTH_PLACE|1", "FIFTH_REMOVE|2"}) {
            for (int swap = 0; swap <= 1; swap++) {
                String old = stage + "|0|1|" + swap + "|0|0|";
                assertFalse(f.importState(old));
                assertTrue(f.recoverLegacyRif(old));
                assertEquals(OpeningFlow.Phase.FIFTH_PLACE, f.phase());
                assertEquals(0, f.pendingFifthCount());
                assertTrue(f.swapDecided());
                assertEquals(swap == 1, f.swapAccepted());
                assertTrue(f.openingInProgress());
            }
        }
        String before = f.exportState();
        for (String invalid : new String[]{"FIFTH_REMOVE|1|0|1|1|0|0|", "FIFTH_REMOVE|2|0|1|1|0|0|225",
                "FIFTH_REMOVE|2|0|0|1|0|0|", "T_TEN_PLACE|1|0|1|1|0|0|"}) {
            assertFalse(f.recoverLegacyRif(invalid));
            assertEquals(before, f.exportState());
        }
        board.setSideToMove(Piece.Kind.WHITE);
        assertFalse(f.recoverLegacyRif("FIFTH_REMOVE|2|0|1|1|0|0|"));
        board.undo();
        board.set(7, 7, null);
        board.set(2, 1, black);
        assertFalse(f.recoverLegacyRif("FIFTH_REMOVE|2|0|1|1|0|0|"));
    }

    /** 直接按棋子与轮次造盘面再建开局流；用于验证导入时的开局可达性。 */
    private OpeningFlow flowFromBoard(OpeningMode mode, Piece.Kind side, int[]... stones) {
        board = new GomokuBoard();
        board.reset();
        for (int[] stone : stones) {
            board.set(stone[0], stone[1], stone[2] == 0 ? black : white);
        }
        board.setSideToMove(side);
        board.clearHistory();
        return new OpeningFlow(board, mode);
    }

    /** 合法开局的存档仍要能恢复：黑 1 天元、白 2 3×3、黑 3 5×5。 */
    @Test public void rifOpeningImportAcceptsLegalAppearance() {
        OpeningFlow f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.WHITE,
                new int[]{7, 7, 0});
        assertTrue(f.importState("OPENING|1|0|0|0|0|0|"));
        assertEquals(OpeningFlow.Phase.OPENING, f.phase());

        f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.BLACK,
                new int[]{7, 7, 0}, new int[]{6, 6, 1});
        assertTrue(f.importState("OPENING|2|0|0|0|0|0|"));

        f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.WHITE,
                new int[]{7, 7, 0}, new int[]{8, 8, 1}, new int[]{5, 9, 0});
        assertTrue("三子齐了就是三手交换阶段", f.importState("SWAP3|0|0|0|0|0|0|"));
        assertEquals(OpeningFlow.Phase.SWAP3, f.phase());
    }

    /** 黑 1 不在天元、白 2 出 3×3、黑 3 出 5×5 都不是可达的开局盘面。 */
    @Test public void rifOpeningImportRejectsStonesOutsideTheirAreas() {
        OpeningFlow f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.WHITE,
                new int[]{0, 0, 0});
        assertFalse("RIF 首手必须天元", f.importState("OPENING|1|0|0|0|0|0|"));
        assertEquals("失败导入不改阶段", OpeningFlow.Phase.NORMAL, f.phase());
        assertFalse(f.hasOpeningUndo());

        f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.BLACK,
                new int[]{7, 7, 0}, new int[]{0, 0, 1});
        assertFalse("白 2 必须落在 3×3 内", f.importState("OPENING|2|0|0|0|0|0|"));

        f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.WHITE,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{0, 1, 0});
        assertFalse("黑 3 必须落在 5×5 内（三手交换存档）", f.importState("SWAP3|0|0|0|0|0|0|"));
    }

    /** 交换记录与白四待落阶段同样按开局几何校验，且失败不污染现场与撤销栈。 */
    @Test public void rifGeometryImportFailureKeepsLiveStateAndUndo() {
        OpeningFlow f = rifAtSwap3();
        board.set(7, 7, null);
        board.set(0, 0, black);
        board.clearHistory();
        String before = f.exportState();
        assertFalse(f.importState("SWAP3|0|0|0|0|0|0|"));
        assertEquals("失败导入不污染现场", before, f.exportState());
        assertTrue("失败导入不清开局撤销栈", f.hasOpeningUndo());
        assertTrue(f.undo());
        assertEquals(black, board.get(7, 7));

        f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.WHITE,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0});
        assertTrue("白四待落的三子开局可恢复", f.importState("NORMAL|0|0|1|0|1|0|"));
        assertTrue(f.openingInProgress());

        f = flowFromBoard(OpeningMode.RIF_THREE_SWAP_FIVE_TWO, Piece.Kind.WHITE,
                new int[]{0, 0, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0});
        assertFalse("黑 1 不在天元不能当作白四待落", f.importState("NORMAL|0|0|1|0|1|0|"));
    }

    /** 单打第 5 手与十打阶段：塔拉山口前四手同样要落在 7×7 以内。 */
    @Test public void taraguchiFifthImportNeedsLegalOpeningStones() {
        OpeningFlow f = flowFromBoard(OpeningMode.TARAGUCHI_10, Piece.Kind.BLACK,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0}, new int[]{4, 4, 1});
        assertTrue("四子合法可恢复单打第 5 手", f.importState("T_FIFTH_ONE|0|0|1|0|0|0|"));

        f = flowFromBoard(OpeningMode.TARAGUCHI_10, Piece.Kind.BLACK,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0}, new int[]{0, 0, 1});
        assertFalse("白 4 不在 7×7 内不算单打阶段", f.importState("T_FIFTH_ONE|0|0|1|0|0|0|"));

        f = flowFromBoard(OpeningMode.TARAGUCHI_10, Piece.Kind.BLACK,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0}, new int[]{4, 4, 1});
        assertTrue("四子合法可恢复十打", f.importState("T_TEN_PLACE|0|0|1|0|0|0|"));

        f = flowFromBoard(OpeningMode.TARAGUCHI_10, Piece.Kind.WHITE,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0}, new int[]{4, 4, 1},
                new int[]{3, 3, 0});
        assertTrue("黑 5 在 9×9 内可恢复第 5 手后的交换",
                f.importState("T_SWAP5|0|0|0|0|0|0|"));

        f = flowFromBoard(OpeningMode.TARAGUCHI_10, Piece.Kind.WHITE,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0}, new int[]{4, 4, 1},
                new int[]{0, 0, 0});
        assertFalse("黑 5 不在 9×9 内", f.importState("T_SWAP5|0|0|0|0|0|0|"));
    }

    /** 其它开局照旧可恢复：Swap2 不限位置，索索夫 26 开局按天元与 3×3、5×5。 */
    @Test public void swap2AndSoosorvImportsStayLegal() {
        OpeningFlow f = flowFromBoard(OpeningMode.SWAP2, Piece.Kind.BLACK,
                new int[]{0, 0, 0}, new int[]{14, 14, 1});
        assertTrue("Swap2 摆子不限位置", f.importState("PLACE_THREE|2|0|0|0|0|0|"));
        assertEquals(OpeningFlow.Phase.PLACE_THREE, f.phase());

        f = flowFromBoard(OpeningMode.SOOSORV_8, Piece.Kind.WHITE,
                new int[]{7, 7, 0}, new int[]{6, 6, 1}, new int[]{5, 5, 0});
        assertTrue(f.importState("SO_SWAP1|0|0|0|0|0|0|"));
        assertEquals(OpeningFlow.Phase.SO_SWAP1, f.phase());
    }

    @Test public void setupResetReturnsToRulePlayAndCanConfirmRifFourth() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(1, 2).ok());
        assertTrue(f.tap(1, 3).ok());
        assertTrue(f.tap(1, 2).ok());
        board.setPlayMode(PlayMode.FREE_SETUP);
        f.restartOpening();
        assertEquals(PlayMode.RULE_BASED, board.playMode());
        assertFalse(board.canUndo());
        assertTrue(f.tap(7, 7).ok());
        assertTrue(f.tap(6, 6).ok());
        assertTrue(f.tap(5, 5).ok());
        assertTrue(f.swap().ok());
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(0, 0, null);
        placement.tap(0, 0, null);
        assertEquals(OpeningFlow.Phase.FIFTH_PLACE, f.phase());
    }

    @Test public void resettingNonTournamentDoesNotExitSetup() {
        for (OpeningMode mode : new OpeningMode[]{OpeningMode.RENJU, OpeningMode.FREESTYLE}) {
            OpeningFlow f = flow(mode);
            board.setPlayMode(PlayMode.FREE_SETUP);
            f.restartOpening();
            assertEquals(PlayMode.FREE_SETUP, board.playMode());
        }
    }

    @Test public void fourthMustBeConfirmedWhiteNotAnEdit() {
        OpeningFlow f = rifAtSwap3();
        assertTrue(f.swap().ok());
        assertTrue(f.openingInProgress());
        assertFalse(f.isOpening()); // 仍由正式两击落子路径处理
        board.set(0, 0, black);
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        board.undo();
        board.set(0, 0, white);
        board.setSideToMove(Piece.Kind.BLACK);
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        board.undo();
        board.undo();
        board.setPlayMode(PlayMode.FREE_SETUP);
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(0, 0, null);
        placement.tap(0, 0, null);
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        board.undo();
        board.setPlayMode(PlayMode.RULE_BASED);
        placement.tap(0, 1, null);
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        placement.tap(0, 1, null);
        assertEquals(OpeningFlow.Phase.FIFTH_PLACE, f.phase());
    }

    @Test public void ordinaryUndoReturnsToOpeningSelectionBeforeRemovingFifth() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(1, 2).ok());
        assertTrue(f.tap(1, 3).ok());
        assertTrue(f.tap(1, 2).ok());
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(2, 0, null);
        placement.tap(2, 0, null);
        assertEquals(white, board.get(2, 0));
        assertFalse(f.hasOpeningUndo());
        board.undo();
        assertTrue(f.hasOpeningUndo());
        assertTrue(f.undo());
        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
        assertTrue(board.isEmpty(1, 3));
        assertTrue(f.tap(1, 3).ok());
        assertEquals(black, board.get(1, 2));
        placement.tap(2, 1, null);
        placement.tap(2, 1, null);
        assertEquals(white, board.get(2, 1));
        assertFalse(f.hasOpeningUndo());
        board.undo();
        assertTrue(f.undo());
        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
    }

    private GomokuBoard board;
    private final Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
    private final Piece white = Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);

    /** 清空盘面并按模式建流；构造后阶段应为该模式的开局初始阶段。 */
    private OpeningFlow flow(OpeningMode mode) {
        board = new GomokuBoard();
        board.reset();
        board.clearHistory();
        return new OpeningFlow(board, mode);
    }

    /** RIF：摆完黑 1（天元）、白 2、黑 3，停在白方的三手交换阶段。 */
    private OpeningFlow rifAtSwap3() {
        OpeningFlow f = flow(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        assertTrue(f.tap(7, 7).ok());
        assertTrue(f.tap(6, 6).ok());
        assertTrue(f.tap(5, 5).ok());
        assertEquals(OpeningFlow.Phase.SWAP3, f.phase());
        return f;
    }

    /** RIF：不交换 → 白 4 走正式落子路径 → 停在黑方的五手两打阶段。 */
    private OpeningFlow rifAtFifthPlace() {
        OpeningFlow f = rifAtSwap3();
        assertTrue(f.declineSwap().ok());
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(0, 0, null);
        placement.tap(0, 0, null);
        assertTrue("白 4 落定后应重新进入开局流程", f.isOpening());
        assertEquals(OpeningFlow.Phase.FIFTH_PLACE, f.phase());
        return f;
    }

    private void swap2PlaceThree(OpeningFlow f) {
        assertTrue(f.tap(0, 0).ok());
        assertTrue(f.tap(14, 14).ok());
        assertTrue(f.tap(0, 14).ok());
        assertEquals(OpeningFlow.Phase.CHOOSE, f.phase());
    }

    private int stoneCount() {
        int count = 0;
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                if (!board.isEmpty(r, c)) {
                    count++;
                }
            }
        }
        return count;
    }

    // ------------------------------------------------------------ 模式与常量

    @Test
    public void 模式标签与引擎规则码() {
        assertEquals("无禁手", OpeningMode.FREESTYLE.label());
        assertEquals(0, OpeningMode.FREESTYLE.rapfiRuleCode());
        assertEquals(4, OpeningMode.RENJU.rapfiRuleCode());
        assertEquals(0, OpeningMode.SWAP2.rapfiRuleCode());
        assertFalse("Swap2 正式对局按无禁手", OpeningMode.SWAP2.isRenju());
        assertEquals(4, OpeningMode.RIF_THREE_SWAP_FIVE_TWO.rapfiRuleCode());
        assertFalse(OpeningMode.FREESTYLE.isRenju());
        assertTrue(OpeningMode.RENJU.isRenju());
        assertTrue(OpeningMode.RIF_THREE_SWAP_FIVE_TWO.isRenju());
        assertFalse(OpeningMode.FREESTYLE.hasOpening());
        assertFalse(OpeningMode.RENJU.hasOpening());
        assertTrue(OpeningMode.SWAP2.hasOpening());
        assertTrue(OpeningMode.RIF_THREE_SWAP_FIVE_TWO.hasOpening());
    }

    @Test
    public void 自由开局直接进入正式阶段() {
        OpeningFlow f = flow(OpeningMode.FREESTYLE);

        assertFalse(f.isOpening());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertFalse(f.canStartOpening());
        OpeningFlow.Result r = f.tap(3, 3);
        assertFalse("正式阶段应交回 GomokuPlacement", r.handled());
        assertTrue(board.isEmpty(3, 3));
        assertTrue(board.canUndo() == false);
        assertTrue(f.statusText().contains("轮到"));
    }

    @Test
    public void 连珠开局同样直接进入正式阶段() {
        OpeningFlow f = flow(OpeningMode.RENJU);

        assertFalse(f.isOpening());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertFalse(f.canStartOpening());
        assertFalse(f.tap(3, 3).handled());
        assertTrue(f.statusText().contains("轮到"));
    }

    @Test
    public void 载入已有盘面时跳过开局() {
        GomokuBoard loaded = new GomokuBoard();
        loaded.reset();
        loaded.set(3, 3, black);
        loaded.clearHistory();

        OpeningFlow f = new OpeningFlow(loaded, OpeningMode.RIF_THREE_SWAP_FIVE_TWO);

        assertFalse(f.isOpening());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue("设置里仍可重新开局", f.canStartOpening());
        assertEquals("载入的局面不能被清掉", black, loaded.get(3, 3));
        assertFalse(f.tap(4, 4).handled());
    }

    @Test
    public void restartOpening清盘并回到开局初始状态() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        assertTrue(f.tap(0, 0).ok());
        assertTrue(board.canUndo());

        f.restartOpening();

        assertEquals(OpeningFlow.Phase.PLACE_THREE, f.phase());
        assertEquals(0, stoneCount());
        assertFalse("清盘后撤销栈应为空", board.canUndo());
        assertTrue(f.isOpening());
        assertTrue(f.statusText().contains("摆第"));
    }

    @Test
    public void resumeAsNormal强制进入正式阶段且保留盘面() {
        OpeningFlow f = flow(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        assertTrue(f.tap(7, 7).ok());

        f.resumeAsNormal();

        assertFalse(f.isOpening());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertEquals(black, board.get(7, 7));
        assertFalse(f.tap(5, 5).handled());
    }

    @Test
    public void 受限开局的平衡搜索只屏蔽范围之外的空点() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);
        BitSet expected = new BitSet(225);
        expected.set(0, 225);
        expected.clear(7 * 15 + 7);
        assertEquals(expected, f.blockedAnalysisPoints());
        assertTrue(f.tap(7, 7).ok());
        assertTrue("交换决策不屏蔽任何落点", f.blockedAnalysisPoints().isEmpty());
        assertTrue(f.declineSwap().ok());
        for (int row = 6; row <= 8; row++) {
            expected.clear(row * 15 + 6, row * 15 + 9);
        }
        assertEquals(expected, f.blockedAnalysisPoints());
        assertTrue(f.tap(6, 6).ok());
        assertTrue(f.declineSwap().ok());
        for (int row = 5; row <= 9; row++) {
            expected.clear(row * 15 + 5, row * 15 + 10);
        }
        assertEquals(expected, f.blockedAnalysisPoints());
        assertTrue(f.tap(5, 5).ok());
        assertTrue(f.declineSwap().ok());
        for (int row = 4; row <= 10; row++) {
            expected.clear(row * 15 + 4, row * 15 + 11);
        }
        assertEquals(expected, f.blockedAnalysisPoints());
        assertTrue(f.tap(4, 4).ok());
        assertTrue(f.chooseSingleFifth().ok());
        assertTrue(f.declineSwap().ok());
        for (int row = 3; row <= 11; row++) {
            expected.clear(row * 15 + 3, row * 15 + 12);
        }
        assertEquals(expected, f.blockedAnalysisPoints());
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.blockedAnalysisPoints().isEmpty());
    }

    @Test
    public void Swap2摆子和选色都不限制空点范围() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        assertTrue(f.blockedAnalysisPoints().isEmpty());
        swap2PlaceThree(f);
        assertTrue(f.blockedAnalysisPoints().isEmpty());
        assertTrue(f.chooseAddTwo().ok());
        assertTrue(f.blockedAnalysisPoints().isEmpty());
    }

    // ------------------------------------------------------------ Swap2

    @Test
    public void Swap2三子依次黑白黑并进入后手选色() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        assertEquals(OpeningFlow.Phase.PLACE_THREE, f.phase());
        assertTrue(f.isOpening());

        OpeningFlow.Result first = f.tap(0, 0);
        assertTrue(first.handled());
        assertTrue(first.ok());
        assertTrue(first.boardChanged());
        assertEquals(black, board.get(0, 0));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertTrue(f.statusText().contains("2/3"));

        assertTrue(f.tap(14, 14).ok());
        assertEquals(white, board.get(14, 14));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());

        assertTrue(f.tap(0, 14).ok());
        assertEquals(black, board.get(0, 14));
        assertEquals("摆完三子后轮到白方选择", Piece.Kind.WHITE, board.sideToMove());
        assertEquals(OpeningFlow.Phase.CHOOSE, f.phase());
        assertEquals(3, stoneCount());
        assertTrue(f.statusText().contains("执黑"));
    }

    @Test
    public void Swap2三子选色前后同盘同轮且都不走平衡搜索() {
        for (boolean chooseBlack : new boolean[]{true, false}) {
            OpeningFlow f = flow(OpeningMode.SWAP2);
            swap2PlaceThree(f);
            assertFalse("后手在选色，不是在建议落子", f.opponentMaySwap());
            assertEquals(Piece.Kind.WHITE, board.sideToMove());
            assertTrue("棋盘点击不能代替选色", f.tap(3, 3).handled());
            assertTrue(board.isEmpty(3, 3));

            OpeningFlow.Result choice = chooseBlack ? f.chooseBlack() : f.chooseWhite();
            assertTrue(choice.ok());
            assertFalse(choice.boardChanged());
            assertFalse("选完后仍是普通搜索", f.opponentMaySwap());
            assertEquals(Piece.Kind.WHITE, board.sideToMove());
            assertEquals(3, stoneCount());
            assertEquals(black, board.get(0, 0));
            assertEquals(white, board.get(14, 14));
            assertEquals(black, board.get(0, 14));
        }
    }

    @Test
    public void Swap2只有摆子阶段走平衡搜索() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        assertTrue(f.opponentMaySwap());
        assertTrue(f.tap(0, 0).ok());
        assertTrue(f.opponentMaySwap());
        assertTrue(f.tap(14, 14).ok());
        assertTrue(f.opponentMaySwap());
        assertTrue(f.tap(0, 14).ok());
        assertTrue(f.chooseAddTwo().ok());
        assertTrue(f.opponentMaySwap());
        assertTrue(f.tap(1, 1).ok());
        assertTrue(f.opponentMaySwap());
        assertTrue(f.tap(1, 2).ok());
        assertFalse("追加两子后，先手只选色", f.opponentMaySwap());
        assertTrue(f.chooseFirstBlack().ok());
        assertFalse(f.opponentMaySwap());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(5, stoneCount());
    }

    @Test
    public void 交换与声明阶段不是平衡摆子() {
        OpeningFlow f = rifAtSwap3();
        assertFalse(f.opponentMaySwap());
        assertTrue(f.swap().ok());
        assertFalse("RIF 白 4 落下后不再交换", f.opponentMaySwap());

        f = flow(OpeningMode.TARAGUCHI_10);
        assertTrue(f.opponentMaySwap());
        assertTrue(f.tap(7, 7).ok());
        assertFalse(f.opponentMaySwap());
        assertTrue(f.swap().ok());
        assertTrue(f.opponentMaySwap());

        f = soosorvAtDeclare();
        assertFalse(f.opponentMaySwap());
        assertTrue(f.declareFifthCount(1).ok());
        assertFalse(f.opponentMaySwap());
        assertTrue(f.declineSwap().ok());
        assertFalse(f.opponentMaySwap());
    }

    @Test
    public void Swap2三子位置不限() {
        OpeningFlow f = flow(OpeningMode.SWAP2);

        assertTrue(f.tap(7, 0).ok());
        assertTrue(f.tap(7, 14).ok());
        assertTrue(f.tap(0, 7).ok());

        assertEquals(OpeningFlow.Phase.CHOOSE, f.phase());
        assertEquals(black, board.get(7, 0));
        assertEquals(white, board.get(7, 14));
        assertEquals(black, board.get(0, 7));
    }

    @Test
    public void Swap2每手落子各是一次撤销() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        swap2PlaceThree(f);

        board.undo();
        assertTrue("撤销一次撤掉第三子", board.isEmpty(0, 14));
        assertEquals("撤销一次还原行棋方", Piece.Kind.BLACK, board.sideToMove());
        board.undo();
        assertTrue(board.isEmpty(14, 14));
        board.undo();
        assertTrue(board.isEmpty(0, 0));
        assertFalse(board.canUndo());
    }

    @Test
    public void Swap2后手选黑只记录不改盘面() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        swap2PlaceThree(f);

        OpeningFlow.Result r = f.chooseBlack();

        assertTrue(r.handled());
        assertTrue(r.ok());
        assertFalse("选色不改盘面", r.boardChanged());
        assertEquals(Piece.Kind.BLACK, f.secondChoiceColor());
        assertEquals("开局结束轮到白方第 4 手", Piece.Kind.WHITE, board.sideToMove());
        assertEquals(3, stoneCount());
        assertNull(board.get(3, 3));
        assertFalse(f.isOpening());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue(f.statusText().contains("轮到"));
    }

    @Test
    public void Swap2后手选白只记录不改盘面() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        swap2PlaceThree(f);

        OpeningFlow.Result r = f.chooseWhite();

        assertTrue(r.ok());
        assertFalse(r.boardChanged());
        assertEquals(Piece.Kind.WHITE, f.secondChoiceColor());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(3, stoneCount());
        assertNull(f.firstChoiceColor());
        assertFalse(f.isOpening());
    }

    @Test
    public void Swap2追加两子后由先手选色() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        swap2PlaceThree(f);

        OpeningFlow.Result add = f.chooseAddTwo();
        assertTrue(add.ok());
        assertFalse(add.boardChanged());
        assertEquals(OpeningFlow.Phase.ADD_TWO, f.phase());
        assertTrue(f.statusText().contains("再摆"));

        assertTrue(f.tap(1, 1).ok());
        assertEquals("追加的第一子是白子", white, board.get(1, 1));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertTrue(f.statusText().contains("再摆"));

        assertTrue(f.tap(1, 2).ok());
        assertEquals(black, board.get(1, 2));
        assertEquals(OpeningFlow.Phase.FIRST_CHOOSE, f.phase());
        assertEquals(5, stoneCount());
        assertEquals("五子之后轮到白方第 6 手", Piece.Kind.WHITE, board.sideToMove());
        assertTrue(f.statusText().contains("执黑或执白"));

        OpeningFlow.Result choose = f.chooseFirstWhite();
        assertTrue(choose.ok());
        assertFalse(choose.boardChanged());
        assertEquals(Piece.Kind.WHITE, f.firstChoiceColor());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertFalse(f.isOpening());
        assertEquals(5, stoneCount());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
    }

    @Test
    public void Swap2最终轮到白方下第六手() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        swap2PlaceThree(f);
        assertTrue(f.chooseAddTwo().ok());
        assertTrue(f.tap(1, 1).ok());
        assertTrue(f.tap(1, 2).ok());
        assertTrue(f.chooseFirstBlack().ok());
        assertFalse(f.isOpening());

        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(5, 5, null);
        placement.tap(5, 5, null);

        assertEquals(white, board.get(5, 5));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(6, stoneCount());
    }

    @Test
    public void Swap2选色阶段点击被拒绝() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        swap2PlaceThree(f);

        OpeningFlow.Result r = f.tap(3, 3);

        assertTrue("开局阶段由本类接管", r.handled());
        assertFalse(r.ok());
        assertNotNull(r.reason());
        assertTrue(board.isEmpty(3, 3));
        assertEquals(OpeningFlow.Phase.CHOOSE, f.phase());
    }

    @Test
    public void Swap2阶段外调用选色被拒绝() {
        OpeningFlow f = flow(OpeningMode.SWAP2);

        assertFalse(f.chooseBlack().ok());
        assertFalse(f.chooseFirstWhite().ok());
        assertEquals(OpeningFlow.Phase.PLACE_THREE, f.phase());
        assertNull(f.secondChoiceColor());
    }

    @Test
    public void Swap2不能落在已占点() {
        OpeningFlow f = flow(OpeningMode.SWAP2);
        assertTrue(f.tap(2, 2).ok());

        OpeningFlow.Result r = f.tap(2, 2);

        assertTrue(r.handled());
        assertFalse(r.ok());
        assertEquals(black, board.get(2, 2));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(1, stoneCount());
    }

    // ------------------------------------------------------------ RIF 三手

    @Test
    public void RIF黑1必须天元() {
        OpeningFlow f = flow(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        assertEquals(OpeningFlow.Phase.OPENING, f.phase());
        assertTrue(f.statusText().contains("请点天元"));

        OpeningFlow.Result bad = f.tap(6, 6);
        assertTrue(bad.handled());
        assertFalse(bad.ok());
        assertNotNull(bad.reason());
        assertTrue(board.isEmpty(6, 6));
        assertEquals(OpeningFlow.Phase.OPENING, f.phase());
        assertEquals(0, stoneCount());

        assertTrue(f.tap(7, 7).ok());
        assertEquals(black, board.get(7, 7));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertTrue(f.statusText().contains("3×3"));
    }

    @Test
    public void RIF白2限制在三乘三内() {
        OpeningFlow f = flow(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        assertTrue(f.tap(7, 7).ok());

        assertFalse("3×3 之外拒绝", f.tap(9, 9).ok());
        assertTrue(board.isEmpty(9, 9));
        assertFalse("边缘外也拒绝", f.tap(7, 9).ok());
        assertTrue(f.tap(8, 8).ok());

        assertEquals(white, board.get(8, 8));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(2, stoneCount());
        assertTrue(f.statusText().contains("5×5"));
    }

    @Test
    public void RIF黑3限制在五乘五内() {
        OpeningFlow f = flow(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        assertTrue(f.tap(7, 7).ok());
        assertTrue(f.tap(6, 6).ok());

        assertFalse("5×5 之外拒绝", f.tap(10, 10).ok());
        assertTrue(board.isEmpty(10, 10));
        assertTrue(f.tap(5, 5).ok());

        assertEquals(black, board.get(5, 5));
        assertEquals("三子摆完轮到白方", Piece.Kind.WHITE, board.sideToMove());
        assertEquals(3, stoneCount());
        assertEquals(OpeningFlow.Phase.SWAP3, f.phase());
    }

    @Test
    public void RIF三子各是一次撤销() {
        OpeningFlow f = rifAtSwap3();

        board.undo();
        assertTrue(board.isEmpty(5, 5));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        board.undo();
        assertTrue(board.isEmpty(6, 6));
        board.undo();
        assertTrue(board.isEmpty(7, 7));
        assertFalse(board.canUndo());
    }

    @Test
    public void RIF三手交换记录但不改盘面() {
        OpeningFlow f = rifAtSwap3();
        assertTrue(f.statusText().contains("请选择交换或继续"));

        OpeningFlow.Result r = f.swap();

        assertTrue(r.handled());
        assertTrue(r.ok());
        assertFalse("交换只记录", r.boardChanged());
        assertTrue(f.swapDecided());
        assertTrue(f.swapAccepted());
        assertEquals(3, stoneCount());
        assertEquals(black, board.get(7, 7));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertFalse(f.isOpening());
        assertTrue(f.statusText().contains("第 4 手") || f.statusText().contains("任意"));
    }

    @Test
    public void RIF不交换记录但不改盘面() {
        OpeningFlow f = rifAtSwap3();

        OpeningFlow.Result r = f.declineSwap();

        assertTrue(r.ok());
        assertFalse(r.boardChanged());
        assertTrue(f.swapDecided());
        assertFalse(f.swapAccepted());
        assertEquals(3, stoneCount());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
    }

    @Test
    public void RIF交换阶段点击被拒绝() {
        OpeningFlow f = rifAtSwap3();

        OpeningFlow.Result r = f.tap(3, 3);

        assertTrue(r.handled());
        assertFalse(r.ok());
        assertTrue(board.isEmpty(3, 3));
        assertEquals(OpeningFlow.Phase.SWAP3, f.phase());
        assertFalse(f.swapDecided());
    }

    // ------------------------------------------------------------ RIF 五手两打

    @Test
    public void RIF第五手连放两点不换手然后删一子() {
        OpeningFlow f = rifAtFifthPlace();
        assertEquals(0, f.pendingFifthCount());
        assertTrue(f.statusText().contains("第 1 个打点"));

        OpeningFlow.Result first = f.tap(3, 3);
        assertTrue(first.ok());
        assertFalse("候选点先不落子", first.boardChanged());
        assertEquals(1, f.pendingFifthCount());
        assertTrue("候选点还不是正式棋子", board.isEmpty(3, 3));
        assertEquals("第五手不换手，仍轮到黑方", Piece.Kind.BLACK, board.sideToMove());
        assertTrue(f.statusText().contains("第 2 个打点"));

        OpeningFlow.Result same = f.tap(3, 3);
        assertFalse("两个打点不能同点", same.ok());
        assertEquals(1, f.pendingFifthCount());
        assertEquals("三手 + 白 4，候选还不占正式棋子", 4, stoneCount());

        OpeningFlow.Result second = f.tap(4, 4);
        assertTrue(second.ok());
        assertEquals(2, f.pendingFifthCount());
        assertTrue("候选点选定前不在正式盘面", board.isEmpty(4, 4));
        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
        assertTrue(f.statusText().contains("请点选要删去的打点"));

        OpeningFlow.Result removed = f.removeFifth(3, 3);
        assertTrue(removed.handled());
        assertTrue(removed.ok());
        assertTrue(removed.boardChanged());
        assertTrue("被删的候选点清空", board.isEmpty(3, 3));
        assertEquals("留下的黑子保留", black, board.get(4, 4));
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertEquals("随后轮到白方第 6 手", Piece.Kind.WHITE, board.sideToMove());
        assertFalse(f.isOpening());
        assertEquals(0, f.pendingFifthCount());
    }

    @Test
    public void RIF删子阶段点击等同删子() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.tap(4, 4).ok());

        OpeningFlow.Result r = f.tap(4, 4);

        assertTrue(r.handled());
        assertTrue(r.ok());
        assertTrue(board.isEmpty(4, 4));
        assertEquals(black, board.get(3, 3));
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
    }

    @Test
    public void RIF删子只能选两个候选点之一() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.tap(4, 4).ok());

        OpeningFlow.Result r = f.removeFifth(0, 0);

        assertFalse("白 4 不是候选点，不能删", r.ok());
        assertEquals(white, board.get(0, 0));
        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
        assertEquals(2, f.pendingFifthCount());
    }

    @Test
    public void RIF第五手两个打点合并为一次撤销() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.tap(4, 4).ok());

        assertTrue(f.undo());
        assertEquals(1, f.pendingFifthCount());
        assertTrue(f.undo());

        assertEquals(OpeningFlow.Phase.FIFTH_PLACE, f.phase());
        assertEquals(0, f.pendingFifthCount());
        assertEquals(4, stoneCount());
        assertEquals(white, board.get(0, 0));
    }

    @Test
    public void RIF禁手点不能作为第五手打点() {
        OpeningFlow f = rifAtFifthPlace();
        // (7,7) 是黑 1；再补两颗黑子，(7,9) 就成双三禁手点
        board.set(7, 8, black);
        board.set(5, 9, black);
        board.set(6, 9, black);

        OpeningFlow.Result r = f.tap(7, 9);

        assertTrue(r.handled());
        assertFalse("禁手点必须拒绝", r.ok());
        assertNotNull(r.reason());
        assertTrue(r.reason().contains("禁手"));
        assertTrue(board.isEmpty(7, 9));
        assertEquals(0, f.pendingFifthCount());
        assertEquals(OpeningFlow.Phase.FIFTH_PLACE, f.phase());

        assertTrue("非禁手点照常接受", f.tap(4, 4).ok());
        assertEquals(1, f.pendingFifthCount());
    }

    @Test
    public void RIF开局结束白方下第六手() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.tap(4, 4).ok());
        assertTrue(f.removeFifth(3, 3).ok());
        assertFalse(f.isOpening());

        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(10, 10, null);
        placement.tap(10, 10, null);

        assertEquals("第 6 手是白子", white, board.get(10, 10));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(6, stoneCount());
    }

    @Test
    public void RIF删子与换手合并为一次撤销() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.tap(4, 4).ok());
        assertTrue(f.removeFifth(4, 4).ok());

        assertTrue("开局撤销把选定结果退回待选", f.undo());

        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
        assertTrue(board.isEmpty(3, 3));
        assertEquals("行棋方也一并还原", Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void RIF第五手阶段外删子被拒绝() {
        OpeningFlow f = rifAtSwap3();

        OpeningFlow.Result r = f.removeFifth(7, 7);

        assertFalse(r.ok());
        assertEquals(black, board.get(7, 7));
        assertEquals(OpeningFlow.Phase.SWAP3, f.phase());
    }

// ------------------------------------------------------------ 塔拉山口-10

    /**
     * 十打用的十个空点：彼此至少相隔一行一列，且互不为棋盘对称，避免触发禁手或对称判重。
     */
    private static final int[][] TEN_CELLS = {
        {0, 0}, {0, 2}, {0, 4}, {0, 6}, {0, 9}, {0, 11}, {0, 13}, {2, 1}, {2, 3}, {2, 5}
    };

    /** 索索夫八打用的八个空点，同样互不对称、互不相邻，并避开白 4 所在的 (0,0)。 */
    private static final int[][] EIGHT_CELLS = {
        {0, 1}, {0, 3}, {0, 5}, {0, 7}, {0, 10}, {0, 12}, {0, 14}, {2, 1}
    };

    /** 塔拉山口：黑 1 手动落天元 + 前四手都不交换，停在黑方的单打/十打选择。 */
    private OpeningFlow taraguchiAtChooseFifth() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);
        assertTrue(f.tap(7, 7).ok());
        assertEquals(OpeningFlow.Phase.T_SWAP1, f.phase());
        assertTrue(f.declineSwap().ok());
        assertTrue(f.tap(6, 6).ok());
        assertTrue(f.declineSwap().ok());
        assertTrue(f.tap(5, 5).ok());
        assertTrue(f.declineSwap().ok());
        assertTrue(f.tap(4, 4).ok());
        assertEquals(OpeningFlow.Phase.T_CHOOSE_FIFTH, f.phase());
        return f;
    }

    private OpeningFlow taraguchiAtTenPlace() {
        OpeningFlow f = taraguchiAtChooseFifth();
        assertTrue(f.chooseTenFifth().ok());
        assertEquals(OpeningFlow.Phase.T_TEN_PLACE, f.phase());
        return f;
    }

    /** 索索夫：26 开局不交换 + 白 4 任意，停在声明打点数。 */
    private OpeningFlow soosorvAtDeclare() {
        OpeningFlow f = flow(OpeningMode.SOOSORV_8);
        assertTrue(f.tap(7, 7).ok());
        assertTrue(f.tap(6, 6).ok());
        assertTrue(f.tap(5, 5).ok());
        assertTrue(f.declineSwap().ok());
        assertTrue(f.tap(0, 0).ok());
        assertEquals(OpeningFlow.Phase.SO_DECLARE, f.phase());
        return f;
    }

    @Test
    public void 新阶段名与模式常量保持稳定() {
        String[] names = {
            "T_OPEN1", "T_SWAP1", "T_OPEN2", "T_SWAP2", "T_OPEN3", "T_SWAP3", "T_OPEN4",
            "T_CHOOSE_FIFTH", "T_SWAP4", "T_FIFTH_ONE", "T_SWAP5", "T_TEN_PLACE", "T_TEN_CHOOSE",
            "SO_OPEN", "SO_SWAP1", "SO_FOURTH", "SO_DECLARE", "SO_SWAP2", "SO_OFFERS", "SO_CHOOSE"
        };
        for (String name : names) {
            assertEquals(name, OpeningFlow.Phase.valueOf(name).name());
        }
        assertEquals("塔拉山口-10", OpeningMode.TARAGUCHI_10.label());
        assertEquals("索索夫-8", OpeningMode.SOOSORV_8.label());
        assertEquals(4, OpeningMode.TARAGUCHI_10.rapfiRuleCode());
        assertEquals(4, OpeningMode.SOOSORV_8.rapfiRuleCode());
        assertTrue(OpeningMode.TARAGUCHI_10.hasOpening());
        assertTrue(OpeningMode.SOOSORV_8.hasOpening());
        assertTrue(OpeningMode.TARAGUCHI_10.isRenju());
        assertTrue(OpeningMode.SOOSORV_8.isRenju());
    }

    @Test
    public void 塔拉山口黑1必须手动落在天元() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);

        assertEquals("构造后盘面应该是空的", 0, stoneCount());
        assertEquals(OpeningFlow.Phase.T_OPEN1, f.phase());
        assertTrue(f.isOpening());
        assertTrue(f.statusText().contains("请点天元落黑1"));

        OpeningFlow.Result bad = f.tap(6, 6);
        assertTrue(bad.handled());
        assertFalse("天元之外拒绝", bad.ok());
        assertNotNull(bad.reason());
        assertTrue(board.isEmpty(6, 6));
        assertEquals(OpeningFlow.Phase.T_OPEN1, f.phase());

        assertTrue(f.tap(7, 7).ok());
        assertEquals(black, board.get(7, 7));
        assertEquals("黑 1 落定后轮到白方决定交换", Piece.Kind.WHITE, board.sideToMove());
        assertEquals(OpeningFlow.Phase.T_SWAP1, f.phase());
        assertEquals(1, stoneCount());
        assertTrue(f.statusText().contains("黑 1 已落") || f.statusText().contains("交换或继续"));
    }

    @Test
    public void 塔拉山口交换只推进一次() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);
        assertTrue(f.tap(7, 7).ok());

        assertFalse("交换阶段不能落子", f.tap(6, 6).ok());
        assertTrue(f.statusText().contains("交换或继续"));

        assertTrue(f.swap().ok());
        assertEquals(OpeningFlow.Phase.T_OPEN2, f.phase());
        assertTrue(f.swapDecided());
        assertTrue(f.swapAccepted());
        assertEquals("交换不改盘面", 1, stoneCount());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());

        assertFalse("同一阶段不能重复推进", f.swap().ok());
        assertEquals(OpeningFlow.Phase.T_OPEN2, f.phase());
    }

    @Test
    public void 塔拉山口单打开局完整流程() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);
        assertTrue(f.tap(7, 7).ok());
        assertTrue(f.swap().ok());

        assertFalse("3×3 之外拒绝", f.tap(9, 9).ok());
        assertTrue(f.tap(6, 6).ok());
        assertEquals(white, board.get(6, 6));
        assertEquals(OpeningFlow.Phase.T_SWAP2, f.phase());
        assertFalse("进入新交换阶段要清空上一个记录", f.swapDecided());

        assertTrue(f.declineSwap().ok());
        assertTrue(f.swapDecided());
        assertFalse(f.swapAccepted());
        assertEquals(OpeningFlow.Phase.T_OPEN3, f.phase());
        assertFalse("5×5 之外拒绝", f.tap(10, 10).ok());
        assertTrue(f.tap(5, 5).ok());
        assertEquals(black, board.get(5, 5));

        assertEquals(OpeningFlow.Phase.T_SWAP3, f.phase());
        assertTrue(f.swap().ok());
        assertEquals(OpeningFlow.Phase.T_OPEN4, f.phase());
        assertFalse("7×7 之外拒绝", f.tap(11, 11).ok());
        assertTrue(f.tap(4, 4).ok());
        assertEquals(white, board.get(4, 4));

        assertEquals(OpeningFlow.Phase.T_CHOOSE_FIFTH, f.phase());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(0, f.offerTarget());
        assertTrue(f.statusText().contains("请选择单打/十打"));

        assertTrue(f.chooseSingleFifth().ok());
        assertEquals(OpeningFlow.Phase.T_SWAP4, f.phase());
        assertTrue(f.declineSwap().ok());
        assertEquals(OpeningFlow.Phase.T_FIFTH_ONE, f.phase());
        assertFalse("9×9 之外拒绝", f.tap(12, 12).ok());
        assertTrue(f.tap(3, 3).ok());
        assertEquals(black, board.get(3, 3));

        assertEquals(OpeningFlow.Phase.T_SWAP5, f.phase());
        assertEquals("第 5 手落定后轮到白方", Piece.Kind.WHITE, board.sideToMove());
        assertTrue(f.declineSwap().ok());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertFalse(f.isOpening());
        assertEquals(5, stoneCount());
        assertTrue(f.statusText().contains("轮到"));

        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(10, 10, null);
        placement.tap(10, 10, null);
        assertEquals("第 6 手是白子", white, board.get(10, 10));
        assertEquals(6, stoneCount());
    }

    @Test
    public void 塔拉山口十打开局完整流程() {
        OpeningFlow f = taraguchiAtTenPlace();
        assertEquals(10, f.offerTarget());
        assertEquals(0, f.offersPlaced());
        assertTrue(f.statusText().contains("第 1/10 个打点"));

        for (int[] cell : TEN_CELLS) {
            assertTrue("打点 (" + cell[0] + "," + cell[1] + ") 应被接受",
                    f.tap(cell[0], cell[1]).ok());
            assertTrue("候选点选定前不落子", board.isEmpty(cell[0], cell[1]));
            assertEquals("放打点期间不换手", Piece.Kind.BLACK, board.sideToMove());
        }

        assertEquals(OpeningFlow.Phase.T_TEN_CHOOSE, f.phase());
        assertEquals(10, f.offersPlaced());
        assertEquals(10, f.offerTarget());
        assertTrue(f.statusText().contains("请点选要保留的打点"));

        OpeningFlow.Result keep = f.tap(0, 4);
        assertTrue(keep.handled());
        assertTrue(keep.ok());
        assertTrue(keep.boardChanged());
        assertEquals("保留的打点仍是黑子", black, board.get(0, 4));
        for (int[] cell : TEN_CELLS) {
            if (cell[0] == 0 && cell[1] == 4) {
                continue;
            }
            assertTrue("其余 9 个打点移除", board.isEmpty(cell[0], cell[1]));
        }
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertEquals("最后轮到白方第 6 手", Piece.Kind.WHITE, board.sideToMove());
        assertEquals(5, stoneCount());
        assertFalse(f.isOpening());
        assertEquals(0, f.offersPlaced());
    }

    @Test
    public void 塔拉山口十打重复点与满额拒绝() {
        OpeningFlow f = taraguchiAtTenPlace();
        assertTrue(f.tap(0, 0).ok());

        OpeningFlow.Result dup = f.tap(0, 0);
        assertFalse("不能重复同一点", dup.ok());
        assertEquals(1, f.offersPlaced());
        assertTrue("候选点还不是正式棋子", board.isEmpty(0, 0));

        for (int i = 1; i < TEN_CELLS.length; i++) {
            assertTrue(f.tap(TEN_CELLS[i][0], TEN_CELLS[i][1]).ok());
        }
        assertEquals(OpeningFlow.Phase.T_TEN_CHOOSE, f.phase());
        assertEquals(10, f.offersPlaced());
        assertFalse("十个打点放满后不再接受落子", f.tap(3, 3).ok());
    }

    @Test
    public void 塔拉山口十打对称打点被拒绝() {
        OpeningFlow f = taraguchiAtTenPlace();
        assertTrue(f.tap(2, 3).ok());

        OpeningFlow.Result rotated = f.tap(12, 11); // 旋转 180°
        assertTrue(rotated.handled());
        assertFalse(rotated.ok());
        assertEquals("两个打点不能对称（旋转或镜像后重合）", rotated.reason());
        assertTrue(board.isEmpty(12, 11));

        OpeningFlow.Result mirrored = f.tap(2, 11); // 垂直镜像
        assertFalse(mirrored.ok());
        assertEquals("两个打点不能对称（旋转或镜像后重合）", mirrored.reason());

        assertEquals("被拒的对称点不占打点名额", 1, f.offersPlaced());
        assertTrue("非对称点照常接受", f.tap(5, 1).ok());
        assertEquals(2, f.offersPlaced());
    }

    @Test
    public void 塔拉山口十打死禁手点被拒绝() {
        OpeningFlow f = taraguchiAtTenPlace();
        // (7,7) 是黑 1；再补两颗黑子，(7,9) 就成双三禁手点
        board.set(7, 8, black);
        board.set(5, 9, black);
        board.set(6, 9, black);

        OpeningFlow.Result r = f.tap(7, 9);

        assertTrue(r.handled());
        assertFalse("禁手点必须拒绝", r.ok());
        assertNotNull(r.reason());
        assertTrue(r.reason().contains("禁手"));
        assertTrue(board.isEmpty(7, 9));
        assertEquals(0, f.offersPlaced());
        assertEquals(OpeningFlow.Phase.T_TEN_PLACE, f.phase());

        assertTrue("非禁手点照常接受", f.tap(1, 1).ok());
        assertEquals(1, f.offersPlaced());
    }

    @Test
    public void 塔拉山口十打保留后棋盘撤销恢复全部打点() {
        OpeningFlow f = taraguchiAtTenPlace();
        for (int[] cell : TEN_CELLS) {
            assertTrue(f.tap(cell[0], cell[1]).ok());
        }
        assertTrue(f.tap(0, 4).ok());

        assertTrue("开局撤销把保留结果退回待选", f.undo());

        assertEquals(OpeningFlow.Phase.T_TEN_CHOOSE, f.phase());
        assertTrue("保留点回到候选，不留在正式盘面", board.isEmpty(0, 4));
        assertEquals("行棋方也一并还原", Piece.Kind.BLACK, board.sideToMove());
    }

    // ------------------------------------------------------------ 索索夫-8

    @Test
    public void 索索夫八打开局完整流程() {
        OpeningFlow f = flow(OpeningMode.SOOSORV_8);
        assertEquals(OpeningFlow.Phase.SO_OPEN, f.phase());
        assertTrue(f.statusText().contains("请点天元"));
        assertFalse("天元之外拒绝", f.tap(6, 6).ok());
        assertTrue(f.tap(7, 7).ok());
        assertFalse("3×3 之外拒绝", f.tap(9, 9).ok());
        assertTrue(f.tap(6, 6).ok());
        assertFalse("5×5 之外拒绝", f.tap(10, 10).ok());
        assertTrue(f.tap(5, 5).ok());

        assertEquals(OpeningFlow.Phase.SO_SWAP1, f.phase());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertTrue(f.statusText().contains("交换或继续"));

        assertTrue(f.swap().ok());
        assertEquals(OpeningFlow.Phase.SO_FOURTH, f.phase());
        assertEquals("26 开局三子还在，交换不动盘面", 3, stoneCount());
        assertTrue(f.tap(0, 0).ok());
        assertEquals(white, board.get(0, 0));
        assertEquals(OpeningFlow.Phase.SO_DECLARE, f.phase());
        assertTrue(f.statusText().contains("请声明打点数（1..8）"));
        assertEquals(0, f.offerTarget());

        assertTrue(f.declareFifthCount(3).ok());
        assertEquals(3, f.declaredFifthCount());
        assertEquals(OpeningFlow.Phase.SO_SWAP2, f.phase());
        assertTrue(f.statusText().contains("已声明") || f.statusText().contains("交换或继续"));

        assertTrue(f.declineSwap().ok());
        assertEquals(OpeningFlow.Phase.SO_OFFERS, f.phase());
        assertEquals(3, f.offerTarget());
        assertTrue(f.statusText().contains("第 1/3 个打点"));

        assertTrue(f.tap(1, 1).ok());
        assertTrue(f.tap(1, 2).ok());
        assertTrue(f.tap(1, 3).ok());
        assertEquals(OpeningFlow.Phase.SO_CHOOSE, f.phase());
        assertEquals(3, f.offersPlaced());
        assertEquals("放打点期间不换手", Piece.Kind.BLACK, board.sideToMove());

        assertFalse("不是候选点不能保留", f.tap(9, 9).ok());
        OpeningFlow.Result keep = f.tap(1, 2);
        assertTrue(keep.handled());
        assertTrue(keep.boardChanged());
        assertEquals(black, board.get(1, 2));
        assertTrue(board.isEmpty(1, 1));
        assertTrue(board.isEmpty(1, 3));
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(5, stoneCount());
        assertFalse(f.isOpening());
    }

    @Test
    public void 索索夫声明打点数边界() {
        OpeningFlow f = soosorvAtDeclare();

        assertFalse("0 超出范围", f.declareFifthCount(0).ok());
        assertFalse("9 超出范围", f.declareFifthCount(9).ok());
        assertFalse("-1 超出范围", f.declareFifthCount(-1).ok());
        assertEquals("非法声明不该改状态", 0, f.declaredFifthCount());
        assertEquals(OpeningFlow.Phase.SO_DECLARE, f.phase());

        assertTrue(f.declareFifthCount(8).ok());
        assertEquals(8, f.declaredFifthCount());
        assertEquals(OpeningFlow.Phase.SO_SWAP2, f.phase());
        assertFalse("声明只能做一次", f.declareFifthCount(2).ok());
    }

    @Test
    public void 索索夫打下限一个打点() {
        OpeningFlow f = soosorvAtDeclare();
        assertTrue(f.declareFifthCount(1).ok());
        assertTrue(f.declineSwap().ok());
        assertEquals(1, f.offerTarget());

        assertTrue(f.tap(1, 5).ok());
        assertEquals(OpeningFlow.Phase.SO_CHOOSE, f.phase());
        assertEquals(1, f.offersPlaced());

        OpeningFlow.Result keep = f.tap(1, 5);
        assertTrue(keep.ok());
        assertEquals("只有一个打点时无从删除", black, board.get(1, 5));
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(5, stoneCount());
    }

    @Test
    public void 索索夫八打选一个其余七个移除() {
        OpeningFlow f = soosorvAtDeclare();
        assertTrue(f.declareFifthCount(8).ok());
        assertTrue(f.declineSwap().ok());
        for (int[] cell : EIGHT_CELLS) {
            assertTrue(f.tap(cell[0], cell[1]).ok());
        }
        assertEquals(OpeningFlow.Phase.SO_CHOOSE, f.phase());
        assertEquals(8, f.offersPlaced());
        assertFalse("八打放满后不再接受落子", f.tap(12, 5).ok());

        assertTrue(f.tap(2, 1).ok());
        assertEquals(black, board.get(2, 1));
        for (int[] cell : EIGHT_CELLS) {
            if (cell[0] == 2 && cell[1] == 1) {
                continue;
            }
            assertTrue(board.isEmpty(cell[0], cell[1]));
        }
        assertEquals(5, stoneCount());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
    }

    @Test
    public void 索索夫八打对称打点被拒绝() {
        OpeningFlow f = soosorvAtDeclare();
        assertTrue(f.declareFifthCount(3).ok());
        assertTrue(f.declineSwap().ok());
        assertTrue(f.tap(1, 1).ok());

        OpeningFlow.Result rotated = f.tap(13, 13); // 旋转 180°
        assertFalse(rotated.ok());
        assertEquals("两个打点不能对称（旋转或镜像后重合）", rotated.reason());

        OpeningFlow.Result mirrored = f.tap(1, 13); // 垂直镜像
        assertFalse(mirrored.ok());
        assertEquals(1, f.offersPlaced());

        assertTrue("非对称点照常接受", f.tap(4, 9).ok());
        assertEquals(2, f.offersPlaced());
    }

    @Test
    public void 索索夫打点禁手点被拒绝() {
        OpeningFlow f = soosorvAtDeclare();
        assertTrue(f.declareFifthCount(4).ok());
        assertTrue(f.declineSwap().ok());
        board.set(7, 8, black);
        board.set(5, 9, black);
        board.set(6, 9, black);

        OpeningFlow.Result r = f.tap(7, 9);

        assertFalse(r.ok());
        assertTrue(r.reason().contains("禁手"));
        assertTrue(board.isEmpty(7, 9));
        assertEquals(0, f.offersPlaced());
        assertEquals(OpeningFlow.Phase.SO_OFFERS, f.phase());
    }

    @Test
    public void RIF第五手两个打点不能对称() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());

        OpeningFlow.Result rotated = f.tap(11, 11); // 旋转 180°
        assertFalse(rotated.ok());
        assertEquals("两个打点不能对称（旋转或镜像后重合）", rotated.reason());

        OpeningFlow.Result mirrored = f.tap(3, 11); // 垂直镜像
        assertFalse(mirrored.ok());

        assertEquals(1, f.pendingFifthCount());
        assertTrue("非对称点照常接受", f.tap(4, 4).ok());
        assertEquals(2, f.pendingFifthCount());
        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
    }

    // ------------------------------------------------------------ 开局撤销

    @Test
    public void 开局撤销回退落子与阶段() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);
        assertFalse("开局起点没有可撤销的操作", f.undo());

        assertTrue(f.tap(7, 7).ok());
        assertEquals(OpeningFlow.Phase.T_SWAP1, f.phase());

        assertTrue(f.undo());
        assertEquals(OpeningFlow.Phase.T_OPEN1, f.phase());
        assertEquals("黑 1 应被撤回", 0, stoneCount());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertFalse("快照恢复后棋盘没有逐点历史", board.canUndo());
        assertTrue(f.statusText().contains("请点天元落黑1"));
    }

    @Test
    public void 开局撤销回退交换记录() {
        OpeningFlow f = flow(OpeningMode.TARAGUCHI_10);
        assertTrue(f.tap(7, 7).ok());
        assertTrue(f.swap().ok());
        assertEquals(OpeningFlow.Phase.T_OPEN2, f.phase());
        assertTrue(f.swapAccepted());

        assertTrue(f.undo());

        assertEquals(OpeningFlow.Phase.T_SWAP1, f.phase());
        assertFalse("交换记录也应回退", f.swapDecided());
        assertFalse(f.swapAccepted());
        assertEquals(1, stoneCount());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
        assertTrue(f.statusText().contains("交换或继续"));
    }

    @Test
    public void 开局撤销逐点回退打点() {
        OpeningFlow f = taraguchiAtTenPlace();
        for (int i = 0; i < 5; i++) {
            assertTrue(f.tap(TEN_CELLS[i][0], TEN_CELLS[i][1]).ok());
        }
        assertEquals(5, f.offersPlaced());

        assertTrue(f.undo());
        assertEquals(4, f.offersPlaced());
        assertTrue(f.undo());
        assertTrue(f.undo());

        assertEquals("回退到第 2 个打点", 2, f.offersPlaced());
        assertEquals(2, f.pendingOffers().length / 2);
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(OpeningFlow.Phase.T_TEN_PLACE, f.phase());
        assertEquals(10, f.offerTarget());
        assertTrue(f.statusText().contains("第 3/10 个打点"));
    }

    @Test
    public void 开局撤销回退数量声明() {
        OpeningFlow f = soosorvAtDeclare();
        assertTrue(f.declareFifthCount(3).ok());
        assertEquals(OpeningFlow.Phase.SO_SWAP2, f.phase());
        assertEquals(3, f.declaredFifthCount());

        assertTrue(f.undo());

        assertEquals(OpeningFlow.Phase.SO_DECLARE, f.phase());
        assertEquals("声明数也要回退", 0, f.declaredFifthCount());
        assertEquals(0, f.offerTarget());
        assertEquals("盘面不变", 4, stoneCount());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertTrue("上一个交换阶段的记录仍在", f.swapDecided());
        assertFalse(f.swapAccepted());
        assertTrue(f.statusText().contains("请声明打点数（1..8）"));
    }

    @Test
    public void 开局撤销回退选保留点() {
        OpeningFlow f = taraguchiAtTenPlace();
        for (int[] cell : TEN_CELLS) {
            assertTrue(f.tap(cell[0], cell[1]).ok());
        }
        assertTrue(f.tap(0, 4).ok());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue("收尾动作也要留在开局撤销里", f.hasOpeningUndo());

        assertTrue("选保留点后仍可回退到选择前", f.undo());

        assertEquals(OpeningFlow.Phase.T_TEN_CHOOSE, f.phase());
        assertEquals(10, f.offersPlaced());
        assertEquals(10, f.offerTarget());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        for (int[] cell : TEN_CELLS) {
            assertTrue("撤销后候选回到待选，不留在正式盘面", board.isEmpty(cell[0], cell[1]));
        }
        assertEquals(10, f.pendingOffers().length / 2);
        assertTrue(f.statusText().contains("请点选要保留的打点"));
    }

    @Test
    public void 开局撤销回退RIF删子() {
        OpeningFlow f = rifAtFifthPlace();
        assertTrue(f.tap(3, 3).ok());
        assertTrue(f.tap(4, 4).ok());
        assertTrue(f.removeFifth(3, 3).ok());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue(board.isEmpty(3, 3));

        assertTrue(f.undo());

        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, f.phase());
        assertEquals(2, f.pendingFifthCount());
        assertTrue("撤销后候选回到待选", board.isEmpty(3, 3));
        assertTrue(board.isEmpty(4, 4));
        assertEquals("行棋方回到黑方", Piece.Kind.BLACK, board.sideToMove());
        assertTrue(f.statusText().contains("请点选要删去的打点"));
    }

    @Test
    public void 丢弃开局历史后撤销交给棋盘() {
        OpeningFlow f = taraguchiAtTenPlace();
        for (int[] cell : TEN_CELLS) {
            assertTrue(f.tap(cell[0], cell[1]).ok());
        }
        assertTrue(f.tap(0, 4).ok());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue(f.hasOpeningUndo());

        f.discardOpeningHistory();

        assertFalse(f.hasOpeningUndo());
        assertFalse("开局历史已丢弃，flow 不再回退", f.undo());
        assertEquals(OpeningFlow.Phase.NORMAL, f.phase());
        assertTrue("盘面仍由棋盘自己的撤销负责", board.canUndo());
    }

    @Test
    public void restartOpening重置新开局模式() {
        OpeningFlow t = flow(OpeningMode.TARAGUCHI_10);
        assertTrue(t.tap(7, 7).ok());
        assertTrue(t.swap().ok());
        assertTrue(t.tap(6, 6).ok());
        assertTrue(t.declineSwap().ok());
        assertTrue(t.tap(5, 5).ok());
        assertTrue(t.declineSwap().ok());
        assertTrue(t.tap(4, 4).ok());
        assertTrue(t.chooseTenFifth().ok());
        assertTrue(t.tap(1, 1).ok());

        t.restartOpening();

        assertEquals(OpeningFlow.Phase.T_OPEN1, t.phase());
        assertEquals("清盘后连天元也不预置", 0, stoneCount());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(0, t.offersPlaced());
        assertFalse(t.swapDecided());
        assertFalse("清盘后棋盘撤销栈应为空", board.canUndo());
        assertFalse("开局快照栈也要清空", t.undo());
        assertTrue(t.statusText().contains("请点天元落黑1"));

        OpeningFlow s = flow(OpeningMode.SOOSORV_8);
        assertTrue(s.tap(7, 7).ok());
        assertTrue(s.tap(6, 6).ok());
        assertTrue(s.tap(5, 5).ok());
        assertTrue(s.declineSwap().ok());
        assertTrue(s.tap(0, 0).ok());
        assertTrue(s.declareFifthCount(4).ok());

        s.restartOpening();

        assertEquals(OpeningFlow.Phase.SO_OPEN, s.phase());
        assertEquals(0, stoneCount());
        assertEquals(0, s.declaredFifthCount());
        assertEquals(0, s.offerTarget());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertTrue(s.statusText().contains("请点天元"));
    }
}
