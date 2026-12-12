package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class XiangqiRulesTest {

    @Test
    public void rejectsNullEmptyOutOfBoundsAndStationaryMoves() {
        XiangqiBoard board = new XiangqiBoard();
        assertFalse(XiangqiRules.isValidMove(null, 0, 0, 1, 0));
        assertFalse(move(board, 0, 0, 1, 0));
        put(board, 0, 0, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertFalse(move(board, 0, 0, 0, 0));
        assertFalse(move(board, -1, 0, 0, 0));
        assertFalse(move(board, 0, 0, 10, 0));
        assertFalse(move(board, 0, 0, 0, 9));
        assertFalse(move(board, Integer.MAX_VALUE, 0, 1, 0));
    }

    @Test
    public void chariotMovesStraightWithNoBlocker() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertTrue(move(board, 4, 4, 4, 8));
        assertTrue(move(board, 4, 4, 0, 4));
        assertFalse(move(board, 4, 4, 5, 5));
        put(board, 4, 6, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertFalse(move(board, 4, 4, 4, 8));
        assertTrue(move(board, 4, 4, 4, 6));
    }

    @Test
    public void cannotCaptureFriendlyPiece() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 0, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        put(board, 4, 2, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        assertFalse(move(board, 4, 0, 4, 2));
        put(board, 4, 2, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 4, 0, 4, 2));
    }

    @Test
    public void horseChecksAllEightLegs() {
        int[][] offsets = {{2, 1}, {2, -1}, {-2, 1}, {-2, -1},
                {1, 2}, {-1, 2}, {1, -2}, {-1, -2}};
        for (int[] offset : offsets) {
            XiangqiBoard board = new XiangqiBoard();
            put(board, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
            assertTrue(move(board, 4, 4, 4 + offset[0], 4 + offset[1]));
            int legRow = 4 + (Math.abs(offset[0]) == 2 ? offset[0] / 2 : 0);
            int legCol = 4 + (Math.abs(offset[1]) == 2 ? offset[1] / 2 : 0);
            put(board, legRow, legCol, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
            assertFalse(move(board, 4, 4, 4 + offset[0], 4 + offset[1]));
        }
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.HORSE);
        assertFalse(move(board, 4, 4, 5, 5));
    }

    @Test
    public void elephantChecksEyeAndRiverForBothSides() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 2, 2, Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT);
        assertTrue(move(board, 2, 2, 4, 4));
        assertTrue(move(board, 2, 2, 0, 0));
        assertFalse(move(board, 2, 2, 3, 3));
        put(board, 3, 3, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertFalse(move(board, 2, 2, 4, 4));
        put(board, 4, 6, Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT);
        assertFalse(move(board, 4, 6, 6, 8));
        put(board, 7, 2, Piece.Kind.RED, Piece.XiangqiType.ELEPHANT);
        assertTrue(move(board, 7, 2, 5, 4));
        put(board, 5, 6, Piece.Kind.RED, Piece.XiangqiType.ELEPHANT);
        assertFalse(move(board, 5, 6, 3, 8));
    }

    @Test
    public void advisorStaysInsideOwnPalace() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 1, 4, Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR);
        assertTrue(move(board, 1, 4, 0, 3));
        assertTrue(move(board, 1, 4, 2, 5));
        assertFalse(move(board, 1, 4, 1, 5));
        assertFalse(move(board, 1, 4, 3, 6));
        put(board, 2, 3, Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR);
        assertFalse(move(board, 2, 3, 3, 4));
        assertFalse(move(board, 2, 3, 1, 2));
        put(board, 8, 4, Piece.Kind.RED, Piece.XiangqiType.ADVISOR);
        assertTrue(move(board, 8, 4, 7, 3));
        assertTrue(move(board, 8, 4, 9, 5));
        put(board, 7, 3, Piece.Kind.RED, Piece.XiangqiType.ADVISOR);
        assertFalse(move(board, 7, 3, 6, 4));
    }

    @Test
    public void generalMovesOneOrthogonalStepInsideOwnPalace() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 1, 4, Piece.Kind.BLACK, Piece.XiangqiType.GENERAL);
        assertTrue(move(board, 1, 4, 0, 4));
        assertTrue(move(board, 1, 4, 1, 3));
        assertFalse(move(board, 1, 4, 2, 5));
        assertFalse(move(board, 1, 4, 3, 4));
        put(board, 1, 4, null, null);
        put(board, 2, 3, Piece.Kind.BLACK, Piece.XiangqiType.GENERAL);
        assertFalse(move(board, 2, 3, 3, 3));
        assertFalse(move(board, 2, 3, 2, 2));
        put(board, 8, 5, Piece.Kind.RED, Piece.XiangqiType.GENERAL);
        assertTrue(move(board, 8, 5, 9, 5));
        assertFalse(move(board, 8, 5, 8, 6));
    }

    @Test
    public void generalsCannotFaceAfterAnyPieceMoves() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 0, 4, Piece.Kind.BLACK, Piece.XiangqiType.GENERAL);
        put(board, 9, 4, Piece.Kind.RED, Piece.XiangqiType.GENERAL);
        assertFalse(move(board, 0, 4, 1, 4));
        assertTrue(move(board, 0, 4, 0, 3));
        put(board, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertTrue(move(board, 0, 4, 1, 4));
        assertFalse(move(board, 4, 4, 4, 5));
        assertTrue(move(board, 4, 4, 5, 4));
        assertFalse(move(board, 0, 4, 9, 4));
    }

    @Test
    public void blackSoldierMovesForwardAndSidewaysOnlyAfterCrossing() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 4, 4, 5, 4));
        assertFalse(move(board, 4, 4, 4, 3));
        assertFalse(move(board, 4, 4, 3, 4));
        assertFalse(move(board, 4, 4, 6, 4));
        put(board, 5, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 5, 4, 6, 4));
        assertTrue(move(board, 5, 4, 5, 3));
        assertTrue(move(board, 5, 4, 5, 5));
        assertFalse(move(board, 5, 4, 4, 4));
        assertFalse(move(board, 5, 4, 6, 5));
        put(board, 9, 0, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 9, 0, 9, 1));
    }

    @Test
    public void redSoldierMovesTowardDecreasingRows() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 5, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 5, 4, 4, 4));
        assertFalse(move(board, 5, 4, 5, 3));
        assertFalse(move(board, 5, 4, 6, 4));
        put(board, 4, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 4, 4, 3, 4));
        assertTrue(move(board, 4, 4, 4, 3));
        assertTrue(move(board, 4, 4, 4, 5));
        assertFalse(move(board, 4, 4, 5, 4));
        put(board, 0, 8, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 0, 8, 0, 7));
    }

    @Test
    public void cannonNeedsExactlyOneScreenToCapture() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 0, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        assertTrue(move(board, 4, 0, 4, 8));
        assertFalse(move(board, 4, 0, 5, 1));
        put(board, 4, 8, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        assertFalse(move(board, 4, 0, 4, 8));
        put(board, 4, 3, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        assertTrue(move(board, 4, 0, 4, 8));
        assertFalse(move(board, 4, 0, 4, 7));
        put(board, 4, 5, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        assertFalse(move(board, 4, 0, 4, 8));
        put(board, 4, 5, null, null);
        put(board, 4, 8, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertFalse(move(board, 4, 0, 4, 8));
    }

    @Test
    public void cannonCanCaptureVerticallyInEitherDirection() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 4, Piece.Kind.BLACK, Piece.XiangqiType.CANNON);
        put(board, 2, 4, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        put(board, 0, 4, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        put(board, 6, 4, Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER);
        put(board, 9, 4, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        assertTrue(move(board, 4, 4, 0, 4));
        assertTrue(move(board, 4, 4, 9, 4));
    }

    @Test
    public void cannotExposeGeneralToEnemyChariot() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 0, 4, Piece.Kind.BLACK, Piece.XiangqiType.GENERAL);
        put(board, 8, 4, Piece.Kind.RED, Piece.XiangqiType.CHARIOT);
        put(board, 3, 4, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        assertFalse(move(board, 3, 4, 3, 5));
        assertTrue(move(board, 3, 4, 8, 4));
        put(board, 3, 4, null, null);
        assertFalse(move(board, 0, 4, 1, 4));
    }

    @Test
    public void validationDoesNotChangeBoardTurnOrUndoHistory() {
        XiangqiBoard board = new XiangqiBoard();
        put(board, 4, 0, Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT);
        put(board, 4, 3, Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
        board.clearHistory();
        Piece source = board.get(4, 0);
        Piece target = board.get(4, 3);
        Piece.Kind turn = board.sideToMove();
        assertTrue(move(board, 4, 0, 4, 3));
        assertFalse(move(board, 4, 0, 5, 1));
        assertEquals(source, board.get(4, 0));
        assertEquals(target, board.get(4, 3));
        assertNull(board.get(5, 1));
        assertEquals(turn, board.sideToMove());
        assertFalse(board.canUndo());
    }

    private static boolean move(XiangqiBoard board, int fromRow, int fromCol,
                                 int toRow, int toCol) {
        return XiangqiRules.isValidMove(board, fromRow, fromCol, toRow, toCol);
    }

    private static void put(XiangqiBoard board, int row, int col,
                            Piece.Kind side, Piece.XiangqiType type) {
        board.set(row, col, side == null ? null : Piece.of(side, type));
    }
}
