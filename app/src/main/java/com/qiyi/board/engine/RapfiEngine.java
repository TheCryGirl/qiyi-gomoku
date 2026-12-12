package com.qiyi.board.engine;

import android.util.Log;

import com.qiyi.board.engine.protocol.RapfiProtocol;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.Piece;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Rapfi（五子棋）桥接：Piskvork 协议 + Yixin-Board 扩展。
 *
 * <h2>进程复用与「哪些命令会清缓存」</h2>
 * 进程只启动一次；{@code START}、{@code INFO HASH_SIZE}、{@code INFO SEARCH_TYPE}
 * <b>只在握手时</b>下发，轮间绝不重发。原因逐条有源码出处（{@code command/gomocup.cpp}）：
 * <ul>
 *   <li>{@code SEARCH_TYPE} → {@code setupSearcher(...)} + {@code Search::Engine.clear(true)}（{@code :375-378}），
 *       <b>无条件清置换表</b> —— 早期实现每轮都发，等于每轮把缓存扔掉；</li>
 *   <li>{@code HASH_SIZE} → 重设搜索器内存上限（{@code :192-210}）；</li>
 *   <li>{@code START} → {@code restart()} → {@code Search::Engine.clear(false)} + 清盘（{@code :494-501}）；</li>
 *   <li>{@code INFO RULE} 只有规则号真的变化时才 {@code clear(true)}（{@code :236-240}），
 *       本实现按「棋规变化就冷重启」处理，语义更清楚。</li>
 * </ul>
 * 轮间只发不会动置换表的命令：{@code INFO MAX_DEPTH}、{@code INFO START_DEPTH}、
 * {@code INFO TIMEOUT_TURN}、{@code INFO SHOW_DETAIL}、{@code YXBOARD…}、{@code YXNBEST}。
 *
 * <p><b>时间设置会留在引擎里</b>：热进程不会像新进程那样回到默认，所以按深度模式必须
 * 显式发 {@code INFO TIMEOUT_TURN 0}（{@code searchcommon.cpp:38-42}：两个时间都 ≤0 即无限）
 * 把上一轮遗留的限时清掉，否则「按深度」会被上一轮的时限悄悄掐断。
 *
 * <h2>顺序为什么必须是这样</h2>
 * <ol>
 *   <li>{@code START 15}（握手时一次）：建立棋盘；</li>
 *   <li>{@code YXSHOWINFO}：让引擎自报容量（{@code :143-151}）；</li>
 *   <li>{@code INFO SEARCH_TYPE alphabeta}：必须锁 AB，因为 MCTS 搜索器
 *       <b>完全不读</b> {@code maxDepth}（取证 §2.2.1），锁 AB 后深度设置才真正生效；</li>
 *   <li>{@code INFO SHOW_DETAIL 2}：只有带 {@code INFO_DETAIL} 位才会输出结构化 PV 组
 *       （{@code searchcommon.h:124-129}、{@code searchoutput.cpp:296-299}）；</li>
 *   <li>每轮 {@code YXBOARD} + 走子序列 + {@code DONE} —— <b>只载入局面不思考</b>
 *       （{@code gomocup.cpp:843} → {@code getPosition(false)}）。
 *       之所以不用 {@code BOARD}：它会在 {@code getPosition} 里把
 *       {@code options.multiPV} 重置为 1（{@code :518}）并立即开始思考，
 *       之后再发 {@code YXNBEST} 会撞上 {@code :804}「思考中其它命令被直接丢弃」；</li>
 *   <li>每轮 {@code YXNBEST n} —— 设置候选数并开始搜索（{@code :621-625}）。</li>
 * </ol>
 *
 * <h2>轮间就绪屏障（{@code ABOUT}）</h2>
 * 终局落子坐标是在 {@code protocolMutex} 内打印、{@code thinking = false} 在打印<b>之后</b>
 * （{@code :121-130}），而命令分派先看 {@code thinking} 再取锁（{@code :802-807}）：
 * 刚收到坐标时发普通命令仍可能被丢弃。因此每轮终局后都发一条无害的 {@code ABOUT}
 * 当屏障，等到回应才认可通道可复用；被吞掉就有界重发，超出预算则冷重启。
 *
 * <h2>走子序列的陷阱（已按源码修正）</h2>
 * {@code getPosition}（{@code gomocup.cpp:515-584}）里的 {@code SELF=1 / OPPO=2}
 * <b>不是固定黑白</b>：`selfColor` 由序列中第一个非 WALL 项的 SideFlag 推断，且注释明确
 * 「第一个输入的子总是被当作 BLACK」（{@code :551-558}）。若按任意行列顺序 dump 棋盘，
 * 会在不该换边处插入 PASS，甚至触发 {@code return} 直接放弃局面。
 *
 * <p>因此本实现把「棋子集合」<b>重建</b>成一条合法的黑白交替序列：黑先、白后、黑再……
 * 由本 App 保证盘面满足黑子数 = 白子数或黑子数 = 白子数 + 1（见 {@link PositionValidator}），
 * 所以一定能构造出这样一条序列。{@code SELF} 一律映射为本次行棋方所属的颜色，
 * 而不是把黑当成 SELF。
 *
 * <p><b>已知限制</b>：这样输出的是「重建的着法顺序」而非真实对局历史。
 * 对摆棋分析（只看当前局面）是正确的；但本 App 因此<b>不承诺</b>裁定长将、重复局面等
 * 依赖真实历史的规则。
 */
