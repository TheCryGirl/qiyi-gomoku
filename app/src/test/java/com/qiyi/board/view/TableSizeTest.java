package com.qiyi.board.view;

import org.junit.Test;
import static org.junit.Assert.*;

public class TableSizeTest {
    @Test public void narrowWindowsStaySingleColumnAndWideBoardsKeepTheirAspect() {
        assertEquals(0, TableSize.boardColumn(360, 720, 1f, 1f));
        assertEquals(0, TableSize.boardColumn(590, 380, 1f, 1f));
        assertEquals(0, TableSize.boardColumn(800, 180, 1f, 1f));
        assertEquals(360, TableSize.boardColumn(800, 360, 1f, 1f));
        assertEquals(310, TableSize.boardColumn(800, 360, 1f, 1.16f));
        assertEquals(720, TableSize.boardColumn(1600, 720, 2f, 1f));
        assertEquals(0, TableSize.boardColumn(800, 1100, 1f, 1f));
    }
    @Test public void rightColumnKeepsSpaceForToolsEvenAtTheBreakpoint() {
        for (int w = 600; w <= 1200; w += 10) {
            int board = TableSize.boardColumn(w, 470, 1f, 1f);
            assertTrue(w - board >= 320);
            assertTrue(board == 0 || board >= 240 && board <= 470);
        }
    }
}
