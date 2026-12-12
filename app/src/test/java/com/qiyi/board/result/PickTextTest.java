package com.qiyi.board.result;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/**
 * 结果文字与箭头的回归。
 *
 * <p>约定：
 * <ul>
 *   <li>着法一律换成棋盘坐标（五子棋 {@code D8}、象棋 {@code (7,8)→(7,5)}），并附引擎原文；</li>
 *   <li>进度阶段显示候选 1 的「已搜深度」，没有候选 1 就写「暂无首选」，不给候选 2 贴首选标签；</li>
 *   <li>结束阶段以结束行为准；最终着法与 PV 首着不同时，不给它贴上一次 PV 的深度与分值；</li>
 *   <li>箭头列表第一项永远等于头行那一步，坐标对不上棋盘时既不画箭头、文字也写明。</li>
 * </ul>
 */
public class PickTextTest {

    private static final int GOMOKU_ROWS = 15;
    private static final int GOMOKU_COLS = 15;
    private static final int XIANGQI_ROWS = 10;
    private static final int XIANGQI_COLS = 9;

    private SearchPick pick;

    @Test public void noMoveFinalClearsAllPreviousCandidateRowsAndMarkers() {
        pick.merge(info(1, 10, 20, "7,7"));
        pick.merge(info(2, 10, 20, "1,2", "2,2"));
        pick.merge(bareFinal("(none)"));
        pick.markFinished();
        assertTrue(pick.finalWasNoLegalMove());
        assertFalse(panel(PickText.State.FINISHED).contains("候选 2"));
        assertTrue(PickText.arrows(pick, PickText.State.FINISHED, BoardKind.GOMOKU, 15, 15).isEmpty());
        assertTrue(PickText.reviewRows(pick, 15, 15, null).isEmpty());
    }

    @Test public void reviewRanksRealCandidatesWithoutInventingMissingRates() {
        pick.merge(info(2, 10, 20, "1,2", "2,2"));
        assertEquals("2   B3  C3", PickText.reviewRows(pick, 15, 15, null));
        pick.merge(EngineResult.builder(3L).multiPvIndex(1).winRate(.523)
                .principalVariation(Arrays.asList("7,7", "3,4")).build());
        pick.merge(info(3, 10, 20, "4,2"));
        pick.merge(info(4, 10, 20, "5,2"));
        String rows = PickText.reviewRows(pick, 15, 15, null);
        assertTrue(rows, rows.startsWith("1   H8  D5"));
        assertTrue(rows.contains("52.3%"));
        assertEquals(3, rows.split("\n").length);
        assertTrue(panel(PickText.State.PROGRESS).contains("候选 4"));
        pick.merge(bareFinal("0,0"));
        pick.markFinished();
        assertFalse(PickText.reviewRows(pick, 15, 15, null).contains("52.3%"));
    }

    @Before
    public void setUp() {
        pick = new SearchPick();
    }

    private static EngineResult info(int index, int depth, int cp, String... pv) {
        return EngineResult.builder(3L)
                .multiPvIndex(index)
                .depth(depth)
                .selDepth(depth + 2)
                .score(cp, EngineResult.ScoreKind.PIKAFISH_CP)
                .nodes(1_000L * depth)
                .timeMillis(100L * depth)
                .principalVariation(Arrays.asList(pv))
                .build();
    }

    /** Pikafish 的 bestmove 行：深度/分值/PV 来自首选 info，着法来自本行。 */
    private static EngineResult bestmove(int depth, int cp, String move, String... pv) {
        return EngineResult.builder(3L)
                .multiPvIndex(1)
                .depth(depth)
                .selDepth(depth + 2)
                .score(cp, EngineResult.ScoreKind.PIKAFISH_CP)
                .principalVariation(Arrays.asList(pv))
                .finalResult(true)
                .bestMove(move)
                .build();
    }

    private static EngineResult bareFinal(String move) {
        return EngineResult.builder(3L).finalResult(true).bestMove(move).build();
    }

    private String panel(PickText.State state) {
        return PickText.panel(pick, BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS, state,
                PickText.boardLabels(BoardKind.GOMOKU));
    }

