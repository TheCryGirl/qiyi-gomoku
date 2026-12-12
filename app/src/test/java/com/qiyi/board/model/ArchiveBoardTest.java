package com.qiyi.board.model;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArchiveBoardTest {
    @Test public void invalidCellOrTurnNeverReplacesExistingBoard() {
        GomokuBoard board = new GomokuBoard();
        board.set(0, 1, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        String cells = ".".repeat(225);
        for (String bad : new String[]{cells + "|?",cells + "|wb",cells.substring(1),"x" + cells.substring(1) + "|b"}) {
            assertFalse(GomokuArchive.restore(board, bad));
            assertNotNull(board.get(0, 1));
            assertTrue(board.canUndo());
        }
    }
    @Test public void legacyStaticBoardAndTurnRoundTripWithoutInventingHistory() {
        GomokuBoard board = new GomokuBoard();
        String cells = "b" + ".".repeat(223) + "w";
        assertTrue(GomokuArchive.restore(board, cells + "|w"));
        assertEquals(cells + "|w", GomokuArchive.encode(board));
        assertFalse(board.canUndo());
        assertTrue(GomokuArchive.restore(board, cells));
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertTrue(board.playedCells().isEmpty());
    }
}