public final class RapfiEngine extends AbstractEngineBridge {

    private static final String TAG = "RapfiEngine";

    /** 无禁手（{@code gomocup.cpp:212-241} 的 {@code INFO RULE}：0 = Freestyle）。 */
    public static final int RULE_FREESTYLE = 0;

    /** 有禁手（{@code gomocup.cpp:212-241} 的 {@code INFO RULE}：4 = Renju）。 */
    public static final int RULE_RENJU = 4;

    /** PASS 的坐标写法，证据 {@code iohelper.cpp:55-56} {@code PASS_COORD_X/Y = -1}；附加合法颜色段以满足单 token 提取。 */
    private static final String PASS_COMMAND = "-1,-1,1";

    /** 就绪屏障命令（{@code gomocup.cpp:819} → 打印 {@code name="Rapfi", version=...}）。 */
    private static final String READY_BARRIER = "ABOUT";

    private final File executable;
    private final File workingDirectory;
    private final int boardSize;

    /**
     * @param executable       位于 {@code nativeLibraryDir} 的 PIE 可执行文件
     * @param workingDirectory Rapfi 数据目录（含 config.toml 与权重），同时作为进程 cwd
     * @param boardSize        棋盘尺寸，15×15
     */
    public RapfiEngine(File executable, File workingDirectory, int boardSize) {
        this.executable = executable;
        this.workingDirectory = workingDirectory;
        this.boardSize = boardSize;
    }

    @Override
    public String engineId() {
        return "Rapfi";
    }

    @Override
    public BoardKind boardKind() {
        return BoardKind.GOMOKU;
    }

    @Override
    public String engineVersion() {
        return "Piskvork（版本在握手时由引擎上报）";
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
        if (workingDirectory == null || !workingDirectory.isDirectory()) {
            return "找不到 Rapfi 数据目录（应含 config.toml 与权重）：" + workingDirectory;
        }
        return null;
    }

    @Override
    public EngineLimits limits() {
        // Rapfi 会通过 setGUIMode 自报 MAX_THREAD_NUM / INFO MAX_HASH_SIZE，
        // 但本 App 尚未在真机核实其数值语义，故不填入，统一返回 UNKNOWN。
        return EngineLimits.unknown();
    }

    @Override
    protected File executable() {
        return executable;
    }

    @Override
    protected File workingDirectory() {
        return workingDirectory;
    }

    @Override
    protected void sendStopCommand(EngineChannel channel) {
        channel.send(RapfiProtocol.stop());
    }

    @Override
    protected void sendQuitCommand(EngineChannel channel) {
        channel.send(RapfiProtocol.end());
    }

    /** 棋规、棋盘尺寸、线程数、内存上限变化都必须冷重启。 */
    @Override
    protected String configSignature(SearchRequest request) {
        return "rule=" + request.ruleCode() + ";size=" + boardSize
                + ";threads=" + request.threads() + ";hash=" + request.hashMb();
    }

