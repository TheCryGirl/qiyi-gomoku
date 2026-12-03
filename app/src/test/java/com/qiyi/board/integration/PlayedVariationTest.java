package com.qiyi.board.integration;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.*;
import com.qiyi.board.result.*;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

/** A real alternating sequence on the standard Xiangqi board; protocol squares are not screen squares. */
public class PlayedVariationTest {
    private String play(XiangqiBoard b, XiangqiInteraction game,int r,int c,int toR,int toC){
        Piece.Kind mover=b.sideToMove();game.tap(r,c);assertTrue(game.hasSelection());
        String uci=PvTrail.protocolMove(BoardKind.XIANGQI,game.selectedRow(),game.selectedCol(),toR,toC);
        assertTrue("fixture must be a legal move: "+uci,game.tap(toR,toC).boardChanged()); assertNotEquals(mover,b.sideToMove());return uci;
    }
    @Test public void bothSidesPlayFirstLineThenPredictionBecomesFreshFirstPick(){
        XiangqiBoard b=new XiangqiBoard();b.setupInitialPosition();XiangqiInteraction input=new XiangqiInteraction(b);
        BoardKind kind=b.kind(); FollowSession f=new FollowSession(); f.startManual(Fen.encode(b),true);
        // Red cannon h2e2, black horse h9g7, red horse b0c2, black rook i9h9.
        f.noteFirstPick(kind,"h2e2",18,Arrays.asList("h2e2","h9g7","b0c2","i9h9"));
        String a=play(b,input,7,7,7,4);assertEquals("h2e2",a); assertTrue(f.onLegalMove(kind,a,Fen.encode(b)));
        f.beginAutoRound(Fen.encode(b)); assertEquals("h9g7",f.prediction());assertEquals(EngineResult.UNKNOWN,f.roundDepth());
        f.noteFirstPick(kind,"h9g7",1,Arrays.asList("h9g7")); // shallow reply shouldn't truncate a still matching forecast
        String reply=play(b,input,0,7,2,6);assertEquals("h9g7",reply);assertTrue(f.onLegalMove(kind,reply,Fen.encode(b)));
        f.beginAutoRound(Fen.encode(b));assertEquals("b0c2",f.prediction());assertEquals(EngineResult.UNKNOWN,f.roundDepth());
        f.noteFirstPick(kind,"b0a2",4,Arrays.asList("b0a2","a9a8"));assertNull(f.prediction());assertEquals("b0a2",f.roundFirstMove());assertEquals(4,f.roundDepth());
        String different=play(b,input,9,1,7,2);assertTrue(f.onLegalMove(kind,different,Fen.encode(b)));assertNull(f.prediction());assertTrue(f.active());
    }
}
