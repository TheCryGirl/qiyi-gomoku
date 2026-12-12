package com.qiyi.board.result;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.engine.EngineResult;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/**
 * 候选聚合与首选判定的回归。
 *
 * <p>核心约定：
 * <ul>
 *   <li>首选只认 multiPv 序号 1；候选 2 起先到也不能当一选（{@link SearchPick#firstMove()} 为 {@code null}）；</li>
 *   <li>同一序号同深度重新上报时后者覆盖前者，深度未知的行不顶掉更深的候选；</li>
 *   <li>结束行是独立的最终着法，不参与候选聚合 —— 它不会给候选 1 换上新深度/分值；</li>
 *   <li>最终着法与候选 1 的 PV 首着一致才算 {@link SearchPick#finalMatchesPvFirst()}。</li>
 * </ul>
 */
public class SearchPickTest {

    private SearchPick pick;

    @Before
    public void setUp() {
        pick = new SearchPick();
    }

    /** Pikafish 的一条 info 行。 */
    private static EngineResult info(int index, int depth, int cp, String... pv) {
        return EngineResult.builder(7L)
                .multiPvIndex(index)
                .depth(depth)
                .selDepth(depth + 2)
                .score(cp, EngineResult.ScoreKind.PIKAFISH_CP)
                .nodes(1_000L * depth)
                .timeMillis(100L * depth)
                .principalVariation(Arrays.asList(pv))
                .rawLine("info depth " + depth + " multipv " + index)
                .build();
    }

    /** Pikafish 的 bestmove 行：着法来自本行，深度/分值/PV 是复制首选 info 的。 */
    private static EngineResult bestmove(int depth, int cp, String move, String... pv) {
        return EngineResult.builder(7L)
                .multiPvIndex(1)
                .depth(depth)
                .selDepth(depth + 2)
                .score(cp, EngineResult.ScoreKind.PIKAFISH_CP)
                .principalVariation(Arrays.asList(pv))
                .finalResult(true)
                .bestMove(move)
                .rawLine("bestmove " + move)
                .build();
    }

    /** Rapfi 的落子行：裸坐标，没有任何数字。 */
    private static EngineResult bareFinal(String move) {
        return EngineResult.builder(7L)
                .finalResult(true)
                .bestMove(move)
                .rawLine(move)
                .build();
    }

    /** 进度阶段候选 2 先到：首选必须仍为空，不能拿候选 2 顶上。 */
    @Test
    public void candidateTwoAloneIsNotFirstChoice() {
        pick.merge(info(2, 16, 20, "3,7", "4,8"));

        assertNull("候选 2 先到时还没有首选", pick.firstMove());
        assertEquals(SearchPick.MoveSource.NONE, pick.firstMoveSource());
        assertEquals("3,7", pick.moveOf(2));
        assertEquals(1, pick.candidateCount());
    }

    /** 候选乱序到达：首选只跟索引 1 走。 */
    @Test
    public void outOfOrderCandidatesKeepIndexOneAsFirstChoice() {
        pick.merge(info(3, 18, 5, "7,7"));
        pick.merge(info(2, 18, 15, "5,5"));
        assertNull(pick.firstMove());

        pick.merge(info(1, 18, 35, "3,7", "4,8"));
        assertEquals("3,7", pick.firstMove());
        assertEquals(SearchPick.MoveSource.PV_FIRST, pick.firstMoveSource());

        // 更晚到的候选 2 深度更深，也不能改首选
        pick.merge(info(2, 19, 15, "5,5"));
        assertEquals("3,7", pick.firstMove());
        assertEquals("5,5", pick.moveOf(2));
        assertEquals(Arrays.asList(1, 2, 3), pick.indices());
    }

    /** 同深度重新上报：后到的覆盖先到的（分值是实时修正的）。 */
    @Test
    public void sameDepthUpdateReplacesEarlierValue() {
        pick.merge(info(1, 18, 30, "3,7"));
        pick.merge(info(1, 18, 45, "3,7", "4,8"));

        assertEquals(45, pick.candidate(1).scoreValue());
        assertEquals(2, pick.candidate(1).principalVariation().size());

        // 更浅的行不覆盖
        pick.merge(info(1, 17, 10, "9,9"));
        assertEquals(18, pick.candidate(1).depth());
        assertEquals(45, pick.candidate(1).scoreValue());
    }

