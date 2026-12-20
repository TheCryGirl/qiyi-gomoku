package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 连续分析（跟随）的界面行为：按 MainActivity 的真实调用顺序驱动
 * {@link FollowSession} / {@link FollowText}，再用源码接线检查兜住「只有手动那一轮能开启跟随」
 * 这类只能在 Activity 里体现的约束。
 *
 * <p>这些用例覆盖的核心是「走 A 立刻看到 B、走 B 即使中间搜索还没回来也要看到 C」，
 * 以及「预测不借用上一轮的深度评分」「偏离即清空」「同一局面重搜保留上一轮历史」。
 */
public class FollowUiTest {

    private static final BoardKind GM = BoardKind.GOMOKU;
    private static final BoardKind XQ = BoardKind.XIANGQI;

    /** 五子棋根局面的签名（内容无关，只要同/不同能区分开）。 */
    private static final String P0 = "b5,7;w4,7;turn=b";
    private static final String P1 = "b5,7;w4,7;b9,6;turn=w";
    private static final String P2 = "b5,7;w4,7;b9,6;w4,4;turn=b";

    private static List<String> pv(String... moves) {
        return Arrays.asList(moves);
    }

    private static PickText.Labeler labels(BoardKind kind) {
        return PickText.boardLabels(kind);
    }

    /** 造一个「候选 1 已经上报」的 SearchPick，模拟 MainActivity 里 pick 的状态。 */
    private static SearchPick pickWith(String move, int depth, List<String> pv) {
        SearchPick pick = new SearchPick();
        pick.merge(EngineResult.builder(1L)
                .multiPvIndex(1)
                .depth(depth)
                .principalVariation(pv)
                .build());
        return pick;
    }

    private static String title(FollowSession s, SearchPick pick, PickText.State state, BoardKind kind) {
        int rows = kind == BoardKind.GOMOKU ? 15 : 10;
        int cols = kind == BoardKind.GOMOKU ? 15 : 9;
        String text = FollowText.title(s, pick, state, kind, rows, cols, labels(kind));
        return text == null ? PickText.title(pick, kind, rows, cols, state, labels(kind)) : text;
    }

    private static String notes(FollowSession s, BoardKind kind) {
        int rows = kind == BoardKind.GOMOKU ? 15 : 10;
        int cols = kind == BoardKind.GOMOKU ? 15 : 9;
        return FollowText.notes(s, kind, rows, cols, labels(kind));
    }

    // —— 开启 / 结束 ——