    @Override
    protected boolean isTerminalLine(String line) {
        return RapfiProtocol.isCoordinateLine(line);
    }

    @Override
    protected String readyBarrierCommand() {
        return READY_BARRIER;
    }

    /** {@code ABOUT} 打印 {@code name="Rapfi", version=...} 一行（{@code core/version.cpp:122-130}）。 */
    @Override
    protected boolean isBarrierResponse(String line) {
        return line != null && line.trim().startsWith("name=");
    }

    @Override
    protected void handshake(EngineChannel channel, SearchRequest request) throws IOException {
        long timeout = startupTimeoutMillis();
        // 容量自报 + 建立棋盘；START 内部是 restart()，会打印一行 OK（gomocup.cpp:494-501）。
        // 这一步可能包含权重加载，用启动超时（默认 120s）而不是搜索预算。
        channel.send(RapfiProtocol.yxShowInfo());
        if (!channel.send(RapfiProtocol.start(boardSize))) {
            throw new IOException("无法写入引擎（进程未启动）");
        }
        String error = awaitLine(channel, "OK", timeout);
        if (error != null) {
            throw new IOException("Rapfi 握手失败：" + error);
        }
        // 以下只在这里下发一次：SEARCH_TYPE 无条件清一次置换表（gomocup.cpp:375-378），
        // HASH_SIZE 会重设搜索器内存（:192-210），规则号变更也会清表（:236-240）。
        channel.send(RapfiProtocol.infoThreadNum(Math.max(1, request.threads())));
        channel.send(RapfiProtocol.infoHashSizeKib(Math.max(1, request.hashMb()) * 1024));
        channel.send(RapfiProtocol.searchTypeAlphaBeta());
        channel.send(RapfiProtocol.infoRule(request.ruleCode()));
        channel.send(RapfiProtocol.infoShowDetail(RapfiProtocol.SHOW_DETAIL_ONLY));
        // 单次确认（此刻不可能处于「思考中」，命令不会被丢弃，因此不重发）：
        // 多发一条会留下多余的 ACK，被下一轮的屏障误当成「引擎已空闲」。
        if (!awaitSingleBarrier(channel, System.currentTimeMillis() + timeout)) {
            throw new IOException("Rapfi 握手失败：引擎未在 " + timeout + "ms 内响应 "
                    + READY_BARRIER + "（请检查 config.toml 与权重是否齐全）。");
        }
    }

