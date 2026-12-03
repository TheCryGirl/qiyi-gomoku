package com.qiyi.board.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.model.Board;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.XiangqiBoard;

import org.junit.Test;

/**
 * {@link BoardFrame} 的像素映射回归：翻转（180° 视角）只改「哪个行列画在哪」，
 * 不动版面，且绘制与命中用的是同一份映射。
 *
 * <p>尺寸取 900×1000（象棋 9 列 10 行）与 960×960（五子棋 15×15），
 * 期望值按原实现的手工算式写死，任何一处偏移都会被这些断言抓住。
 */
public class BoardFrameTest {

    /** 允许的浮点误差（像素）。 */
    private static final float EPS = 1e-3f;

    private static final int W = 900;
    private static final int H = 1000;
    private static final int XQ_ROWS = 10;
    private static final int XQ_COLS = 9;

    private static BoardFrame xiangqi(boolean flipped) {
        return BoardFrame.of(W, H, XQ_ROWS, XQ_COLS, flipped);
    }

    // ---------------------------------------------------------------- 版面

    /**
     * 原实现的手工算式：labelPad = min(w,h)*0.06 = 54；
     * cell = min((900-108)/8, (1000-108)/9) = min(99, 99.111) = 99；
     * originX = (900-8*99)/2 = 54；originY = (1000-9*99)/2 = 54.5。
     */
    @Test
    public void unflippedMappingMatchesOriginalFormula() {
        BoardFrame f = xiangqi(false);
        assertEquals(99f, f.cellSize(), EPS);
        assertEquals(54f, f.left(), EPS);
        assertEquals(54.5f, f.top(), EPS);
        assertEquals(54f + 8 * 99f, f.right(), EPS);
        assertEquals(54.5f + 9 * 99f, f.bottom(), EPS);
        for (int c = 0; c < XQ_COLS; c++) {
            assertEquals(54f + c * 99f, f.centerX(c), EPS);
        }
        for (int r = 0; r < XQ_ROWS; r++) {
            assertEquals(54.5f + r * 99f, f.centerY(r), EPS);
        }
    }

    @Test
    public void flippedMappingMirrorsRowAndColumn() {
        BoardFrame f = xiangqi(true);
        for (int c = 0; c < XQ_COLS; c++) {
            assertEquals(54f + (XQ_COLS - 1 - c) * 99f, f.centerX(c), EPS);
            assertEquals(XQ_COLS - 1 - c, f.displayCol(c));
        }
        for (int r = 0; r < XQ_ROWS; r++) {
            assertEquals(54.5f + (XQ_ROWS - 1 - r) * 99f, f.centerY(r), EPS);
            assertEquals(XQ_ROWS - 1 - r, f.displayRow(r));
        }
    }

    /** 180° 视角：任意两点关于棋盘中心对称，且棋盘边界、格距一个像素都不变。 */
    @Test
    public void flipKeepsLayoutAndCentersOnBoardCenter() {
        BoardFrame plain = xiangqi(false);
        BoardFrame flip = xiangqi(true);
        assertEquals(plain.cellSize(), flip.cellSize(), EPS);
        assertEquals(plain.left(), flip.left(), EPS);
        assertEquals(plain.right(), flip.right(), EPS);
        assertEquals(plain.top(), flip.top(), EPS);
        assertEquals(plain.bottom(), flip.bottom(), EPS);
        float centerX = (plain.left() + plain.right()) / 2f;
        float centerY = (plain.top() + plain.bottom()) / 2f;
        for (int c = 0; c < XQ_COLS; c++) {
            assertEquals(2f * centerX, flip.centerX(c) + plain.centerX(c), EPS);
        }
        for (int r = 0; r < XQ_ROWS; r++) {
            assertEquals(2f * centerY, flip.centerY(r) + plain.centerY(r), EPS);
        }
    }

