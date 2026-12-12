package com.qiyi.board.model;

import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class RenderLoadTest {
    @Test public void repeatedScoresDoNotInvalidateUnchangedArrows() {
        ArrowSet set = new ArrowSet();
        int[] redraws = {0};
        set.setListener(s -> redraws[0]++);
        for (int i = 0; i < 1000; i++) {
            set.set(Collections.singletonList(new BoardArrow(1, 2, 3, 4, "1", 0xFF123456)));
        }
        System.out.println("1000 identical placements: notifications=" + redraws[0]);
        assertEquals(1, redraws[0]);
        set.set(Collections.singletonList(new BoardArrow(1, 2, 3, 4, "2", 0xFF123456)));
        set.set(Collections.singletonList(new BoardArrow(1, 2, 3, 4, "2", 0xFF000000)));
        set.set(set.arrows());
        assertEquals(1, set.size());
        set.clear(); set.clear();
        assertEquals(4, redraws[0]);
    }
}
