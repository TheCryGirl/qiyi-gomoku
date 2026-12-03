package com.qiyi.board.integration;

import com.qiyi.board.model.*;
import com.qiyi.board.view.BoardFrame;
import org.junit.Test;
import static org.junit.Assert.*;

/** Both orientations must resolve screen input to the same rule-checked move. */
public class ClassicPlayViewTest {
    private XiangqiInteraction.Result tap(BoardFrame f, XiangqiInteraction game, int row, int col) {
        int[] hit=f.locate(f.centerX(col),f.centerY(row));
        assertArrayEquals(new int[]{row,col},hit);
        return game.tap(hit[0],hit[1]);
    }
    @Test public void flippingMidSelectionDoesNotMoveRookDiagonallyOrChangeTurn() {
        XiangqiBoard b=new XiangqiBoard(); b.setupInitialPosition(); b.clearHistory();
        XiangqiInteraction game=new XiangqiInteraction(b);String before=Fen.encode(b);
        BoardFrame normal=BoardFrame.of(900,1000,10,9,false), flipped=BoardFrame.of(900,1000,10,9,true);
        for(BoardFrame f:new BoardFrame[]{normal,flipped}) {
            tap(normal,game,9,0);
            assertTrue(tap(f,game,8,1).isInvalidMove());
            assertEquals(before,Fen.encode(b)); assertFalse(b.canUndo());
            tap(f,game,0,0); assertTrue(tap(f,game,1,0).isInvalidMove());
            assertEquals(before,Fen.encode(b)); assertFalse(b.canUndo());
            tap(normal,game,9,0); assertTrue(tap(f,game,8,0).boardChanged());
            assertEquals(Piece.Kind.BLACK,b.sideToMove()); assertTrue(game.undoTap());
            assertEquals(before,Fen.encode(b));assertFalse(b.canUndo());
        }
    }
}
