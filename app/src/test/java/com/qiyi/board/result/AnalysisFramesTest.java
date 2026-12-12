package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class AnalysisFramesTest {
    @Test public void fiveCandidatesInOneFrameKeepTheirOrderAndLatestDepth() {
        List<Runnable> queued = new ArrayList<>();
        SearchPick pick = new SearchPick();
        List<Integer> depths = new ArrayList<>();
        AnalysisFrames frames = new AnalysisFrames(queued::add, () -> depths.add(pick.firstDepth()));
        for (int frame = 1; frame <= 200; frame++) {
            for (int n = 1; n <= 5; n++) {
                pick.merge(EngineResult.builder(9).multiPvIndex(n).depth(frame)
                        .principalVariation(Collections.singletonList("b2e2")).build());
                frames.request();
            }
            assertEquals(1, queued.size());
            queued.remove(0).run();
            assertEquals(frame, (int) depths.get(frame - 1));
            assertNotNull(pick.candidate(5));
        }
        assertEquals(200, depths.size());
    }
    @Test public void staleFrameCannotRenderOrCancelNextRound() {
        List<Runnable> queued = new ArrayList<>();
        int[] count = {0};
        AnalysisFrames frames = new AnalysisFrames(queued::add, () -> count[0]++);
        frames.request(); frames.cancel(); frames.request();
        queued.remove(0).run();
        assertEquals(0, count[0]);
        frames.request();
        assertEquals(1, queued.size());
        queued.remove(0).run();
        assertEquals(1, count[0]);
    }
}
