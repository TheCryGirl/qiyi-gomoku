package com.qiyi.board.model;

import com.qiyi.board.engine.PositionValidator;
import org.junit.Test;
import java.util.BitSet;

import static com.qiyi.board.model.GomokuBoard.Outcome.*;
import static org.junit.Assert.*;

public class GomokuOutcomeTest {
    private final GomokuBoard board = new GomokuBoard();
    private final Piece black = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
    private final Piece white = Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE);

    @Test public void crossingLinesMarkAllNineStonesAndUndoClearsThem() {
        BitSet expected = new BitSet();
        for (int i = 5; i <= 9; i++) {
            expected.set(i * 15 + i);
            expected.set(i * 15 + 14 - i);
            if (i == 7) continue;
            board.set(i, i, black);
            board.set(i, 14 - i, black);
        }
        assertEquals(PLAYING, board.outcome());
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(7, 7, null);
        assertTrue(placement.tap(7, 7, null).boardChanged());
        assertEquals(BLACK_WIN, board.outcome());
        assertEquals(expected, board.winningPoints());
        board.winningPoints().clear();
        assertEquals(9, board.winningPoints().cardinality());
        assertEquals(GomokuPlacement.Result.Kind.IGNORED, placement.tap(0, 1, null).kind());
        assertFalse(placement.hasPending());
        board.undo();
        assertEquals(PLAYING, board.outcome());
        assertTrue(board.winningPoints().isEmpty());
        assertEquals(GomokuPlacement.Result.Kind.PENDING, placement.tap(0, 1, null).kind());
    }

    @Test public void changingRulesRechecksOverlinesAndDoesNotGuessAWinnerForBoth() {
        for (int i = 0; i < 6; i++) board.set(0, i, black);
        assertEquals(BLACK_WIN, board.outcome());
        assertEquals(6, board.winningPoints().cardinality());
        board.setRule(GomokuRule.RENJU);
        assertEquals(PLAYING, board.outcome());
        assertTrue(board.winningPoints().isEmpty());
        for (int i = 9; i < 15; i++) board.set(i, 14, white);
        assertEquals(WHITE_WIN, board.outcome());
        assertEquals(6, board.winningPoints().cardinality());
        assertTrue(board.winningPoints().get(224));
        board.setRule(GomokuRule.FREESTYLE);
        assertEquals(BOTH, board.outcome());
        assertEquals(12, board.winningPoints().cardinality());
        board.reset();
        assertEquals(PLAYING, board.outcome());
        board.undo();
        assertEquals(BOTH, board.outcome());
    }

    @Test public void staticBoardWithFiveCanStillBeEdited() {
        for (int i = 0; i < 5; i++) board.set(i, 0, white);
        board.setPlayMode(PlayMode.FREE_SETUP);
        GomokuPlacement placement = new GomokuPlacement(board);
        placement.tap(7, 7, black);
        assertTrue(placement.tap(7, 7, black).boardChanged());
        placement.eraseTap(0, 0);
        assertTrue(placement.eraseTap(0, 0).boardChanged());
        assertEquals(PLAYING, board.outcome());
    }

    @Test public void fullBoardWithoutLinesDoesNotStartAnotherEngineSearch() {
        // 113 黑 112 白，各方向同色连续均不足五子。
        for (int row = 0; row < 15; row++) {
            for (int col = 0; col < 15; col++) {
                board.set(row, col, (row + 2 * col) % 4 < 2 ? black : white);
            }
        }
        board.setSideToMove(Piece.Kind.WHITE);
        assertEquals(FULL, board.outcome());
        assertFalse(board.hasFiveInARow());
        PositionValidator.Result result = PositionValidator.validate(board);
        assertFalse(result.ok());
        assertTrue(result.message(), result.message().contains("已满"));
        board.set(0, 0, null);
        board.setSideToMove(Piece.Kind.BLACK);
        assertEquals(PLAYING, board.outcome());
        assertTrue(PositionValidator.validate(board).ok());
    }
}