    private String title(PickText.State state) {
        return PickText.title(pick, BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS, state,
                PickText.boardLabels(BoardKind.GOMOKU));
    }

    /** Rapfi 的胜率只在引擎真的上报时显示，并标成百分数。 */
    @Test
    public void progressShowsEngineWinRateWhenReported() {
        pick.merge(EngineResult.builder(3L)
                .multiPvIndex(1)
                .depth(18)
                .selDepth(20)
                .score(120, EngineResult.ScoreKind.RAPFI_EVAL)
                .winRate(0.523)
                .principalVariation(Arrays.asList("3,7"))
                .build());
        String head = panel(PickText.State.PROGRESS).split("\n")[0];
        assertTrue(head, head.contains("当前行棋方 52.3%") && head.contains("对方 47.7%") && !head.contains("换手"));
    }

    /** 进度：人类可读坐标 + 已搜深度，两者都来自候选 1。 */
    @Test
    public void progressShowsBoardCoordinateAndSearchedDepth() {
        pick.merge(info(1, 18, 35, "3,7", "4,8"));

        String head = panel(PickText.State.PROGRESS).split("\n")[0];
        assertEquals("建议走 D8", head);
        assertEquals("首选 D8 ｜ 深度 18/20", title(PickText.State.PROGRESS));
    }

    /** 象棋：UCI 着法换成棋盘上标注的 (行,列)。 */
    @Test
    public void xiangqiMoveBecomesBoardLabels() {
        pick.merge(info(1, 18, 35, "h2e2"));

        String head = PickText.panel(pick, BoardKind.XIANGQI, XIANGQI_ROWS, XIANGQI_COLS,
                PickText.State.PROGRESS, PickText.boardLabels(BoardKind.XIANGQI)).split("\n")[0];
        assertEquals("建议走 (7,8)→(7,5)", head);
    }

    /** 只有候选 2 时：文字写「暂无首选」，箭头里一个红箭头都没有。 */
    @Test
    public void candidateTwoNeverLooksLikeFirstChoice() {
        pick.merge(info(2, 16, 20, "3,7"));

        String body = panel(PickText.State.PROGRESS);
        assertTrue(body, body.startsWith("正在想"));
        assertFalse("候选 2 不能写成建议", body.contains("建议走"));
        assertEquals("分析中 ｜ 暂无首选", title(PickText.State.PROGRESS));

        List<PickText.ArrowMove> arrows = PickText.arrows(pick, PickText.State.PROGRESS,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS);
        assertEquals(1, arrows.size());
        assertFalse("候选 2 的箭头不能是首选色", arrows.get(0).primary());
        assertEquals(2, arrows.get(0).index());
    }

    /** 箭头第一项与头行写着的那一步必须完全一致。 */
    @Test
    public void primaryArrowMatchesHeadLine() {
        pick.merge(info(2, 17, 10, "5,5"));
        pick.merge(info(1, 18, 35, "3,7", "4,8"));

        String head = panel(PickText.State.PROGRESS).split("\n")[0];
        List<PickText.ArrowMove> arrows = PickText.arrows(pick, PickText.State.PROGRESS,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS);

        assertEquals("3,7", PickText.primaryMove(pick, PickText.State.PROGRESS));
        assertEquals("3,7", arrows.get(0).move());
        assertTrue(head, head.startsWith("建议走 D8"));
        // 候选 2 跟在后面，灰色
        assertEquals("5,5", arrows.get(1).move());
        assertFalse(arrows.get(1).primary());
        // 落点 (列 3, 行 7) → 画在 (行 7, 列 3)，箭头尾是相邻点 (行 7, 列 2)
        assertArrayEquals(new int[]{7, 2, 7, 3},
                PickText.parse(BoardKind.GOMOKU, "3,7", GOMOKU_ROWS, GOMOKU_COLS));
    }