    /** 盘边标锚点必须与视角无关，否则翻转后列标会跑到棋盘顶上。 */
    @Test
    public void coordinateAnchorsDoNotMoveWhenFlipped() {
        BoardFrame plain = xiangqi(false);
        BoardFrame flip = xiangqi(true);
        assertEquals(plain.columnLabelBaselineY(), flip.columnLabelBaselineY(), EPS);
        assertEquals(plain.rowLabelRightX(), flip.rowLabelRightX(), EPS);
        assertEquals(plain.labelTextSize(), flip.labelTextSize(), EPS);
        assertTrue("列标要贴在棋盘下边", flip.columnLabelBaselineY() > flip.bottom());
        assertTrue("行标要贴在棋盘左侧", flip.rowLabelRightX() < flip.left());
        // 列标不会越出视口
        assertTrue(flip.columnLabelBaselineY() <= H - 2f + EPS);
    }

    // ---------------------------------------------------------------- 河界

    /**
     * 象棋河界断口：无论是否翻转，断口都在纵向正中、宽度恒为一格，
     * 上下两段竖线等长——这正是不能照搬「从顶点画到第 4 行」的地方。
     */
    @Test
    public void riverGapStaysInTheMiddleWhenFlipped() {
        for (boolean flipped : new boolean[]{false, true}) {
            BoardFrame f = xiangqi(flipped);
            float[] gap = f.riverGap(4);
            assertEquals("断口宽度恒为一格", f.cellSize(), gap[1] - gap[0], EPS);
            assertEquals("断口在纵向正中",
                    (f.top() + f.bottom()) / 2f, (gap[0] + gap[1]) / 2f, EPS);
            assertEquals("上段竖线长度", 4 * f.cellSize(), gap[0] - f.top(), EPS);
            assertEquals("下段竖线长度", 4 * f.cellSize(), f.bottom() - gap[1], EPS);
        }
        // 未翻转：断口上沿是第 4 行；翻转后第 4 行跑到下方，断口按物理上下返回
        BoardFrame plain = xiangqi(false);
        assertArrayEquals(new float[]{plain.centerY(4), plain.centerY(5)}, plain.riverGap(4), EPS);
        BoardFrame flip = xiangqi(true);
        assertArrayEquals(new float[]{flip.centerY(5), flip.centerY(4)}, flip.riverGap(4), EPS);
        assertTrue("翻转后第 5 行在上方", flip.centerY(5) < flip.centerY(4));
    }

    @Test
    public void riverWordsStayAtTheirPhysicalSpot() {
        for (boolean flipped : new boolean[]{false, true}) {
            BoardFrame f = xiangqi(flipped);
            assertEquals(54f + 1.5f * 99f, f.riverLeftTextX(), EPS);
            assertEquals(54f + 6.5f * 99f, f.riverRightTextX(), EPS);
        }
        // 与原实现的 centerX(1)+0.5 格 / centerX(7)-0.5 格完全等价（未翻转时逐像素相同）
        BoardFrame plain = xiangqi(false);
        assertEquals(plain.centerX(1) + 0.5f * plain.cellSize(), plain.riverLeftTextX(), EPS);
        assertEquals(plain.centerX(7) - 0.5f * plain.cellSize(), plain.riverRightTextX(), EPS);
    }

    // ---------------------------------------------------------------- 命中

    @Test
    public void locateRoundTripsEveryPointInBothOrientations() {
        for (boolean flipped : new boolean[]{false, true}) {
            BoardFrame f = xiangqi(flipped);
            for (int r = 0; r < XQ_ROWS; r++) {
                for (int c = 0; c < XQ_COLS; c++) {
                    int[] hit = f.locate(f.centerX(c), f.centerY(r));
                    assertNotNull("(" + r + "," + c + ") flipped=" + flipped, hit);
                    assertEquals(r, hit[0]);
                    assertEquals(c, hit[1]);
                }
            }
        }
    }

    /** 翻转后点棋盘右下角那个交叉点，必须回到模型里的 (0,0)。 */
    @Test
    public void locateMapsPhysicalCornerBackToModelCorner() {
        BoardFrame flip = xiangqi(true);
        int[] hit = flip.locate(flip.right(), flip.bottom());
        assertNotNull(hit);
        assertArrayEquals(new int[]{0, 0}, hit);
        int[] topLeft = flip.locate(flip.left(), flip.top());
        assertNotNull(topLeft);
        assertArrayEquals(new int[]{XQ_ROWS - 1, XQ_COLS - 1}, topLeft);
    }

