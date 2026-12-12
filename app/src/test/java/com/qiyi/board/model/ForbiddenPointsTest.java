package com.qiyi.board.model;

import org.junit.Test;

import java.util.BitSet;

import static org.junit.Assert.*;

public class ForbiddenPointsTest {
    private final GomokuBoard board = new GomokuBoard();
    private final Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
    private final Piece white = Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);

    private void cross(int row, int col) {
        board.set(row, col - 1, black);
        board.set(row, col + 1, black);
        board.set(row - 1, col, black);
        board.set(row + 1, col, black);
    }

    private OpeningFlow crossPosition() {
        board.setRule(GomokuRule.RENJU);
        cross(7, 7);
        return new OpeningFlow(board, OpeningMode.RENJU);
    }

    @Test public void repeatedHighlightsAreIndependentAndUndoInvalidatesThem() {
        OpeningFlow f = crossPosition();
        for (int sample = 0; sample < 2; sample++) {
            if (sample == 1) {
                for (int c = 0; c < 12; c++) board.set(2 + c % 3, c, c % 2 == 0 ? black : white);
            }
            for (int i = 0; i < 8; i++) f.forbiddenPoints();
            long start = System.nanoTime();
            int hits = 0;
            for (int i = 0; i < 100; i++) {
                BitSet points = f.forbiddenPoints();
                if (points.get(112)) hits++;
                points.clear();
            }
            System.out.println("highlight sample=" + sample + " 100 calls ns=" + (System.nanoTime() - start));
            assertEquals(100, hits);
        }
        board.set(7, 7, white);
        assertFalse(marked(f, 7, 7));
        board.undo();
        assertTrue(marked(f, 7, 7));
    }

    private boolean marked(OpeningFlow flow, int row, int col) {
        return flow.forbiddenPoints().get(row * board.cols() + col);
    }

    @Test public void marksOnlyTheDoubleThreeBeforeTappingWithoutChangingPlay() {
        OpeningFlow flow = crossPosition();
        board.clearHistory();
        BitSet points = flow.forbiddenPoints();
        assertTrue("double three at H8", points.get(7 * board.cols() + 7));
        assertEquals(1, points.cardinality());
        assertTrue(board.isEmpty(7, 7));
        assertFalse(board.canUndo());
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test public void gapMakingSixIsMarkedUnlessItAlsoWinsWithAnExactFive() {
        board.setRule(GomokuRule.RENJU);
        for (int col : new int[]{4, 5, 6, 8, 9}) board.set(7, col, black);
        OpeningFlow flow = new OpeningFlow(board, OpeningMode.RENJU);
        assertTrue(marked(flow, 7, 7));
        for (int row = 3; row <= 6; row++) board.set(row, 7, black);
        assertFalse(marked(flow, 7, 7));
    }

    @Test public void sameThreatIsHiddenForWhiteSetupFreestyleAndFinishedGame() {
        OpeningFlow flow = crossPosition();
        board.setSideToMove(Piece.Kind.WHITE);
        assertTrue(flow.forbiddenPoints().isEmpty());
        board.setSideToMove(Piece.Kind.BLACK);
        board.setPlayMode(PlayMode.FREE_SETUP);
        assertTrue(flow.forbiddenPoints().isEmpty());
        board.setPlayMode(PlayMode.RULE_BASED);
        board.setRule(GomokuRule.FREESTYLE);
        assertTrue(flow.forbiddenPoints().isEmpty());
        board.setRule(GomokuRule.RENJU);
        for (int col = 0; col < 6; col++) board.set(0, col, white);
        assertTrue(flow.forbiddenPoints().isEmpty());
        board.set(0, 3, null);
        assertTrue(marked(flow, 7, 7));
    }

    @Test public void onlyOpeningStepsThatAdjudicateBlackMovesShowTheThreat() {
        // Drive legal phases first; a composed double-three is not itself a valid archive.
        board.setRule(GomokuRule.RENJU);
        for (OpeningFlow.Phase phase : new OpeningFlow.Phase[]{OpeningFlow.Phase.FIFTH_PLACE,
                OpeningFlow.Phase.T_FIFTH_ONE, OpeningFlow.Phase.T_TEN_PLACE, OpeningFlow.Phase.SO_OFFERS}) {
            OpeningFlow flow = composedThreat(phase, 7);
            assertTrue(phase.name(), marked(flow, 7, 7));
        }
        for (OpeningFlow.Phase phase : new OpeningFlow.Phase[]{OpeningFlow.Phase.OPENING,
                OpeningFlow.Phase.T_SWAP4, OpeningFlow.Phase.FIFTH_REMOVE,
                OpeningFlow.Phase.T_TEN_CHOOSE, OpeningFlow.Phase.SO_CHOOSE}) {
            OpeningFlow flow = composedThreat(phase, 7);
            assertTrue(phase.name(), flow.forbiddenPoints().isEmpty());
        }
    }

    private OpeningFlow composedThreat(OpeningFlow.Phase phase, int row) {
        board.reset();
        OpeningMode mode = phase.name().startsWith("T_") ? OpeningMode.TARAGUCHI_10
                : phase.name().startsWith("SO_") ? OpeningMode.SOOSORV_8 : OpeningMode.RIF_THREE_SWAP_FIVE_TWO;
        if (phase != OpeningFlow.Phase.OPENING) {
            board.set(7, 7, black);
            board.set(6, 6, white);
            board.set(5, 5, black);
            board.set(4, 4, white);
        }
        OpeningFlow flow = new OpeningFlow(board, mode);
        String fields = switch (phase) {
            case OPENING, T_SWAP4 -> "0|0|0|0|0|0|";
            case FIFTH_REMOVE -> "2|0|1|0|0|0|0,1";
            case T_TEN_CHOOSE -> "0|0|1|0|0|0|0,1,2,3,4,5,6,7,16,17";
            case SO_CHOOSE -> "0|3|1|0|0|0|0,1,2";
            case SO_OFFERS -> "0|3|1|0|0|0|";
            default -> "0|0|1|0|0|0|";
        };
        assertTrue(phase.name(), flow.importState(phase.name() + "|" + fields));
        board.reset();
        cross(row, 7);
        assertTrue(RenjuReferee.checkForbidden(board, row, 7).isForbidden());
        return flow;
    }

    @Test public void openingRestrictionIsNotMistakenForForbiddenMove() {
        board.setRule(GomokuRule.RENJU);
        OpeningFlow flow = composedThreat(OpeningFlow.Phase.T_FIFTH_ONE, 2);
        assertFalse(marked(flow, 2, 7)); // outside 9x9, rejected before forbidden check
        flow = composedThreat(OpeningFlow.Phase.T_TEN_PLACE, 2);
        assertTrue(marked(flow, 2, 7));
        assertTrue(flow.tap(12, 7).ok()); // mirror of (2,7), not a stone on the board
        assertFalse(marked(flow, 2, 7));
    }
}