    /** 结束时以 bestmove 为准，且箭头指向它。 */
    @Test
    public void finishedUsesBestMove() {
        pick.merge(info(1, 18, 35, "5,9", "6,9"));
        pick.merge(bestmove(18, 35, "5,9", "5,9", "6,9"));
        pick.markFinished();

        String head = panel(PickText.State.FINISHED).split("\n")[0];
        assertEquals("最终 F10（引擎 5,9） ｜ 深度 18/20 ｜ 分值 35 cp（行棋方视角）", head);
        assertEquals("最终 F10 ｜ 深度 18/20", title(PickText.State.FINISHED));

        List<PickText.ArrowMove> arrows = PickText.arrows(pick, PickText.State.FINISHED,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS);
        assertEquals("5,9", arrows.get(0).move());
        assertTrue(arrows.get(0).primary());
    }

    /** 最终着法与 PV 首着不同：不能给它贴上一次 PV 的深度/评分。 */
    @Test
    public void finalMoveDifferentFromPvGetsNoBorrowedNumbers() {
        pick.merge(info(1, 18, 35, "3,7", "4,8"));
        pick.merge(bestmove(18, 35, "5,9", "3,7", "4,8"));
        pick.markFinished();

        String head = panel(PickText.State.FINISHED).split("\n")[0];
        assertEquals("最终 F10（引擎 5,9） ｜ 来源 bestmove ｜ 与此前 PV 首着 D8（引擎 3,7） 不同："
                + "上一次 PV 的深度 18/20 与分值 35 cp（行棋方视角） 不适用于这个着法", head);
        // 标题里绝不出现深度：没核对该着法就不给数字
        assertEquals("最终 F10 ｜ 与前 PV 不同", title(PickText.State.FINISHED));
        // 候选 1 那一行明确写成「上一次 PV」，不冒充最终着法
        assertFalse("首选明细不再展开到面板",
                panel(PickText.State.FINISHED).contains("候选 1"));
    }

    /** 结束行只给裸坐标、又没有 PV：直说没有深度与分值。 */
    @Test
    public void bareFinalWithoutPvSaysSo() {
        pick.merge(bareFinal("3,7"));
        pick.markFinished();

        assertEquals("最终 D8（引擎 3,7） ｜ 引擎只给了裸坐标，没有深度、分值与 PV",
                panel(PickText.State.FINISHED).split("\n")[0]);
        assertEquals("最终 D8", title(PickText.State.FINISHED));
    }

    /** 裸坐标结束行与 PV 首着同一步：数字可以沿用，但要说清来源。 */
    @Test
    public void bareFinalMatchingPvKeepsNumbersWithSourceNote() {
        pick.merge(EngineResult.builder(3L)
                .multiPvIndex(1)
                .depth(20)
                .score(120, EngineResult.ScoreKind.RAPFI_EVAL)
                .principalVariation(java.util.Collections.singletonList("3,7"))
                .build());
        pick.merge(bareFinal("3,7"));
        pick.markFinished();

        assertEquals("最终 D8（引擎 3,7） ｜ 深度 20 ｜ 分值 评估 120 "
                + "｜ 结束行只给裸坐标，数字取自此前同一着法的候选 1 上报",
                panel(PickText.State.FINISHED).split("\n")[0]);
    }

    /** 停止：明确说结果可能不完整，并保留停止前的首选。 */
    @Test
    public void stoppedSaysIncomplete() {
        pick.merge(info(1, 18, 35, "3,7"));

        assertEquals("已停止（结果可能不完整） ｜ 停止前首选 D8（引擎 3,7） ｜ 已搜深度 18/20",
                panel(PickText.State.STOPPED).split("\n")[0]);
        assertEquals("已停止 ｜ 此前首选 D8", title(PickText.State.STOPPED));
    }

    /** 坐标对不上棋盘：文字写明，箭头也不画（两边一致）。 */
    @Test
    public void outOfBoardMoveIsReportedAndNotDrawn() {
        pick.merge(info(1, 12, 5, "20,20"));

        assertNull(PickText.parse(BoardKind.GOMOKU, "20,20", GOMOKU_ROWS, GOMOKU_COLS));
        assertEquals("这步下不到棋盘上", panel(PickText.State.PROGRESS).split("\n")[0]);
        assertTrue(PickText.arrows(pick, PickText.State.PROGRESS,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS).isEmpty());
    }

