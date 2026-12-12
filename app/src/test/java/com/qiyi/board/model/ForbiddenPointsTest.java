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
        // Restore a composed position to exercise the phase gate with a real double three.
        OpeningFlow flow = crossPosition();
        for (OpeningFlow.Phase phase : new OpeningFlow.Phase[]{OpeningFlow.Phase.FIFTH_PLACE,
                OpeningFlow.Phase.T_FIFTH_ONE, OpeningFlow.Phase.T_TEN_PLACE, OpeningFlow.Phase.SO_OFFERS}) {
            assertTrue(flow.importState(phase.name() + "|0|3|0|0|0|0|"));
            assertTrue(phase.name(), marked(flow, 7, 7));
        }
        for (OpeningFlow.Phase phase : new OpeningFlow.Phase[]{OpeningFlow.Phase.OPENING,
                OpeningFlow.Phase.T_SWAP4, OpeningFlow.Phase.FIFTH_REMOVE,
                OpeningFlow.Phase.T_TEN_CHOOSE, OpeningFlow.Phase.SO_CHOOSE}) {
            assertTrue(flow.importState(phase.name() + "|0|3|0|0|0|0|"));
            assertTrue(phase.name(), flow.forbiddenPoints().isEmpty());
        }
    }

    @Test public void openingRestrictionIsNotMistakenForForbiddenMove() {
        board.setRule(GomokuRule.RENJU);
        cross(2, 7);
        OpeningFlow flow = new OpeningFlow(board, OpeningMode.TARAGUCHI_10);
        assertTrue(flow.importState("T_FIFTH_ONE|0|0|0|0|0|0|"));
        assertFalse(marked(flow, 2, 7)); // outside 9x9, rejected before forbidden check
        assertTrue(flow.importState("T_TEN_PLACE|0|0|0|0|0|0|"));
        assertTrue(marked(flow, 2, 7));
        assertTrue(flow.tap(12, 7).ok()); // mirror of (2,7), not a stone on the board
        assertFalse(marked(flow, 2, 7));
    }
}
