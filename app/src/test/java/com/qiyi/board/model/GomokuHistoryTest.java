package com.qiyi.board.model;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

/** 从真实点击生成存档，按冷启动流程重放，核对棋盘、手顺、阶段和下一次撤销。 */
public class GomokuHistoryTest {
    private OpeningFlow game(OpeningMode mode) {
        GomokuBoard board = new GomokuBoard();
        board.setRule(mode.isRenju() ? GomokuRule.RENJU : GomokuRule.FREESTYLE);
        return new OpeningFlow(board, mode);
    }

    private void play(OpeningFlow flow, int... cells) {
        GomokuPlacement placement = new GomokuPlacement(flow.board());
        for (int cell : cells) {
            int row = cell / 15, col = cell % 15;
            if (flow.isOpening()) {
                assertTrue(flow.tap(row, col).ok());
            } else {
                placement.tap(row, col, null);
                assertTrue(placement.tap(row, col, null).boardChanged());
            }
        }
    }

    private OpeningFlow reload(OpeningFlow flow) {
        String cells = GomokuArchive.encode(flow.board()), stage = flow.exportState();
        String history = flow.exportHistory();
        OpeningFlow restored = GomokuArchive.replayHistory(history, flow.mode(), cells, stage);
        assertNotNull(history, restored);
        assertEquals(flow.board().playedCells(), restored.board().playedCells());
        assertEquals(flow.board().sideToMove(), restored.board().sideToMove());
        assertEquals(flow.board().rule(), restored.board().rule());
        assertEquals(stage, restored.exportState());
        assertEquals(cells, GomokuArchive.encode(restored.board()));
        assertEquals(flow.hasOpeningUndo(), restored.hasOpeningUndo());
        return restored;
    }

    @Test public void plainGameCanUndoBranchAndReloadWithoutGhostMoves() {
        for (OpeningMode mode : new OpeningMode[]{OpeningMode.FREESTYLE, OpeningMode.RENJU}) {
            OpeningFlow flow = game(mode);
            play(flow, 112, 113, 114, 115);
            new GomokuPlacement(flow.board()).tap(0, 0, null); // 预选不算着法
            flow = reload(flow);
            flow.board().undo();
            play(flow, 224);
            flow = reload(flow);
            assertEquals(Arrays.asList(112, 113, 114, 224), flow.board().playedCells());
            assertNull(flow.board().get(7, 10));
            for (int i = 0; i < 4; i++) flow.board().undo();
            assertFalse(flow.board().canUndo());
            assertEquals("", flow.exportHistory());
        }
    }

    @Test public void legacyStaticBoardRestoresOnlyNewMovesIncludingWhiteFirst() {
        OpeningFlow flow = game(OpeningMode.RENJU);
        String cells = "b" + ".".repeat(224) + "|w";
        assertTrue(GomokuArchive.restore(flow.board(), cells));
        assertEquals("", flow.exportHistory());
        play(flow, 112, 100);
        flow = reload(flow);
        assertEquals(Arrays.asList(112, 100), flow.board().playedCells());
        flow.board().undo();
        flow.board().undo();
        assertFalse(flow.board().canUndo());
        assertEquals(cells, GomokuArchive.encode(flow.board()));
    }