    @Test
    public void manualRoundInRuleBasedStartsFollowing() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        assertTrue(s.active());
        assertNull("还没有任何一选：不能凭空给预测", s.prediction());
        assertTrue("跟随状态要能看出来", notes(s, GM).contains("跟随中"));
    }

    @Test
    public void manualRoundInFreeSetupDoesNotFollow() {
        FollowSession s = new FollowSession();
        s.startManual(P0, false);
        assertFalse("自由摆棋不开启跟随", s.active());
        assertFalse("自由摆棋里落子不自动续算", s.onLegalMove(GM, "9,6", P1));
        assertNull(s.prediction());
    }

    @Test
    public void stopEndsFollowingAndClearsPrediction() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        s.onLegalMove(GM, "9,6", P1);
        assertEquals("4,4", s.prediction());

        s.stop();
        assertFalse(s.active());
        assertNull("停止后不再显示预测", s.prediction());
        assertFalse("停止后落子不再自动分析", s.onLegalMove(GM, "4,4", P2));
    }

    // —— 主线：走 A 立刻显示 B，走 B 立刻显示 C ——

    @Test
    public void playingFirstPickShowsNextMoveAtOnce() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4", "3,3"));
        assertNull("本轮一选已在：预测不与一选同时当主角", s.prediction());

        assertTrue("跟随中落子必须自动续算", s.onLegalMove(GM, "9,6", P1));
        assertEquals("走完 A 立刻给出 B", "4,4", s.prediction());

        assertTrue(s.onLegalMove(GM, "4,4", P2));
        assertEquals("中间那一轮还没返回也要给出 C", "3,3", s.prediction());
    }

    @Test
    public void predictionTitleAndArrowMarkerAreDistinctFromFirstPick() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        s.onLegalMove(GM, "9,6", P1);

        String title = title(s, new SearchPick(), PickText.State.PROGRESS, GM);
        assertTrue("标题要写明这是上轮预测：" + title, title.startsWith(FollowText.PREDICTION_LABEL));
        assertTrue("标题写出预测的落点（4,4 → E5）：" + title, title.contains("E5"));
        assertFalse("预测不能顶着本轮首选的记号：" + title, title.contains("首选"));
        assertEquals("棋盘标记文字固定为「上轮预测」", "上轮预测", FollowText.PREDICTION_LABEL);
    }

    @Test
    public void predictionNeverBorrowsDepthOrScore() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        s.onLegalMove(GM, "9,6", P1);

        String first = notes(s, GM).split("\n")[0];
        assertTrue(first.contains(FollowText.PREDICTION_LABEL));
        assertTrue("必须说清预测不带深度评分：" + first, first.contains("没有深度"));
        assertFalse("预测行不许出现上一轮的深度：" + first, first.contains("18"));
        String title = title(s, new SearchPick(), PickText.State.PROGRESS, GM);
        assertFalse("标题也不许把上一轮深度贴给预测：" + title, title.contains("18"));
    }

    @Test
    public void firstPickFromNewRoundReplacesPrediction() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        s.onLegalMove(GM, "9,6", P1);
        assertEquals("4,4", s.prediction());

        // 新根面的候选 1 到达：它替换预测
        SearchPick pick = pickWith("4,4", 6, pv("4,4", "2,2"));
        s.noteFirstPick(GM, pick.firstMove(), pick.firstDepth(), pick.candidate(1).principalVariation());
        assertNull("本轮一选到达后不再显示上轮预测", s.prediction());
        // 本轮一选到达后标题回到 PickText 的口径（「首选 …」），不再是「上轮预测」
        String title = title(s, pick, PickText.State.PROGRESS, GM);
        assertTrue("本轮结果要顶掉预测的标题：" + title, title.startsWith("首选"));
        assertFalse(title.contains(FollowText.PREDICTION_LABEL));
    }

    @Test
    public void candidateTwoNeverReplacesPrediction() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        s.onLegalMove(GM, "9,6", P1);
        assertEquals("4,4", s.prediction());

        // MainActivity 的接法：只喂 pick.firstMove()。候选 2 先到 → firstMove() 仍是 null
        SearchPick pick = new SearchPick();
        pick.merge(EngineResult.builder(1L).multiPvIndex(2).depth(9)
                .principalVariation(pv("7,7", "8,8")).build());
        s.noteFirstPick(GM, pick.firstMove(), pick.firstDepth(),
                pick.candidate(1) == null ? null : pick.candidate(1).principalVariation());
        assertEquals("候选 2 不许冒充一选去替换预测", "4,4", s.prediction());
    }

    @Test
    public void deviatingMoveClearsPredictionButKeepsFollowing() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        assertTrue("偏离同样要自动分析新盘面", s.onLegalMove(GM, "0,0", P1));
        assertNull("偏离就清掉预测", s.prediction());
        assertTrue("清预测不等于停止跟随", s.active());
    }

    // —— 浅层新 PV 与旧线尾巴 ——

    @Test
    public void shallowNewPvKeepsLongerOldTail() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 20, pv("9,6", "4,4", "3,3", "2,2"));
        s.onLegalMove(GM, "9,6", P1);
        assertEquals("4,4", s.prediction());

        // 新根很快只报出浅层 PV [B]：它只是旧线的严格前缀
        s.noteFirstPick(GM, "4,4", 1, pv("4,4"));
        assertTrue(s.onLegalMove(GM, "4,4", P2));
        assertEquals("旧线更长的尾巴不能被浅层 PV 吃掉", "3,3", s.prediction());
    }

    @Test
    public void divergingNewPvReplacesOldTailInsteadOfSplicing() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 20, pv("9,6", "4,4", "3,3"));
        s.onLegalMove(GM, "9,6", P1);

        // 新 PV 在第二着就与旧线分歧：整体换成新线，绝不拼接
        s.noteFirstPick(GM, "4,4", 12, pv("4,4", "0,0"));
        assertTrue(s.onLegalMove(GM, "4,4", P2));
        assertEquals("有分歧就用新线", "0,0", s.prediction());
    }

    // —— 同一局面重搜的历史结果 ——

    @Test
    public void samePositionResearchKeepsPreviousPickAndDepth() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));

        // 同一局面再点一次「分析」：pick 被 reset，但历史必须留下
        s.startManual(P0, true);
        assertFalse(s.hasRoundFirstMove());
        assertEquals("9,6", s.previousFirstMove());
        assertEquals(18, s.previousDepth());

        String title = title(s, new SearchPick(), PickText.State.PROGRESS, GM);
        assertTrue("标题要标明这是上一轮：" + title, title.contains("上一轮首选"));
        assertTrue("已完成深度要一起留下：" + title, title.contains("深度 18"));
        assertTrue(notes(s, GM).contains("上一轮（同一局面）"));

        // 重搜期间走出上一轮的那一着：变例照常前进给出下一步，不会因为重搜丢掉续着
        assertTrue(s.onLegalMove(GM, "9,6", P1));
        assertEquals("4,4", s.prediction());

        // 本轮一选到达后，历史行让位给本轮结果
        SearchPick pick = pickWith("4,4", 3, pv("4,4"));
        s.noteFirstPick(GM, pick.firstMove(), pick.firstDepth(), pick.candidate(1).principalVariation());
        assertFalse("本轮已有结果后不再重复上一轮", notes(s, GM).contains("上一轮（同一局面）"));
    }

    @Test
    public void failedRoundOrNoLegalMoveDropsPredictionAndHistory() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4", "3,3"));
        s.onLegalMove(GM, "9,6", P1);
        assertEquals("4,4", s.prediction());

        // 搜索失败 / 引擎说没有合法着法：跟随结束，失败的 PV 一个 token 都不留
        s.abort();
        assertFalse(s.active());
        assertNull("失败后不能再显示预测", s.prediction());
        assertNull("失败后不留上一轮历史", s.previousFirstMove());
        assertEquals(EngineResult.UNKNOWN, s.previousDepth());
        assertFalse("失败后落子不再自动续算", s.onLegalMove(GM, "4,4", P2));
        assertNull("旧 PV 不能复活", s.prediction());
    }

    @Test
    public void differentPositionDropsPreviousHistory() {
        FollowSession s = new FollowSession();
        s.startManual(P0, true);
        s.noteFirstPick(GM, "9,6", 18, pv("9,6", "4,4"));
        s.onLegalMove(GM, "9,6", P1);
        s.beginAutoRound(P1);
        assertNull("局面变了，上一轮历史必须丢掉", s.previousFirstMove());
        assertEquals(EngineResult.UNKNOWN, s.previousDepth());
    }

    // —— 象棋：协议串与起终点 ——

    @Test
    public void xiangqiMoveIsEncodedAsProtocolFromTo() {
        FollowSession s = new FollowSession();
        s.startManual("fen0", true);
        s.noteFirstPick(XQ, "h2e2", 12, pv("h2e2", "b9c7"));
        String actual = PvTrail.protocolMove(XQ, 7, 7, 7, 4);
        assertEquals("h2e2", actual);
        assertTrue(s.onLegalMove(XQ, actual, "fen1"));
        assertEquals("b9c7", s.prediction());
        assertTrue(title(s, new SearchPick(), PickText.State.PROGRESS, XQ)
                .startsWith(FollowText.PREDICTION_LABEL));
    }

    // —— 源码接线：只能在 Activity 里体现的约束 ——

    @Test
    public void mainActivityWiresFollowUi() throws IOException {
        String src = mainActivitySource();

        assertTrue("结果区标题行要有「停止跟随」入口", src.contains("\"停止跟随\""));
        assertTrue("落子核对后推进预测", src.contains("follow.onLegalMove("));
        assertTrue("落子后要自动分析新盘面", src.contains("startSearch(false)"));
        assertTrue("预测箭头用独立标记", src.contains("FollowText.PREDICTION_LABEL"));
        assertTrue("预测箭头颜色与一选不同", src.contains("COLOR_PREDICTION"));
        assertEquals("只有手动开始的那一轮能开启跟随", 1, occurrences(src, "follow.startManual("));
        assertTrue("搜索已结束但仍在跟随时，切后台也要刷新结果区",
                methodBody(src, "protected void onPause()").contains("runningSearch != null || follow.active()"));
        String stop = methodBody(src, "private void onStopSearch()");
        assertTrue("先撤销跟随再重新渲染", stop.contains("follow.stop()")
                && stop.indexOf("follow.stop()") < stop.indexOf("renderCandidates()"));
        assertTrue("切后台要真的停掉在跑的搜索",
                methodBody(src, "protected void onPause()").contains("onStopSearch()"));
        assertTrue("退到后台要释放常驻引擎",
                methodBody(src, "protected void onStop()").contains("shutdownEngine(BoardKind.XIANGQI)")
                        && methodBody(src, "protected void onStop()").contains("shutdownEngine(BoardKind.GOMOKU)"));
        assertTrue("切棋种要在改 currentKind 之前放掉旧引擎",
                src.indexOf("shutdownEngine(currentKind)") < src.indexOf("currentKind = kind;"));
        assertTrue("销毁要撤销跟随", methodBody(src, "protected void onDestroy()").contains("follow.stop()"));
        assertTrue("只有序号 1 的上报能替换预测",
                src.contains("follow.noteFirstPick(currentKind, pick.firstMove()"));
        assertTrue("搜索失败时丢弃预测和历史", src.contains("if (failed) {")
                && src.substring(src.indexOf("if (failed) {"), src.indexOf("if (result != null) {", src.indexOf("if (failed) {"))).contains("follow.abort()"));
        assertTrue("自动续算预检失败要丢掉历史", methodBody(src,"private void showFollowStopped(").contains("follow.abort()"));
        assertTrue("「无合法着法」那一支本身就要 abort",
                methodBody(src, "if (pick.finalWasNoLegalMove())").contains("follow.abort()"));
    }

    private static int occurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    /** 取某个方法签名之后的一小段源码，用来检查这段逻辑里是否调用了某方法。 */
    private static String methodBody(String src, String signature) {
        int at = src.indexOf(signature);
        assertTrue("源码里找不到 " + signature, at >= 0);
        int end = Math.min(src.length(), at + 900);
        return src.substring(at, end);
    }

    private static String mainActivitySource() throws IOException {
        String root = System.getProperty("qiyi.project.root");
        File dir = (root == null || root.isEmpty())
                ? new File(System.getProperty("user.dir", ".")).getAbsoluteFile()
                : new File(root).getAbsoluteFile();
        File source = new File(dir, "app/src/main/java/com/qiyi/board/MainActivity.java");
        if (!source.isFile()) {
            throw new IllegalStateException("找不到 MainActivity.java：" + source);
        }
        return new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
    }
}
