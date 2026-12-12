package com.qiyi.board.result;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.qiyi.board.model.BoardKind;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * {@link PvTrail} 回归：A 快速连续 / B 偏离 / C 到尾，外加坏 token 截断、错误棋种、仅裸坐标、
 * 坐标规范化与「只认当前 PV」。纯 Java，不碰 Android 与引擎。
 */
public class PvTrailTest {

    private PvTrail trail;

    @Before
    public void setUp() {
        trail = new PvTrail();
    }

    private static List<String> pv(String... moves) {
        return new ArrayList<>(Arrays.asList(moves));
    }

    // —— A 快速连续 ——

    @Test
    public void a1ConsecutiveAdvancesWalkDownThePv() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6", "11,6"));
        assertEquals("9,6", trail.predictedMove());

        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));
        assertEquals("10,6", trail.predictedMove());

        assertEquals("11,6", trail.advance(BoardKind.GOMOKU, "10,6"));
        assertEquals("11,6", trail.predictedMove());

        assertNull("PV 到头", trail.advance(BoardKind.GOMOKU, "11,6"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void a2ReturnValueFeedsTheNextAdvance() {
        trail.record(BoardKind.XIANGQI, pv("h2e2", "h9g7", "b2e2", "b9c7"));

        String next = trail.predictedMove();
        next = trail.advance(BoardKind.XIANGQI, next);
        next = trail.advance(BoardKind.XIANGQI, next);
        assertEquals("b2e2", next);
        next = trail.advance(BoardKind.XIANGQI, next);
        assertEquals("b9c7", next);
        assertNull(trail.advance(BoardKind.XIANGQI, next));
    }

    @Test
    public void a3NewRecordAtCurrentRootReplacesTheTrail() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6", "11,6"));
        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));

        trail.record(BoardKind.GOMOKU, pv("3,3", "4,4"));
        assertEquals("3,3", trail.predictedMove());
        assertEquals("4,4", trail.advance(BoardKind.GOMOKU, "3,3"));
        assertNull("旧 PV 的 token 不属于新变例", trail.advance(BoardKind.GOMOKU, "10,6"));
        assertNull(trail.predictedMove());
    }

    // —— B 偏离 ——

    @Test
    public void b1DeviationClearsTheWholeTrail() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));

        assertNull(trail.advance(BoardKind.GOMOKU, "9,7"));
        assertNull(trail.predictedMove());
        assertNull("作废后原首着也不能命中", trail.advance(BoardKind.GOMOKU, "9,6"));
    }

    @Test
    public void b2DeviationAfterOneStepDropsTheRemainder() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6", "11,6"));
        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));

        assertNull(trail.advance(BoardKind.GOMOKU, "10,7"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void b3UnusableActualMoveIsTreatedAsDeviation() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        assertNull(trail.advance(BoardKind.GOMOKU, null));
        assertNull(trail.predictedMove());

        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        assertNull(trail.advance(BoardKind.GOMOKU, "   "));
        assertNull(trail.predictedMove());

        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        assertNull(trail.advance(BoardKind.GOMOKU, "(none)"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void b4WrongBoardKindClearsTheTrail() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        assertNull(trail.advance(BoardKind.XIANGQI, "h2e2"));
        assertNull(trail.predictedMove());

        trail.record(BoardKind.XIANGQI, pv("h2e2", "h9g7"));
        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void b5SameMoveCannotBeConsumedTwice() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));

        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull("已消费的 9,6 不再是队首", trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull(trail.predictedMove());
    }

    // —— C 到尾 ——

    @Test
    public void c1SingleMovePvHasNoFollowUp() {
        trail.record(BoardKind.GOMOKU, pv("9,6"));
        assertEquals("9,6", trail.predictedMove());

        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void c2AdvanceAfterEndStaysEmpty() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull(trail.advance(BoardKind.GOMOKU, "10,6"));

        assertNull(trail.advance(BoardKind.GOMOKU, "10,6"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void c3EmptyTrailPredictsNothing() {
        assertNull(trail.predictedMove());
        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));

        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        trail.clear();
        assertNull(trail.predictedMove());
        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));
    }

    // —— 坏 token：截断到第一个坏 token 之前 ——

    @Test
    public void d1PlaceholderTruncatesThePv() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "(none)", "0000"));
        assertEquals("9,6", trail.predictedMove());
        assertNull("占位之后没有可走的着法", trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void d2InvalidTokenMidwayIsNotSkipped() {
        // 中间的坏 token 不能丢掉了事：后面的 4,4 不得顶上来当第二手
        trail.record(BoardKind.GOMOKU, pv("9,6", "zz", "4,4"));
        assertEquals("9,6", trail.predictedMove());
        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));
        assertNull("4,4 在坏 token 之后，必须一起丢掉", trail.advance(BoardKind.GOMOKU, "4,4"));
        assertNull(trail.predictedMove());

        trail.record(BoardKind.GOMOKU, pv("3,3", "99,99", "4,4"));
        assertEquals("3,3", trail.predictedMove());
        assertNull(trail.advance(BoardKind.GOMOKU, "3,3"));

        trail.record(BoardKind.XIANGQI, pv("h2e2", "h2", "h9g7"));
        assertEquals("h2e2", trail.predictedMove());
        assertNull(trail.advance(BoardKind.XIANGQI, "h2e2"));
    }

    @Test
    public void d3LeadingBadTokenDropsTheWholePv() {
        trail.record(BoardKind.GOMOKU, pv("zz", "9,6"));
        assertNull("前导坏 token，整条无效", trail.predictedMove());
        assertNull(trail.advance(BoardKind.GOMOKU, "zz"));
        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));

        trail.record(BoardKind.GOMOKU, pv("", "9,6"));
        assertNull(trail.predictedMove());

        trail.record(BoardKind.XIANGQI, pv("h2e2x", "h2e2"));
        assertNull(trail.predictedMove());

        trail.record(BoardKind.GOMOKU, pv("(none)", "9,6"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void d4BareCoordinateAloneGivesNoFollowUp() {
        // Rapfi 落子行只有裸坐标、没有 PV：最多认定这一步
        trail.record(BoardKind.GOMOKU, pv("9,6"));
        assertEquals("9,6", trail.predictedMove());
        assertNull(trail.advance(BoardKind.GOMOKU, "9,6"));
    }

    @Test
    public void d5EmptyOrNullPvClearsPrediction() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        trail.record(BoardKind.GOMOKU, Collections.<String>emptyList());
        assertNull(trail.predictedMove());

        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6"));
        trail.record(BoardKind.GOMOKU, null);
        assertNull(trail.predictedMove());
    }

    @Test
    public void d6MalformedCoordinatesAreRejected() {
        // 五子棋：尾逗号是残缺输入
        assertNull(PvTrail.normalize(BoardKind.GOMOKU, "9,6,"));
        assertNull(PvTrail.normalize(BoardKind.GOMOKU, "9,6,7"));
        assertNull(PvTrail.normalize(BoardKind.GOMOKU, "9,,6"));
        assertNull(PvTrail.normalize(BoardKind.GOMOKU, ",9"));
        assertEquals("9,6", PvTrail.normalize(BoardKind.GOMOKU, "9,6"));

        trail.record(BoardKind.GOMOKU, pv("9,6,", "3,3"));
        assertNull(trail.predictedMove());

        // 象棋：起终点相同不是一个着法
        assertNull(PvTrail.normalize(BoardKind.XIANGQI, "h2h2"));
        assertNull(PvTrail.normalize(BoardKind.XIANGQI, "a0a0"));
        assertNull(PvTrail.normalize(BoardKind.XIANGQI, "z2e2"));
        assertNull(PvTrail.normalize(BoardKind.XIANGQI, "h2"));
        assertEquals("h2e2", PvTrail.normalize(BoardKind.XIANGQI, "h2e2"));
    }

    // —— 规范化与 UI → 协议编码 ——

    @Test
    public void e1CoordinatesAreNormalized() {
        trail.record(BoardKind.GOMOKU, pv(" 9 , 6 ", "10,6"));
        assertEquals("9,6", trail.predictedMove());
        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));

        trail.record(BoardKind.XIANGQI, pv("H2E2", "h9g7"));
        assertEquals("h2e2", trail.predictedMove());
        assertEquals("h9g7", trail.advance(BoardKind.XIANGQI, "h2e2"));
    }

    @Test
    public void e2UiMoveEncodesToProtocolString() {
        assertEquals("9,6", PvTrail.protocolMove(BoardKind.GOMOKU, 6, 9, 6, 9));
        assertEquals("0,0", PvTrail.protocolMove(BoardKind.GOMOKU, 0, 0, 0, 0));
        assertEquals("14,14", PvTrail.protocolMove(BoardKind.GOMOKU, 14, 14, 14, 14));

        assertEquals("h2e2", PvTrail.protocolMove(BoardKind.XIANGQI, 7, 7, 7, 4));
        assertEquals("h9h0", PvTrail.protocolMove(BoardKind.XIANGQI, 0, 7, 9, 7));

        assertNull(PvTrail.protocolMove(BoardKind.GOMOKU, 15, 0, 15, 0));
        assertNull(PvTrail.protocolMove(BoardKind.XIANGQI, 0, 9, 0, 9));
        assertNull("起终点相同", PvTrail.protocolMove(BoardKind.XIANGQI, 7, 7, 7, 7));
        assertNull(PvTrail.protocolMove(null, 0, 0, 0, 0));
    }

    @Test
    public void e3ProtocolMoveRoundTripsThroughNormalize() {
        String gomoku = PvTrail.protocolMove(BoardKind.GOMOKU, 6, 9, 6, 9);
        assertEquals(gomoku, PvTrail.normalize(BoardKind.GOMOKU, gomoku));

        String xiangqi = PvTrail.protocolMove(BoardKind.XIANGQI, 9, 0, 8, 0);
        assertEquals(xiangqi, PvTrail.normalize(BoardKind.XIANGQI, xiangqi));

        assertNull(PvTrail.normalize(BoardKind.GOMOKU, "(none)"));
        assertNull(PvTrail.normalize(BoardKind.GOMOKU, ""));
        assertNull(PvTrail.normalize(BoardKind.XIANGQI, "9,6"));
        assertNull(PvTrail.normalize(null, "9,6"));
    }

    // —— 只认当前 PV ——

    @Test
    public void f0RemainingMovesExposesTheTailWithoutMirroring() {
        assertTrue("没有变例时是空表", trail.remainingMoves().isEmpty());

        trail.record(BoardKind.GOMOKU, pv("9,6", "4,4", "3,3", "2,2"));
        assertEquals(pv("9,6", "4,4", "3,3", "2,2"), trail.remainingMoves());

        // 旧线走到 4,4：尾巴仍是 4,4/3,3/2,2
        assertEquals("4,4", trail.advance(BoardKind.GOMOKU, "9,6"));
        assertEquals(pv("4,4", "3,3", "2,2"), trail.remainingMoves());

        // 新根浅层只报 ["4,4"]（旧尾巴的严格前缀）：不重记，3,3 不能丢
        assertTrue(trail.remainingMoves().subList(0, 1).equals(pv("4,4")));
        assertEquals("3,3", trail.advance(BoardKind.GOMOKU, "4,4"));

        // 走到末尾/清空后都是空表
        assertEquals(pv("3,3", "2,2"), trail.remainingMoves());
        assertEquals("2,2", trail.advance(BoardKind.GOMOKU, "3,3"));
        assertEquals(pv("2,2"), trail.remainingMoves());
        assertNull(trail.advance(BoardKind.GOMOKU, "2,2"));
        assertTrue(trail.remainingMoves().isEmpty());
        trail.record(BoardKind.GOMOKU, pv("1,1", "0,0"));
        trail.clear();
        assertTrue(trail.remainingMoves().isEmpty());
    }

    @Test
    public void f0bDivergingShallowPvReplacesTheWholeLine() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "4,4", "3,3", "2,2"));
        assertEquals("4,4", trail.advance(BoardKind.GOMOKU, "9,6"));

        // 新 PV ["4,4","0,0"] 与旧尾巴第二着分歧：整条换新，绝不拼接出 3,3
        assertEquals("4,4", trail.remainingMoves().get(0));
        trail.record(BoardKind.GOMOKU, pv("4,4", "0,0"));
        assertEquals(pv("4,4", "0,0"), trail.remainingMoves());
        assertEquals("0,0", trail.advance(BoardKind.GOMOKU, "4,4"));
        assertNull("旧线的 3,3 不能残留", trail.advance(BoardKind.GOMOKU, "3,3"));
        assertNull(trail.predictedMove());
    }

    @Test
    public void f0cRemainingMovesIsReadOnly() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "4,4"));
        List<String> remaining = trail.remainingMoves();
        try {
            remaining.add("7,7");
            fail("remainingMoves 必须是只读的");
        } catch (UnsupportedOperationException expected) {
            // 只读快照
        }
        assertEquals("9,6", trail.predictedMove());
    }

    @Test
    public void f1RecordCopiesTheList() {
        List<String> source = pv("9,6", "10,6");
        trail.record(BoardKind.GOMOKU, source);

        source.clear();
        source.add("0,0");

        assertEquals("9,6", trail.predictedMove());
        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));
    }

    @Test
    public void f2NoStaleTrailFromPreviousSearch() {
        trail.record(BoardKind.GOMOKU, pv("9,6", "10,6", "11,6"));
        assertEquals("10,6", trail.advance(BoardKind.GOMOKU, "9,6"));

        // 新一轮只给两着：旧序列不得补出第三步
        trail.record(BoardKind.GOMOKU, pv("10,6", "11,6"));
        assertEquals("10,6", trail.predictedMove());
        assertEquals("11,6", trail.advance(BoardKind.GOMOKU, "10,6"));
        assertNull(trail.advance(BoardKind.GOMOKU, "11,6"));
        assertNull(trail.predictedMove());
    }
}