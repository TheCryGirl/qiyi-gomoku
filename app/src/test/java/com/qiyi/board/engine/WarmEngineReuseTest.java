package com.qiyi.board.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.model.Board;
import com.qiyi.board.model.Fen;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.GomokuRule;
import com.qiyi.board.model.XiangqiBoard;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 常驻引擎（热进程）的行为回归：真实子进程 + 真实管道 + 假引擎。
 *
 * <p>覆盖的是「进程复用与同步」而不是棋力：
 * <ul>
 *   <li>连轮分析复用同一进程，且不在轮间重发清表命令；</li>
 *   <li>用户停止后仍能复用同一进程，旧终局行不窜进下一轮；</li>
 *   <li>空闲超时释放进程、下次分析冷启动；</li>
 *   <li>握手/屏障超时有界失败、进程被回收、之后可重试；</li>
 *   <li>{@code shutdown()} 撤销排队请求，且其后立即分析不会因「刚释放过」而失败；</li>
 *   <li>线程数/棋规变化触发冷重启并重新下发对应选项；</li>
 *   <li>Rapfi 的 {@code ABOUT} 屏障被吞掉一次后仍能继续下一轮。</li>
 * </ul>
 */
public class WarmEngineReuseTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    // —— 基础设施 ——

    /** 记录回调，供断言。 */
    private static final class Recorder implements EngineCallback {
        final List<EngineResult> progress = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch firstProgress = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);
        volatile EngineResult last;
        volatile boolean failed;
        volatile String error;

        @Override
        public void onProgress(EngineResult result) {
            progress.add(result);
            firstProgress.countDown();
        }

        @Override
        public void onFinished(EngineResult result, boolean wasFailed, String message) {
            last = result;
            failed = wasFailed;
            error = message;
            finished.countDown();
        }

        boolean awaitFinished(long millis) throws InterruptedException {
            return finished.await(millis, TimeUnit.MILLISECONDS);
        }

        boolean awaitProgress(long millis) throws InterruptedException {
            return firstProgress.await(millis, TimeUnit.MILLISECONDS);
        }
    }

    /** 生成一个可执行的假引擎：Windows 用 .cmd，其它平台用 .sh，都会拉起本 JVM 的 java 子进程。 */
    private File fakeEngine(String protocol) throws Exception {
        boolean windows = File.separatorChar == '\\';
        String java = new File(System.getProperty("java.home"),
                windows ? "bin/java.exe" : "bin/java").getPath();
        String classpath = new File(FakeEngineMain.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).getPath();
        String mainClass = FakeEngineMain.class.getName();
        // 管道测试只需读写文本，避免每次启动都按宿主机总内存分配默认堆。
        String vm = " -Xms8m -Xmx64m -XX:+UseSerialGC";
        String script;
        if (windows) {
            script = "@echo off\r\nchcp 65001 >nul\r\n\"" + java + "\"" + vm + " -cp \"" + classpath + "\" "
                    + mainClass + " " + protocol + "\r\n";
        } else {
            script = "#!/bin/sh\nexec '" + java + "'" + vm + " -cp '" + classpath + "' '" + mainClass + "' "
                    + protocol + "\n";
        }
        File file = dir.newFile(windows ? "engine-" + protocol + ".cmd" : "engine-" + protocol + ".sh");
        Files.write(file.toPath(), script.getBytes(StandardCharsets.UTF_8));
        if (!windows) {
            assertTrue("无法给假引擎加执行权限", file.setExecutable(true));
        }
        return file;
    }

    private File weight() throws IOException {
        File file = dir.newFile("fake.nnue");
        Files.write(file.toPath(), new byte[]{1});
        return file;
    }

    /** 引擎收到的全部命令（跨进程按时间追加）。 */
    private List<String> commands() throws IOException {
        File log = new File(dir.getRoot(), "commands.txt");
        return log.isFile()
                ? Files.readAllLines(log.toPath(), StandardCharsets.UTF_8)
                : Collections.<String>emptyList();
    }

    private int processCount() throws IOException {
        int count = 0;
        for (String line : commands()) {
            if (line.startsWith("#PROCESS")) {
                count++;
            }
        }
        return count;
    }

    private static List<String> after(List<String> commands, String marker) {
        int index = commands.indexOf(marker);
        return index < 0 ? Collections.<String>emptyList()
                : new ArrayList<>(commands.subList(index + 1, commands.size()));
    }

    private SearchRequest xiangqiRequest(long token, int threads) {
        XiangqiBoard board = new XiangqiBoard();
        board.reset();
        return SearchRequest.builder(board, Fen.encode(board), token)
                .byDepth(true).depth(8).multiPv(1).threads(threads).hashMb(128)
                .watchdogMillis(15_000).build();
    }

    private SearchRequest xiangqiRequest(long token) {
        return xiangqiRequest(token, 2);
    }

    private SearchRequest gomokuRequest(long token, GomokuRule rule) {
        GomokuBoard board = new GomokuBoard();
        return SearchRequest.builder(board, "b5,7;w4,7;turn=b", token)
                .byDepth(true).depth(8).multiPv(1).threads(2).hashMb(32)
                .gomokuRule(rule).watchdogMillis(15_000).build();
    }

    private Recorder run(AbstractEngineBridge bridge, SearchRequest request) throws Exception {
        Recorder recorder = new Recorder();
        bridge.search(request, recorder);
        assertTrue("搜索未在限定时间内结束", recorder.awaitFinished(20_000));
        assertFalse("搜索失败：" + recorder.error, recorder.failed);
        return recorder;
    }

    // —— 用例 ——

    private void awaitCommand(String command) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!commands().contains(command)) {
            assertTrue("未等到命令 " + command, System.nanoTime() < deadline);
            Thread.sleep(10);
        }
    }

    private void stopDuringStartup(AbstractEngineBridge engine, SearchRequest first,
                                   SearchRequest next, String command, String move) throws Exception {
        File silent = dir.newFile("silent");
        engine.setHandshakeTimeoutMillis(30_000);
        try {
            Recorder abandoned = new Recorder();
            StopToken token = engine.search(first, abandoned);
            awaitCommand(command);
            assertTrue(silent.delete()); // 仅让下一个进程恢复正常
            token.stop();
            Recorder retry = new Recorder();
            engine.search(next, retry);
            assertTrue("重试仍被旧握手堵住", retry.awaitFinished(5_000));
            assertFalse(retry.error, retry.failed);
            assertEquals(move, retry.last.bestMove());
            assertEquals(next.requestToken(), retry.last.requestToken());
            assertEquals(2, processCount());
            assertTrue(abandoned.progress.isEmpty());
            assertEquals(1L, abandoned.finished.getCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test public void stopDuringUciStartupUnblocksRetry() throws Exception {
        stopDuringStartup(new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight()),
                xiangqiRequest(101), xiangqiRequest(102), "isready", "b0b1");
    }

    @Test public void stopDuringRapfiBarrierUnblocksRetry() throws Exception {
        stopDuringStartup(new RapfiEngine(fakeEngine("rapfi"), dir.getRoot(), 15),
                gomokuRequest(103, GomokuRule.FREESTYLE), gomokuRequest(104, GomokuRule.FREESTYLE),
                "ABOUT", "9,6");
    }

    @Test public void stopAfterPrewarmHandoffAlsoUnblocksRetry() throws Exception {
        File silent = dir.newFile("silent");
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setHandshakeTimeoutMillis(30_000);
        try {
            engine.search(xiangqiRequest(-1), new Recorder());
            awaitCommand("isready");
            Recorder abandoned = new Recorder();
            StopToken active = engine.search(xiangqiRequest(106), abandoned);
            active.stop();
            assertTrue(silent.delete());
            Recorder retry = new Recorder();
            engine.search(xiangqiRequest(107), retry);
            assertTrue("被取消的预热不应阻塞新搜索", retry.awaitFinished(5_000));
            assertFalse(retry.error, retry.failed);
            assertEquals(107L, retry.last.requestToken());
            assertEquals(2, processCount());
            assertEquals(1L, abandoned.finished.getCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test public void analysisTakesOverCompatiblePrewarmDuringStartup() throws Exception {
        File loading = dir.newFile("loading");
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        try {
            Recorder warmup = new Recorder();
            engine.search(xiangqiRequest(-1), warmup);
            awaitCommand("isready");
            Recorder search = new Recorder();
            engine.search(xiangqiRequest(105), search);
            // 跨过一次握手轮询，验证切换请求没有中止兼容的预热。
            Thread.sleep(350);
            assertTrue(loading.delete());
            assertTrue(search.awaitFinished(5_000));
            assertFalse(search.error, search.failed);
            assertEquals(105L, search.last.requestToken());
            assertTrue(warmup.progress.isEmpty());
            assertEquals(1, processCount());
            assertEquals(1, Collections.frequency(commands(), "go depth 8"));
        } finally {
            engine.shutdown();
        }
    }

    @Test public void closedChannelCannotStartLateAfterBackgroundRelease() throws Exception {
        EngineChannel channel = new EngineChannel(new EngineProcess(fakeEngine("pikafish"), dir.getRoot(), null));
        channel.close();
        try {
            channel.open();
            org.junit.Assert.fail("后台释放后不得再拉起已关闭的引擎");
        } catch (IOException expected) {
            assertFalse(channel.isAlive());
            assertEquals(0, processCount());
        } finally {
            channel.close();
        }
    }

    @Test public void clearHashBetweenRoundsForcesNextRoundToUseANewProcess() throws Exception {
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        try {
            run(engine, xiangqiRequest(91L));
            engine.clearHash();
            run(engine, xiangqiRequest(92L));
            assertEquals(2, processCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 连续两轮复用同一进程且不重发清表命令() throws Exception {
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setIdleTimeoutMillis(10_000);
        try {
            assertEquals("b0b1", run(engine, xiangqiRequest(1L)).last.bestMove());
            assertEquals("b0b1", run(engine, xiangqiRequest(2L)).last.bestMove());

            assertEquals("两轮分析必须共用一个进程", 1, processCount());
            List<String> log = commands();
            assertEquals(2, Collections.frequency(log, "go depth 8"));
            for (String command : after(log, "go depth 8")) {
                assertFalse("轮间重发了会清缓存的命令：" + command,
                        command.equals("ucinewgame")
                                || command.startsWith("setoption name Hash ")
                                || command.startsWith("setoption name Threads "));
            }
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 停止后复用同一进程且旧终局行不窜入下一轮() throws Exception {
        dir.newFile("hold");
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setIdleTimeoutMillis(10_000);
        engine.setStopGraceMillis(5_000);
        engine.setHandshakeTimeoutMillis(10_000);
        try {
            Recorder first = new Recorder();
            StopToken token = engine.search(xiangqiRequest(11L), first);
            assertTrue("第一轮没有给出进度", first.awaitProgress(10_000));
            token.stop();

            Recorder second = run(engine, xiangqiRequest(12L));
            // 旧一轮的 depth 1 / 停止后补发的 bestmove 都不能被算进新一轮
            assertEquals("新旧两轮串了回调", 1, second.progress.size());
            assertEquals(7, second.progress.get(0).depth());
            assertEquals("b0b1", second.last.bestMove());

            assertEquals("停止后排空即可复用，不该冷启动", 1, processCount());
            assertTrue("停止时没有向引擎发 stop", commands().contains("stop"));
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 空闲超时释放进程并在下次分析时冷启动() throws Exception {
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setIdleTimeoutMillis(250);
        try {
            run(engine, xiangqiRequest(21L));
            Thread.sleep(900);   // 超过空闲超时：进程应被释放
            run(engine, xiangqiRequest(22L));
            assertEquals("空闲释放之后应重新冷启动", 2, processCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 握手超时有界失败并回收进程后可重试() throws Exception {
        dir.newFile("silent");
        RapfiEngine engine = new RapfiEngine(fakeEngine("rapfi"), dir.getRoot(), 15);
        engine.setHandshakeTimeoutMillis(1_200);
        engine.setIdleTimeoutMillis(10_000);
        try {
            Recorder recorder = new Recorder();
            engine.search(gomokuRequest(31L, GomokuRule.FREESTYLE), recorder);
            assertTrue("握手超时后必须给出收尾通知", recorder.awaitFinished(20_000));
            assertTrue("握手超时应上报失败", recorder.failed);
            assertNotNull(recorder.error);
            assertTrue("报错要说清是握手/屏障超时：" + recorder.error,
                    recorder.error.contains("握手失败"));
            assertEquals(1, processCount());

            // 恢复阶段会重新拉起 Java 子进程，不沿用首轮注入故障的极短超时。
            // 仍须在 run() 的有界等待内验证新进程的真实输出。
            assertTrue(new File(dir.getRoot(), "silent").delete());
            engine.setHandshakeTimeoutMillis(10_000);
            Recorder retry = run(engine, gomokuRequest(32L, GomokuRule.FREESTYLE));
            assertEquals("9,6", retry.last.bestMove());
            assertEquals(2, processCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void shutdown后立即搜索仍能重新分析() throws Exception {
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setIdleTimeoutMillis(10_000);
        try {
            run(engine, xiangqiRequest(41L));
            engine.shutdown();
            // 不等老 worker 退出，立刻开始下一次分析：这正是 UI 退后台再回来的路径
            Recorder again = run(engine, xiangqiRequest(42L));
            assertEquals("b0b1", again.last.bestMove());
            assertEquals("释放后应冷启动一个新进程", 2, processCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void shutdown撤销排队请求且两个会话都收到收尾通知() throws Exception {
        dir.newFile("hold");
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setIdleTimeoutMillis(10_000);
        engine.setStopGraceMillis(5_000);
        try {
            Recorder running = new Recorder();
            engine.search(xiangqiRequest(51L), running);
            assertTrue(running.awaitProgress(10_000));

            Recorder queued = new Recorder();
            engine.search(xiangqiRequest(52L), queued);

            engine.shutdown();
            assertTrue("被撤掉的排队请求必须收到收尾通知", queued.awaitFinished(5_000));
            assertTrue(queued.failed);
            assertNotNull(queued.error);
            assertTrue("正在跑的那一轮也要收尾：" + running.error, running.awaitFinished(5_000));

            assertTrue(new File(dir.getRoot(), "hold").delete());
            Recorder again = run(engine, xiangqiRequest(53L));
            assertEquals("b0b1", again.last.bestMove());
            assertEquals(2, processCount());
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 线程数变化触发冷重启并重新下发选项() throws Exception {
        PikafishEngine engine = new PikafishEngine(fakeEngine("pikafish"), dir.getRoot(), weight());
        engine.setIdleTimeoutMillis(10_000);
        try {
            run(engine, xiangqiRequest(61L, 2));
            run(engine, xiangqiRequest(62L, 4));
            assertEquals("线程数变化必须重启进程", 2, processCount());
            assertTrue(commands().contains("setoption name Threads value 4"));
            assertTrue(commands().contains("setoption name Hash value 128"));
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 棋规变化触发冷重启并重新下发规则() throws Exception {
        RapfiEngine engine = new RapfiEngine(fakeEngine("rapfi"), dir.getRoot(), 15);
        engine.setIdleTimeoutMillis(10_000);
        try {
            run(engine, gomokuRequest(71L, GomokuRule.FREESTYLE));
            run(engine, gomokuRequest(72L, GomokuRule.RENJU));
            assertEquals("棋规变化必须重启进程", 2, processCount());
            assertTrue(commands().contains("INFO RULE 0"));
            assertTrue(commands().contains("INFO RULE 4"));
        } finally {
            engine.shutdown();
        }
    }

    @Test
    public void 就绪屏障被吞掉一次后仍能继续下一轮() throws Exception {
        dir.newFile("drop-barrier-once");
        RapfiEngine engine = new RapfiEngine(fakeEngine("rapfi"), dir.getRoot(), 15);
        engine.setIdleTimeoutMillis(10_000);
        engine.setStopGraceMillis(5_000);
        try {
            assertEquals("9,6", run(engine, gomokuRequest(81L, GomokuRule.FREESTYLE)).last.bestMove());
            assertEquals("9,6", run(engine, gomokuRequest(82L, GomokuRule.FREESTYLE)).last.bestMove());
            assertEquals("屏障被吞一次不该导致冷启动", 1, processCount());
            assertEquals(2, Collections.frequency(commands(), "YXNBEST 1"));
            // 深度模式必须显式清掉上一轮遗留的限时，否则热进程会被旧时限掐断
            assertTrue(commands().contains("INFO TIMEOUT_TURN 0"));
        } finally {
            engine.shutdown();
        }
    }
}