    @Override
    protected void runRound(EngineChannel channel, SearchSession session) throws IOException {
        final SearchRequest request = session.request();

        // 1) 深度与时间：TIMEOUT_TURN 在热进程里会残留上一轮的值，深度模式必须显式清零
        // 按时间思考时不能沿用上一轮留下的深度上限：热进程里 MAX_DEPTH 会残留，
        // 时间模式必须把上限放开，否则「60 秒、深度 1」永远搜不到第 2 层。
        int depthCap = request.byDepth() ? request.depth() : 99;
        channel.send(RapfiProtocol.infoMaxDepth(depthCap));
        channel.send(RapfiProtocol.infoStartDepth(
                request.byDepth() ? Math.max(1, Math.min(2, request.depth())) : 2));
        channel.send(RapfiProtocol.infoTimeoutTurn(request.byDepth() ? 0 : request.moveTimeMillis()));
        // 2) 只要结构化 PV 组（SHOW_DETAIL 的 INFO_DETAIL 位）
        channel.send(RapfiProtocol.infoShowDetail(RapfiProtocol.SHOW_DETAIL_ONLY));

        // 3) 用同一份局面快照下发棋子并确定胜率视角。
        List<int[]> black = new ArrayList<>();
        List<int[]> white = new ArrayList<>();
        boolean blackToMove = parseGomokuPosition(request.positionText(), black, white);
        for (String command : buildPositionCommands(black, white, blackToMove)) {
            if (!channel.send(command)) {
                throw new IOException("写入局面失败（引擎进程已结束）。");
            }
        }

        // 禁搜表属于本轮，不能留在常驻进程里影响交换后的普通搜索。
        if (!channel.send(RapfiProtocol.yxBlockReset())
                || (!request.blockedMoves().isEmpty()
                    && !channel.send(RapfiProtocol.yxBlock(request.blockedMoves())))) {
            throw new IOException("写入开局可落范围失败");
        }
        // 只挑当前这一手接近均衡；应手仍由对方选最强的，不替对方配合选一手。
        boolean sent = channel.send(request.balance()
                ? RapfiProtocol.yxBalanceOne()
                : RapfiProtocol.yxNBest(Math.max(1, request.multiPv())));
        session.markSearchStarted(sent);
        if (!sent) {
            throw new IOException("写入搜索命令失败（引擎进程已结束）。");
        }

        // 5) 解析：PV DONE 时发布不可变结果；收到裸坐标行即为最终落子
        RapfiProtocol parser = new RapfiProtocol(
                blackToMove ? Piece.Kind.BLACK : Piece.Kind.WHITE, request.balance());
        // 是否已经收到过完整的 PV 组：用于区分「引擎拒绝这个局面」和「搜索中途的一条普通报错」。
        boolean sawPv = false;
        long watchdogDeadline = request.watchdogMillis() > 0
                ? System.currentTimeMillis() + request.watchdogMillis() : Long.MAX_VALUE;
        while (true) {
            if (session.isAbandoned()) {
                Log.d(TAG, "会话已停止，丢弃后续输出");
                return;
            }
            long remaining = watchdogDeadline - System.currentTimeMillis();
            if (remaining <= 0) {
                session.report(null, true, "看门狗超时（" + request.watchdogMillis() + "ms）。");
                return;
            }
            EngineChannel.Line line = channel.poll(Math.min(50, Math.max(1, remaining)));
            if (line == null) {
                if (!channel.isAlive()) {
                    session.report(null, true, "引擎进程提前退出（退出码 " + channel.exitCode()
                            + "）。请检查 config.toml 与权重是否齐全。");
                    return;
                }
                continue;
            }
            if (session.isAbandoned()) {
                // 停止之后才到的行：整行丢弃，绝不报给新一轮。
                // 若这一行正是本轮的落子坐标，就地认掉并补做 ABOUT 屏障，
                // 免得桥再去排空一条不会出现的终局行（那会导致不必要的冷启动）。
                consumeAbandonedLine(channel, session, line);
                return;
            }
            if (line.fromStdErr()) {
                // MESSAGEL/ERRORL 走 stdout（iohelper.h:60-69 sync_cout 绑 std::cout）；
                // ERROR 行由 RapfiProtocol 解析成 errorLine，在下面分支处理。此处只记日志。
                Log.d(TAG, "stderr: " + line.text());
                continue;
            }
            String text = line.text();
            RapfiProtocol.Parsed parsed = parser.parseLine(text, session.requestToken());
            if (parsed == null) {
                continue;
            }
            if (parsed.errorLine() != null) {
                Log.w(TAG, "引擎报告: " + parsed.errorLine());
                if (!sawPv) {
                    // 一条 PV 都没输出就报错：多半是引擎拒绝了这个局面（权重缺失、规则不支持等）。
                    // 继续等只会一直等到看门狗超时，这里立即上报可读原因。
                    session.report(null, true, "引擎拒绝局面：" + text);
                    return;
                }
                continue;
            }
            if (parsed.isPvGroupDone() && parsed.result() != null) {
                // 一条候选已完整输出：此刻才交给界面（不可变快照）
                sawPv = true;
                session.emitProgress(parsed.result());
                continue;
            }
            if (parsed.isFinalMove()) {
                session.markTerminalLine();
                EngineResult result = EngineResult.builder(session.requestToken())
                        .finalResult(true)
                        .bestMove(parsed.finalMove())
                        .rawLine(text)
                        .build();
                session.report(result, false, null);
                // 6) 轮间屏障：确认引擎已离开「思考中」，否则下一条普通命令会被丢弃（:804）
                if (!awaitReadyBarrier(channel,
                        System.currentTimeMillis() + stopGraceTimeoutMillis())) {
                    session.markChannelUnusable();
                }
                return;
            }
        }
    }

