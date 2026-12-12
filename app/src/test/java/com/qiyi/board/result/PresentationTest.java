package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class PresentationTest {
    @Test public void foldedPreviewOnlyFormatsOneRealLine() {
        SearchPick pick = new SearchPick();
        for (int i = 1; i <= 3; i++) {
            pick.merge(EngineResult.builder(7).depth(15).multiPvIndex(i)
                    .principalVariation(Arrays.asList("7,7", "8,7", "8,8")).build());
        }
        PickText.Labeler labels = PickText.boardLabels(BoardKind.GOMOKU);
        String preview = PickText.preview(pick, 15, 15, labels);
        assertTrue(preview.contains("H8"));
        assertFalse(preview.contains("\n"));
        assertEquals(3, PickText.reviewRows(pick, 15, 15, labels).split("\n").length);
        pick.merge(EngineResult.builder(7).finalResult(true).bestMove("(none)").build());
        pick.markFinished();
        assertEquals("", PickText.preview(pick, 15, 15, labels));
    }
}