    /** 结束行说「没有合法着法」(none)/0000：不能当成落点画在棋盘上。 */
    @Test
    public void noLegalMoveTokenIsNotACoordinate() {
        pick.merge(bareFinal("(none)"));
        pick.markFinished();

        assertFalse(pick.hasFinalMove());
        assertTrue(pick.finalWasNoLegalMove());
        assertEquals("最终：引擎没有给出合法着法（结束行为 (none)），也没有深度、分值与 PV",
                panel(PickText.State.FINISHED).split("\n")[0]);
        assertEquals("最终 ｜ 无合法着法", title(PickText.State.FINISHED));
        assertTrue(PickText.arrows(pick, PickText.State.FINISHED,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS).isEmpty());

        SearchPick other = new SearchPick();
        other.merge(bareFinal("0000"));
        other.markFinished();
        assertTrue(other.finalWasNoLegalMove());
        assertFalse(other.hasFinalMove());
    }

    /** 最终着法恰好是此前的候选 2：同一坐标只留首选那条，不能先红再灰把它盖掉。 */
    @Test
    public void finalMatchingCandidateTwoDoesNotOverlayPrimary() {
        pick.merge(info(1, 18, 35, "3,7"));
        pick.merge(info(2, 18, 20, "5,5"));
        pick.merge(bestmove(18, 35, "5,5", "3,7"));
        pick.markFinished();

        assertEquals("5,5", PickText.primaryMove(pick, PickText.State.FINISHED));
        List<PickText.ArrowMove> arrows = PickText.arrows(pick, PickText.State.FINISHED,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS);
        assertEquals("同一坐标只能有一条箭头", 1, arrows.size());
        assertTrue(arrows.get(0).primary());
        assertEquals("5,5", arrows.get(0).move());
        // 象棋同理：同起终点不重复
        SearchPick xq = new SearchPick();
        xq.merge(info(1, 18, 30, "h2e2"));
        xq.merge(info(2, 18, 25, "h2e2"));
        assertEquals(1, PickText.arrows(xq, PickText.State.PROGRESS,
                BoardKind.XIANGQI, XIANGQI_ROWS, XIANGQI_COLS).size());
    }

    /** 一次结果都没有时按停止：面板要能说明「还没有首选」。 */
    @Test
    public void stoppedWithNoResultStillExplains() {
        assertTrue(pick.isEmpty());

        assertEquals("已停止（结果可能不完整） ｜ 还没有首选",
                panel(PickText.State.STOPPED).split("\n")[0]);
        assertEquals("已停止 ｜ 尚无首选", title(PickText.State.STOPPED));
        assertTrue(PickText.arrows(pick, PickText.State.STOPPED,
                BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS).isEmpty());
        // 结束但一条结果都没有
        assertEquals("未收到最终着法（引擎没有给出可用的结束行）",
                panel(PickText.State.FINISHED).split("\n")[0]);
        assertEquals("分析结束 ｜ 无最终着法", title(PickText.State.FINISHED));
    }

    /** 坐标文字可插拔：界面把 BoardView 的标注传进来，翻转后自动跟着变。 */
    @Test
    public void customLabelerIsUsed() {
        pick.merge(info(1, 18, 35, "3,7"));

        String head = PickText.panel(pick, BoardKind.GOMOKU, GOMOKU_ROWS, GOMOKU_COLS,
                PickText.State.PROGRESS, (row, col) -> "行" + (row + 1) + "列" + (col + 1))
                .split("\n")[0];
        assertEquals("建议走 行8列4", head);
    }

    /** 候选明细沿用原版写法：深度/分值/节点/耗时/着法 + PV。 */
    @Test
    public void candidateDetailsKeepOriginalFields() {
        pick.merge(info(1, 18, 35, "3,7", "4,8"));

        String body = panel(PickText.State.PROGRESS);
        assertEquals("建议走 D8", body);
        assertFalse("深度、分值和量纲不再写在面板上",
                body.contains("深度") || body.contains("分值") || body.contains("量纲"));
    }
}