    /** 裸坐标行只贡献着法，不抹掉已经拿到的深度与分值。 */
    @Test
    public void bareLineKeepsDepthAndScore() {
        pick.merge(info(1, 18, 35, "3,7"));
        pick.merge(EngineResult.builder(7L).multiPvIndex(1).bestMove("9,9").build());

        assertEquals("9,9", pick.moveOf(1));
        assertEquals(18, pick.candidate(1).depth());
        assertEquals(35, pick.candidate(1).scoreValue());
    }

    /** 未给序号的结果落到槽位 1。 */
    @Test
    public void unknownIndexFallsBackToSlotOne() {
        pick.merge(info(EngineResult.UNKNOWN, 12, 8, "6,6"));

        assertEquals("6,6", pick.firstMove());
        assertEquals(1, pick.indices().size());
        assertEquals(Integer.valueOf(1), pick.indices().get(0));
    }

    /** 结束行的着法与 PV 首着一致：可以用来给最终着法标注深度/分值。 */
    @Test
    public void finalMatchingPvIsConsistent() {
        pick.merge(info(1, 18, 35, "3,7", "4,8"));
        pick.merge(bestmove(18, 35, "3,7", "3,7", "4,8"));

        assertEquals("3,7", pick.finalMove());
        assertTrue(pick.finalMatchesPvFirst());
        assertFalse(pick.finalIsBare());
        assertEquals(18, pick.finalDepth());
        assertEquals("35 cp（行棋方视角）", pick.finalScoreText());
    }

    /** 结束行换成另一步：PV 的深度/分值不属于它，一致性必须为假。 */
    @Test
    public void finalDifferentFromPvIsNotConsistent() {
        pick.merge(info(1, 18, 35, "3,7", "4,8"));
        pick.merge(bestmove(18, 35, "5,9", "3,7", "4,8"));

        assertEquals("5,9", pick.finalMove());
        assertFalse("最终着法与 PV 首着不同，不能算一致", pick.finalMatchesPvFirst());
        // 结束行不参与聚合：候选 1 仍是那条 depth 18 的 info，没有被换上新着法
        assertEquals(18, pick.candidate(1).depth());
        assertEquals("3,7", pick.firstPvMove());
    }

    /** Rapfi 的裸坐标结束行：最终着法拿到了，但它自己什么数字都没有。 */
    @Test
    public void bareFinalCarriesNoNumbers() {
        pick.merge(EngineResult.builder(7L)
                .multiPvIndex(1)
                .depth(20)
                .score(120, EngineResult.ScoreKind.RAPFI_EVAL)
                .principalVariation(Collections.singletonList("3,7"))
                .build());
        pick.merge(bareFinal("3,7"));

        assertTrue(pick.finalIsBare());
        assertTrue(pick.finalMatchesPvFirst());
        // 裸结束行自己也带不出深度：数字只能来自此前同一着法的候选 1
        assertEquals(20, pick.finalDepth());
        assertEquals("评估 120", pick.finalScoreText());
    }

    /** 结束行标记「没有合法着法」：不当坐标，原文保留，候选 1 的数据不受影响。 */
    @Test
    public void noLegalMoveFinalKeepsRawButNoMove() {
        pick.merge(info(1, 18, 35, "3,7"));
        pick.merge(bareFinal("(none)"));

        assertTrue(pick.finalWasNoLegalMove());
        assertFalse(pick.hasFinalMove());
        assertNull(pick.finalMove());
        assertEquals("(none)", pick.finalRawMove());
        assertFalse(pick.finalMatchesPvFirst());
        assertEquals("3,7", pick.firstMove());
    }

    /** 空槽位：什么也没有时不算「有首选」，也不算「有最终着法」。 */
    @Test
    public void emptyPickHasNothing() {
        assertTrue(pick.isEmpty());
        assertNull(pick.firstMove());
        assertNull(pick.finalMove());
        assertFalse(pick.finalMatchesPvFirst());
        assertFalse(pick.hasFinalMove());
    }

    /** reset 清干净，避免把上一局的候选带到新局面。 */
    @Test
    public void resetClearsEverything() {
        pick.merge(info(1, 18, 35, "3,7"));
        pick.merge(bestmove(18, 35, "3,7", "3,7"));
        pick.markFinished();

        pick.reset();
        assertTrue(pick.isEmpty());
        assertNull(pick.firstMove());
        assertNull(pick.finalMove());
        assertFalse(pick.finished());
    }
}