    @Test public void exchangeDialogRemainsUndoableAndAnAlternativeMoveReplacesOldBranch() {
        OpeningFlow flow = game(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        play(flow, 112, 96, 80);
        flow = reload(flow);
        assertEquals(OpeningFlow.Phase.SWAP3, flow.phase());
        assertTrue(flow.undo());
        play(flow, 81);
        flow = reload(flow);
        assertEquals(Arrays.asList(112, 96, 81), flow.board().playedCells());
        assertTrue(flow.declineSwap().ok());
        flow = reload(flow);
        play(flow, 0, 17, 18);
        flow = reload(flow);
        assertArrayEquals(new int[]{1, 2, 1, 3}, flow.pendingOffers());
        assertTrue(flow.removeFifth(1, 2).ok());
        play(flow, 222);
        flow = reload(flow);
        assertEquals(Arrays.asList(112, 96, 81, 0, 18, 222), flow.board().playedCells());
        flow.board().undo();
        assertTrue(flow.undo());
        assertEquals(OpeningFlow.Phase.FIFTH_REMOVE, flow.phase());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        flow = reload(flow);
        assertTrue(flow.swapDecided());
        assertFalse(flow.swapAccepted());
        assertTrue(flow.undo());
        assertEquals(OpeningFlow.Phase.SWAP3, flow.phase());
    }

    @Test public void legacyOpeningWithoutCoordinatesKeepsOnlySubsequentDecisions() {
        OpeningFlow old = game(OpeningMode.RIF_THREE_SWAP_FIVE_TWO);
        play(old, 112, 96, 80);
        String cells = GomokuArchive.encode(old.board());
        OpeningFlow flow = game(old.mode());
        assertTrue(GomokuArchive.restore(flow.board(), cells));
        assertTrue(flow.importState(old.exportState()));
        assertTrue(flow.swap().ok());
        flow = reload(flow);
        play(flow, 0, 17);
        flow = reload(flow);
        assertEquals(Arrays.asList(0), flow.board().playedCells());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        assertFalse(flow.hasOpeningUndo());
        assertFalse(flow.board().canUndo());
        assertEquals(cells, GomokuArchive.encode(flow.board()));
    }

    @Test public void swap2ColorChoiceAndSetupBoundarySurviveReload() {
        OpeningFlow flow = game(OpeningMode.SWAP2);
        play(flow, 112, 96, 80);
        assertTrue(flow.chooseAddTwo().ok());
        play(flow, 0, 1);
        assertTrue(flow.chooseFirstWhite().ok());
        flow = reload(flow);
        assertEquals(Piece.Kind.WHITE, flow.firstChoiceColor());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        assertTrue(flow.undo());
        assertTrue(flow.chooseBlack().ok());
        flow = reload(flow);
        assertEquals(Piece.Kind.BLACK, flow.secondChoiceColor());
        flow.board().setPlayMode(PlayMode.FREE_SETUP);
        play(flow, 130);
        assertEquals("", flow.exportHistory());
        flow.board().setPlayMode(PlayMode.RULE_BASED);
        play(flow, 161);
        flow = reload(flow);
        assertFalse(flow.hasOpeningUndo());
        assertEquals(Arrays.asList(161), flow.board().playedCells());
        flow.board().undo();
        assertFalse(flow.board().canUndo());
        assertNotNull(flow.board().get(8, 10));
    }

    @Test public void soosorvDeclarationAndOffersCanBeRewoundAndRestartClearsJournal() {
        OpeningFlow flow = game(OpeningMode.SOOSORV_8);
        play(flow, 112, 96, 80);
        assertTrue(flow.swap().ok());
        play(flow, 0);
        assertTrue(flow.declareFifthCount(2).ok());
        assertTrue(flow.declineSwap().ok());
        play(flow, 17, 18);
        assertTrue(flow.keepOffer(1, 2).ok());
        flow = reload(flow);
        assertTrue(flow.undo());
        assertEquals(2, flow.declaredFifthCount());
        assertArrayEquals(new int[]{1, 2, 1, 3}, flow.pendingOffers());
        flow.restartOpening();
        assertFalse(flow.hasOpeningUndo());
        assertEquals("", flow.exportHistory());
        assertTrue(flow.board().playedCells().isEmpty());
    }

    @Test public void taraguchiBothRoutesIncludeDecisionsWithoutInflatingMoveCount() {
        OpeningFlow flow = game(OpeningMode.TARAGUCHI_10);
        for (int cell : new int[]{112, 96, 80}) {
            play(flow, cell);
            assertTrue(flow.declineSwap().ok());
        }
        play(flow, 64);
        OpeningFlow single = reload(flow);
        assertTrue(single.chooseSingleFifth().ok());
        assertTrue(single.swap().ok());
        play(single, 48);
        assertTrue(single.declineSwap().ok());
        single = reload(single);
        assertTrue(single.undo());
        assertEquals(OpeningFlow.Phase.T_SWAP5, single.phase());
        assertTrue(flow.chooseTenFifth().ok());
        play(flow, 0, 2, 4, 6, 9, 11, 13, 31, 33, 35);
        flow = reload(flow);
        play(flow, 31);
        flow = reload(flow);
        assertEquals(Arrays.asList(112, 96, 80, 64, 31), flow.board().playedCells());
        assertTrue(flow.undo());
        assertEquals(10, flow.offersPlaced());
    }

    @Test public void malformedStaleOrOversizedHistoryNeverMutatesLoadedBoard() {
        OpeningFlow flow = game(OpeningMode.RENJU);
        play(flow, 112, 115);
        String cells = GomokuArchive.encode(flow.board()), stage = flow.exportState();
        String history = flow.exportHistory();
        for (String bad : new String[]{null, "", history + ",", history + ",112",
                history + ",225", history + ",-1", history + ",swap", history + ",d1",
                history + ",0".repeat(250), "x".repeat(1537), history.replace("112", "111"),
                history.replace("115", "1150"), history.replace("RENJU", "FREESTYLE")}) {
            assertNull(GomokuArchive.replayHistory(bad, flow.mode(), cells, stage));
        }
        assertNull(GomokuArchive.replayHistory(history, flow.mode(), cells.replace("|b", "|w"), stage));
        assertNull(GomokuArchive.replayHistory(history, flow.mode(), cells, "SWAP3|0|0|0|0|0|0|"));
        assertEquals(cells, GomokuArchive.encode(flow.board()));
        assertTrue(flow.board().canUndo());
    }

    @Test public void matchingFinalCellsCannotAuthorizeMovesAfterAWin() {
        OpeningFlow flow = game(OpeningMode.FREESTYLE);
        play(flow, 0, 15, 1, 16, 2, 17, 3, 18, 4);
        flow = reload(flow);
        String invalid = flow.exportHistory() + ",224";
        flow.board().set(14, 14, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        flow.board().setSideToMove(Piece.Kind.BLACK);
        assertNull(GomokuArchive.replayHistory(invalid, flow.mode(),
                GomokuArchive.encode(flow.board()), flow.exportState()));
    }

    @Test public void changingRulesDoesNotRetroactivelyInvalidateAnEarlierLegalDoubleThree() {
        OpeningFlow flow = game(OpeningMode.FREESTYLE);
        play(flow, 111, 0, 113, 2, 97, 4, 127, 6, 112);
        flow.board().setRule(GomokuRule.RENJU);
        flow = new OpeningFlow(flow.board(), OpeningMode.RENJU);
        play(flow, 224);
        flow = reload(flow);
        assertEquals(GomokuRule.RENJU, flow.board().rule());
        flow.board().undo();
        flow.board().undo();
        assertEquals(ForbiddenVerdict.DOUBLE_THREE, flow.board().checkForbidden(7, 7));
        assertFalse(flow.board().playedCells().contains(112));
    }

    @Test public void undoClearRestoresOnlyConfirmedMovesSinceTheLastEdit() {
        OpeningFlow flow = game(OpeningMode.FREESTYLE);
        play(flow, 112, 113);
        flow.board().setPlayMode(PlayMode.FREE_SETUP);
        play(flow, 114);
        flow.board().setPlayMode(PlayMode.RULE_BASED);
        play(flow, 115, 116);
        String before = flow.exportHistory();
        flow.board().reset();
        assertEquals("", flow.exportHistory());
        play(flow, 0);
        assertEquals(Arrays.asList(0), flow.board().playedCells());
        flow.board().undo();
        flow.board().undo();
        assertEquals(Arrays.asList(115, 116), flow.board().playedCells());
        assertEquals(before, flow.exportHistory());
        reload(flow);
        flow.board().undo();
        flow.board().undo();
        assertFalse(flow.board().canUndo());
        assertNotNull(flow.board().get(7, 9));
    }
}