    /**
     * 构造 {@code YXBOARD} 的局面序列：把盘面上的棋子重建成黑白交替的落子序列。
     *
     * <p>规则（依 {@code gomocup.cpp:551-578}）：
     * <ul>
     *   <li>第一个输入项被视为 BLACK，因此序列必须以黑子开头；</li>
     *   <li>{@code SELF} 映射为<b>本次行棋方</b>的颜色，{@code OPPO} 为其对手 ——
     *       不是固定把黑当 SELF；</li>
     *   <li>每一步的颜色必须与引擎当前的 {@code sideToMove} 一致，否则引擎会插入 PASS。</li>
     * </ul>
     */
    private List<String> buildPositionCommands(List<int[]> black, List<int[]> white, boolean blackToMove) {
        // 第一个输入项恒被当作 BLACK（gomocup.cpp:551-558），因此序列必须从黑子开始。
        // SELF 映射为本次行棋方的颜色，而不是固定把黑当 SELF。
        boolean selfIsBlack = blackToMove;
        int blackFlag = selfIsBlack ? 1 /*SELF*/ : 2 /*OPPO*/;
        int whiteFlag = selfIsBlack ? 2 : 1;

        List<String> commands = new ArrayList<>();
        commands.add(RapfiProtocol.yxBoard());

        int bi = 0;
        int wi = 0;
        boolean needBlack = true; // 引擎从空盘开始，第一步恒为黑
        while (bi < black.size() || wi < white.size()) {
            int[] pos;
            int flag;
            if (needBlack) {
                if (bi >= black.size()) {
                    // 黑子已用完但仍轮黑：补一次 PASS 换边。这里不会出现连续 PASS，
                    // 因为下一轮必定是真实落子（checkLastMoveIsNotPass 会拒绝连续 PASS）。
                    // 按 PositionValidator 的黑白数不变式（黑 = 白 或 黑 = 白 + 1），
                    // 合法局面总能黑白交替排布完，因此本分支不可达，保留仅作防御。
                    // 若上游协议变化真的需要 PASS，注意 PASS_COMMAND 的颜色必须补成
                    // 第三段逗号分隔（"x,y,flag"），否则 gomocup.cpp:547 会报 ERRORL。
                    commands.add(PASS_COMMAND);
                    needBlack = false;
                    continue;
                }
                pos = black.get(bi++);
                flag = blackFlag;
            } else {
                if (wi >= white.size()) {
                    // 同上：黑 = 白 或 黑 = 白 + 1 的合法局面下不可达，保留仅作防御。
                    commands.add(PASS_COMMAND);
                    needBlack = true;
                    continue;
                }
                pos = white.get(wi++);
                flag = whiteFlag;
            }
            // Rapfi 的 Pos 是 (x, y)，与 BoardView 的 (row, col) 相比 x = col、y = row。
            // ioCoordMode 默认 NONE（config.h:56），inputCoordConvert 不做变换。
            // 上游按单个 token 解析（gomocup.cpp:525-547）：先把整段读进 stringstream，
            // 再用 parseLegalCoord 取坐标、随后 >> 取颜色，所以颜色必须与坐标同 token、
            // 以逗号分隔，即 "col,row,flag" 三段。
            commands.add(pos[1] + "," + pos[0] + "," + flag);
            needBlack = !needBlack;
        }
        commands.add(RapfiProtocol.done());
        return commands;
    }

    /**
     * 解析本 App 的五子棋局面文本（形如 {@code b7,3;w0,0;turn=b}）。
     *
     * @return 是否轮到黑方走棋
     */
    private boolean parseGomokuPosition(String text, List<int[]> black, List<int[]> white) {
        boolean blackToMove = true;
        if (text == null) {
            return blackToMove;
        }
        for (String part : text.split(";")) {
            String item = part.trim();
            if (item.isEmpty()) {
                continue;
            }
            if (item.startsWith("turn=")) {
                blackToMove = item.endsWith("b");
                continue;
            }
            char color = item.charAt(0);
            int comma = item.indexOf(',');
            if (comma < 0) {
                continue;
            }
            try {
                int col = Integer.parseInt(item.substring(1, comma).trim());
                int row = Integer.parseInt(item.substring(comma + 1).trim());
                if (color == 'b') {
                    black.add(new int[]{row, col});
                } else if (color == 'w') {
                    white.add(new int[]{row, col});
                }
            } catch (NumberFormatException e) {
                Log.w(TAG, "无法解析局面项: " + item);
            }
        }
        return blackToMove;
    }
}