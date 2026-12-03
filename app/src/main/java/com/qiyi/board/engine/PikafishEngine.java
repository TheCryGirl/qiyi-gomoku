package com.qiyi.board.engine;

import android.util.Log;

import com.qiyi.board.engine.protocol.PikafishProtocol;
import com.qiyi.board.model.BoardKind;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Pikafish（象棋）桥接：UCI 协议，PIE 可执行文件，按 UCI 标准交互。
 *
 * <h2>进程复用</h2>
 * 进程只启动一次、握手一次；之后每轮只发 {@code setoption name MultiPV}（不碰置换表）、
 * {@code position fen ...} 与 {@code go depth|movetime}。以下命令<b>只在握手时</b>出现，
 * 因为它们都会让引擎丢缓存（源码出处见 {@code src/uci.cpp}、{@code src/engine.cpp}）：
 * <ul>
 *   <li>{@code ucinewgame} → {@code Engine::search_clear()} → {@code tt.clear()}（{@code uci.cpp:142-143}）；</li>
 *   <li>{@code setoption name Hash} → 置换表重分配；{@code setoption name Threads} → 重建线程池。</li>
 * </ul>
 * 线程数或 Hash 变化时由 {@link #configSignature} 触发冷重启，而不是在轮间重发这些命令。
 *
 * <h2>流程与依据（{@code docs/engine-integration.md} 有对应源码行号）</h2>
 * <ol>
 *   <li>握手 {@code uci}，读到整行 {@code uciok} 才算就绪；</li>
 *   <li>{@code setoption name EvalFile value &lt;绝对路径&gt;} —— 用绝对路径而不依赖工作目录
 *       （{@code src/engine.cpp:111-115}）。权重缺失时引擎会
 *       {@code exit(EXIT_FAILURE)}（{@code src/nnue/network.cpp:137-160}），所以必须先校验文件；</li>
 *   <li>{@code setoption name Threads/Hash/MultiPV} —— 越界会被<b>静默忽略</b>
 *       （{@code src/ucioption.cpp:137-169}），范围由本 App 先校验；</li>
 *   <li>每轮 {@code position fen ...} 后 {@code go depth N} 或 {@code go movetime N}；</li>
 *   <li>逐行解析 {@code info ... pv ...}，收到 {@code bestmove} 结束本轮。</li>
 * </ol>
 *
 * <p><b>分值视角</b>：{@code score cp} 相对行棋方（{@code src/search.cpp} 的 PVS 递归全部取负），
 * 记为 {@link EngineResult.ScoreKind#PIKAFISH_CP}，界面会注明视角。
 *
 * <p><b>时间语义</b>：按深度模式只发 {@code go depth}，不发任何时间限制 ——
 * 由用户显式停止或引擎自然到达深度结束。{@code watchdogMillis} 仅为防挂死兜底。
 *
 * <p><b>为什么不需要轮间就绪屏障</b>：{@code go} 内部是
 * {@code ThreadPool::start_thinking()} → {@code wait_for_search_finished()}（{@code thread.cpp:291-293}），
 * 搜索跑在常驻工作线程上、UCI 主循环照常读 stdin，所以「排空到 {@code bestmove} 再发下一条」
 * 就是可靠的同步点。
 */
public final class PikafishEngine extends AbstractEngineBridge {

    private static final String TAG = "PikafishEngine";

    private final File executable;
    private final File dataDir;
    private final File nnueFile;

    /**
     * @param executable 位于 {@code nativeLibraryDir} 的 PIE 可执行文件
     * @param dataDir    引擎数据目录（作为进程工作目录）
     * @param nnueFile   NNUE 权重，必须是绝对路径
     */
    public PikafishEngine(File executable, File dataDir, File nnueFile) {
        this.executable = executable;
        this.dataDir = dataDir;
        this.nnueFile = nnueFile;
    }

    @Override
    public String engineId() {
        return "Pikafish";
    }

    @Override
    public BoardKind boardKind() {
        return BoardKind.XIANGQI;
    }

    @Override
    public String engineVersion() {
        return "UCI（版本在握手时由引擎上报）";
    }

    @Override
    public boolean isAvailable() {
        return unavailableReason() == null;
    }

    @Override
    public String unavailableReason() {
        if (executable == null || !executable.isFile()) {
            return "找不到引擎可执行文件（应位于 nativeLibraryDir）：" + executable;
        }
        if (!executable.canExecute()) {
            return "引擎可执行文件没有执行权限（必须放在 nativeLibraryDir，不能放 filesDir）："
                    + executable.getAbsolutePath();
        }
        if (nnueFile == null || !nnueFile.isFile() || nnueFile.length() == 0) {
            return "找不到 NNUE 权重文件（应由 assets 复制到 filesDir）："
                    + (nnueFile == null ? "null" : nnueFile.getAbsolutePath())
                    + "。Pikafish 缺权重会直接退出（src/nnue/network.cpp:137-160）。";
        }
        return null;
    }

    @Override
    public EngineLimits limits() {
        // 引擎上限要在握手时从 uci 选项表读；未运行前不臆测。
        return EngineLimits.unknown();
    }

    @Override
    protected File executable() {
        return executable;
    }

    @Override
    protected File workingDirectory() {
        return dataDir;
    }

    @Override
    protected void sendStopCommand(EngineChannel channel) {
        channel.send(PikafishProtocol.stop());
    }

    @Override
    protected void sendQuitCommand(EngineChannel channel) {
        channel.send(PikafishProtocol.quit());
    }

    /** 线程数与 Hash 变化只能靠冷重启生效（它们都会重分配/重建内部结构）。 */
    @Override
    protected String configSignature(SearchRequest request) {
        return "threads=" + request.threads() + ";hash=" + request.hashMb();
    }

    @Override
    protected boolean isTerminalLine(String line) {
        return line != null && line.trim().startsWith("bestmove");
    }

    @Override
    protected void handshake(EngineChannel channel, SearchRequest request) throws IOException {
        long timeout = startupTimeoutMillis();
        if (!channel.send(PikafishProtocol.uci())) {
            throw new IOException("无法写入引擎（进程未启动）");
        }
        String error = awaitLine(channel, "uciok", timeout);
        if (error != null) {
            throw new IOException(error);
        }
        // EvalFile 用绝对路径；随后是线程 / 置换表 —— 这些只在这里下发一次
        channel.send(PikafishProtocol.setOption("EvalFile", nnueFile.getAbsolutePath()));
        channel.send(PikafishProtocol.setOption("Threads", String.valueOf(request.threads())));
        channel.send(PikafishProtocol.setOption("Hash", String.valueOf(request.hashMb())));
        channel.send(PikafishProtocol.isReady());
        error = awaitLine(channel, "readyok", timeout);
        if (error != null) {
            throw new IOException(error);
        }
    }

    @Override
    protected void runRound(EngineChannel channel, SearchSession session) throws IOException {
        final SearchRequest request = session.request();

        // MultiPV 是普通选项（改它不清置换表），每轮下发以跟住当前设置
        channel.send(PikafishProtocol.setOption("MultiPV", String.valueOf(request.multiPv())));
        channel.send(PikafishProtocol.position(request.positionText()));
        boolean sent = channel.send(request.byDepth()
                ? PikafishProtocol.goDepth(request.depth())
                : PikafishProtocol.goMovetime(request.moveTimeMillis()));
        session.markSearchStarted(sent);
        if (!sent) {
            throw new IOException("写入搜索命令失败（引擎进程已结束）。");
        }
        parseSearchOutput(channel, session);
    }

    /**
     * 解析搜索阶段的输出，直到 {@code bestmove}。
     *
     * <p><b>状态流要点</b>（早期实现有 bug，这里逐条修正）：
     * <ul>
     *   <li>每收到一条 {@code info ... pv ...}：先 {@code onProgress} 上报，<b>并且</b>把它记为
     *       {@code best} —— 之前 {@code continue} 之后才赋值，导致 best 永远是 null，
     *       最终结果里分数与 PV 全丢；</li>
     *   <li>只把 <b>multiPV == 1</b> 的 info 当作「首选」依据，
     *       避免把候选 3 的分数误标成第一候选的分数；</li>
     *   <li>最终着法以 {@code bestmove} 行为<b>权威</b>，不拿最后一条 info 的 PV 首着充当；</li>
     *   <li>轮询间隔取 50ms，使「用户停止」能在下一轮之前尽快让出 worker 线程。</li>
     * </ul>
     */
    private void parseSearchOutput(EngineChannel channel, SearchSession session) {
        final SearchRequest request = session.request();

        long watchdogDeadline = request.watchdogMillis() > 0
                ? System.currentTimeMillis() + request.watchdogMillis() : Long.MAX_VALUE;
        EngineResult bestPrimary = null;

        while (true) {
            if (session.isAbandoned()) {
                Log.d(TAG, "会话已停止，丢弃后续输出");
                return;
            }
            long remaining = watchdogDeadline - System.currentTimeMillis();
            if (remaining <= 0) {
                session.report(bestPrimary, true, "看门狗超时（" + request.watchdogMillis()
                        + "ms）：引擎未返回 bestmove，已终止本轮。");
                return;
            }
            EngineChannel.Line line = channel.poll(Math.min(50, Math.max(1, remaining)));
            if (line == null) {
                if (!channel.isAlive()) {
                    session.report(bestPrimary, true,
                            "引擎进程提前退出（退出码 " + channel.exitCode() + "）。");
                    return;
                }
                continue;
            }
            if (session.isAbandoned()) {
                // 停止之后才到的行：整行丢弃，绝不报给新一轮。
                // 但如果这一行正是本轮的 bestmove，就必须就地认掉 —— 否则桥会再等一条
                // 永远不会出现的终局行，白白判定通道失步并冷重启。
                consumeAbandonedLine(channel, session, line);
                return;
            }
            if (line.fromStdErr()) {
                Log.d(TAG, "stderr: " + line.text());
                continue;
            }
            String text = line.text();

            PikafishProtocol.Parsed parsed =
                    PikafishProtocol.parseLine(text, session.requestToken());
            if (parsed == null) {
                continue;
            }
            // bestmove 行同样带非 null 的 info（PikafishProtocol 对 bestmove 也构造结果），
            // 因此必须先判 bestmove，否则下面的分支永远不可达。
            if (parsed.isBestMoveLine()) {
                session.markTerminalLine();
                // bestmove 是权威：分数/PV 取首选 info，着法取本行
                EngineResult result = EngineResult.builder(session.requestToken())
                        .depth(bestPrimary == null ? EngineResult.UNKNOWN : bestPrimary.depth())
                        .selDepth(bestPrimary == null ? EngineResult.UNKNOWN
                                : bestPrimary.selDepth())
                        .multiPvIndex(1)
                        .score(bestPrimary == null ? EngineResult.UNKNOWN
                                        : bestPrimary.scoreValue(),
                                bestPrimary == null ? EngineResult.ScoreKind.NONE
                                        : bestPrimary.scoreKind())
                        .nodes(bestPrimary == null ? EngineResult.UNKNOWN : bestPrimary.nodes())
                        .timeMillis(bestPrimary == null ? EngineResult.UNKNOWN
                                : bestPrimary.timeMillis())
                        .principalVariation(bestPrimary == null
                                ? java.util.Collections.emptyList()
                                : bestPrimary.principalVariation())
                        .finalResult(true)
                        .bestMove(parsed.bestMove())
                        .rawLine(text)
                        .build();
                session.report(result, false, null);
                return;
            }
            if (parsed.info() != null) {
                EngineResult info = parsed.info();
                // 先上报，再累计 —— 两者都要做，不能 continue 掉赋值
                session.emitProgress(info);
                if (info.multiPvIndex() == 1 || info.multiPvIndex() == EngineResult.UNKNOWN) {
                    bestPrimary = info;
                }
                continue;
            }
            if (parsed.errorLine() != null) {
                Log.w(TAG, "引擎信息: " + parsed.errorLine());
            }
        }
    }
}