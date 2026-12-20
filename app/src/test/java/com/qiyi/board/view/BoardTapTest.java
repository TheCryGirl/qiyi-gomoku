package com.qiyi.board.view;

import com.qiyi.board.model.Piece;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.GomokuPlacement;

import org.junit.Test;

import static org.junit.Assert.*;

public class BoardTapTest {
    private final BoardTap tap = new BoardTap(8);
    private final BoardFrame frame = BoardFrame.of(480, 480, 15, 15, false);
    private final float x = frame.centerX(7), y = frame.centerY(7);

    @Test public void 轻微抖动在系统容差内只响应一次() {
        tap.down(frame, 3, x, y);
        tap.move(3, x + 3, y - 4);
        assertArrayEquals(new int[]{7, 7}, tap.up(frame, 3, x + 8, y));
        assertNull(tap.up(frame, 3, x, y));
    }

    @Test public void 滑出再回到同一点不能当作点击() {
        tap.down(frame, 0, x, y);
        tap.move(0, x + 6, y + 6);
        tap.move(0, x, y);
        assertNull(tap.up(frame, 0, x, y));
    }

    @Test public void 即使没有移动事件也要检查抬手距离() {
        tap.down(frame, 0, x, y);
        assertNull(tap.up(frame, 0, x + 9, y)); // 仍在天元范围内
        tap.down(frame, 0, x, y);
        assertNull(tap.up(frame, 0, frame.centerX(12), y));
    }

    @Test public void 边界两侧即使只差两像素也不误点相邻格或盘外() {
        float middle = x + frame.cellSize() / 2f;
        tap.down(frame, 0, middle - 1, y);
        assertNull(tap.up(frame, 0, middle + 1, y));
        float edge = frame.left() - frame.cellSize() / 2f;
        tap.down(frame, 0, edge - 1, y);
        assertNull(tap.up(frame, 0, edge + 1, y));
        tap.down(frame, 0, edge + 1, y);
        assertNull(tap.up(frame, 0, edge - 1, y));
    }

    @Test public void 取消或更换手指后需重新按下() {
        tap.down(frame, 2, x, y);
        tap.cancel();
        assertNull(tap.up(frame, 2, x, y));
        tap.down(frame, 2, x, y);
        tap.move(1, x, y);
        assertNull(tap.up(frame, 2, x, y));
        tap.down(frame, 2, x, y);
        assertNull(tap.up(frame, 1, x, y));
        tap.down(frame, 1, x, y);
        assertArrayEquals(new int[]{7, 7}, tap.up(frame, 1, x, y));
    }

    @Test public void 翻转或变更尺寸即使仍命中天元也不能完成原手势() {
        tap.down(frame, 0, x, y);
        assertNull(tap.up(BoardFrame.of(480, 480, 15, 15, true), 0, x, y));
        tap.down(frame, 0, x, y);
        assertNull(tap.up(BoardFrame.of(481, 480, 15, 15, false), 0, x, y));
    }

    private int[] click(BoardFrame f, int row, int col) {
        tap.down(f, 0, f.centerX(col), f.centerY(row));
        return tap.up(f, 0, f.centerX(col) + 1, f.centerY(row));
    }

    @Test public void 翻转后预选与二次确认之间的滑动不能落子() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        GomokuPlacement play = new GomokuPlacement(board);
        BoardFrame f = BoardFrame.of(480, 480, 15, 15, true);
        int[] target = click(f, 3, 8);
        assertFalse(play.tap(target[0], target[1], null).boardChanged());
        assertTrue(play.hasPending());
        tap.down(f, 0, f.centerX(3), f.centerY(3));
        assertNull(tap.up(f, 0, f.centerX(8), f.centerY(3)));
        target = click(f, 3, 8);
        assertTrue(play.tap(target[0], target[1], null).boardChanged());
        assertEquals(Piece.Kind.BLACK, board.get(3, 8).kind());
        assertEquals(Piece.Kind.WHITE, board.sideToMove());
    }
}