    @Test
    public void locateReturnsNullOutsideBoard() {
        BoardFrame f = xiangqi(true);
        assertNull(f.locate(f.right() + 2 * f.cellSize(), f.centerY(0)));
        assertNull(f.locate(f.left() - 2 * f.cellSize(), f.centerY(0)));
        assertNull(f.locate(f.centerX(0), f.bottom() + 2 * f.cellSize()));
        assertNull(f.locate(-5000f, -5000f));
    }

    /**
     * 命中的容差按最近交叉点算，翻转后同样成立。
     *
     * <p>注意方向：180° 视角下模型列号随物理 x 增大而<b>减小</b>，
     * 所以往右偏 0.6 格归到的是第 2 列（而不是第 4 列）——这正是「命中不能只镜像又重复镜像」。
     */
    @Test
    public void locateSnapsToNearestPointAfterFlip() {
        BoardFrame flip = xiangqi(true);
        float cell = flip.cellSize();
        assertEquals(3, flip.locate(flip.centerX(3) + 0.4f * cell, flip.centerY(6))[1]);
        assertEquals(2, flip.locate(flip.centerX(3) + 0.6f * cell, flip.centerY(6))[1]);
        assertEquals(6, flip.locate(flip.centerX(3) + 0.6f * cell, flip.centerY(6))[0]);
        // 未翻转时方向相反，作为对照
        BoardFrame plain = xiangqi(false);
        assertEquals(4, plain.locate(plain.centerX(3) + 0.6f * cell, plain.centerY(6))[1]);
    }

    @Test
    public void gomokuMappingAlsoFlips() {
        int size = 15;
        int w = 960;
        BoardFrame plain = BoardFrame.of(w, w, size, size, false);
        BoardFrame flip = BoardFrame.of(w, w, size, size, true);
        assertEquals(plain.cellSize(), flip.cellSize(), EPS);
        assertEquals(plain.left(), flip.left(), EPS);
        for (int i = 0; i < size; i++) {
            assertEquals(plain.centerX(size - 1 - i), flip.centerX(i), EPS);
            assertEquals(plain.centerY(size - 1 - i), flip.centerY(i), EPS);
            int[] hit = flip.locate(flip.centerX(i), flip.centerY(i));
            assertNotNull(hit);
            assertEquals(i, hit[0]);
            assertEquals(i, hit[1]);
        }
        // 五子棋没有河界，盘边标锚点同样不动
        assertEquals(plain.columnLabelBaselineY(), flip.columnLabelBaselineY(), EPS);
        assertEquals(plain.rowLabelRightX(), flip.rowLabelRightX(), EPS);
    }

    // ---------------------------------------------------------------- 盘边标文字

    @Test
    public void coordinateLabelTextIsIndependentOfViewAngle() {
        Board gomoku = new GomokuBoard();
        Board xiangqi = new XiangqiBoard();
        assertEquals("A1", BoardFrame.labelFor(0, 0, gomoku));
        assertEquals("O15", BoardFrame.labelFor(14, 14, gomoku));
        assertEquals("(0,1)", BoardFrame.labelFor(0, 0, xiangqi));
        assertEquals("(9,9)", BoardFrame.labelFor(9, 8, xiangqi));
        assertEquals("", BoardFrame.labelFor(0, 0, null));
    }

    /** 翻转只影响像素映射，不影响行列号的语义（模型坐标不跟着换）。 */
    @Test
    public void flipDoesNotChangeModelCoordinates() {
        BoardFrame flip = xiangqi(true);
        Board gomoku = new GomokuBoard();
        assertEquals("A1", flip.coordinateLabel(0, 0, gomoku));
        assertEquals("(0,1)", flip.coordinateLabel(0, 0, new XiangqiBoard()));
        assertTrue(flip.flipped());
        assertFalse(xiangqi(false).flipped());
    }
}