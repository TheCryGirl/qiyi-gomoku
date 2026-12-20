package com.qiyi.board.engine;

import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 {@link EngineChannel} 的桥接基类：<b>一个桥带一条常驻引擎进程</b>。
 *
 * <h2>为什么从「每轮一个进程」改成「常驻进程」</h2>
 * 早前每轮 {@code search} 都新起进程、搜完退出，靠进程隔离旧输出。
 * 代价是每轮都要重新加载权重、重建置换表（Pikafish 的 NNUE 与 Rapfi 的 TT 都很贵），
 * 连续分析同一局时几乎全部时间花在重启上。现在改为：进程只启动一次，
 * <b>每轮只下发「实际局面 + 搜索参数」</b>，置换表跨轮保留。
 *
 * <h2>哪些命令会清缓存（冷重启的判定依据）</h2>
 * 全部有上游源码出处，见各引擎类的说明：
 * <ul>
 *   <li>Pikafish：{@code ucinewgame} → {@code Engine::search_clear()} → {@code tt.clear()}；
 *       {@code setoption name Hash} → TT 重分配；{@code setoption name Threads} → 重建线程。
 *       三者都<b>只在握手时发一次</b>，之后轮间绝不重发。</li>
 *   <li>Rapfi：{@code INFO SEARCH_TYPE} 无条件 {@code Search::Engine.clear(true)}（清 TT）；
 *       {@code INFO HASH_SIZE} → 重设内存；{@code INFO RULE} 变更规则号 → {@code clear(true)}；
 *       {@code START}/{@code RESTART} 会重置对局状态。这些只发一次，
 *       轮间只发 {@code MAX_DEPTH/START_DEPTH/TIMEOUT_TURN/SHOW_DETAIL/YXBOARD/YXNBEST}，
 *       以及不碰置换表的 {@code INFO THREAD_NUM}。</li>
 * </ul>
 * 因此「冷重启（等价于清缓存）」只发生在：进程死亡、握手超时、轮间同步失败、
 * 请求的线程/内存（Rapfi 还有棋规、棋盘尺寸）发生变化、以及显式 {@link #clearHash()}。
 *
 * <h2>线程模型</h2>
 * 每个桥只有<b>一条</b>常驻 worker 线程（没有活时它自己退出，下次搜索再起）：
 * 搜索请求排成「只保留最新一条」的队列，串行执行。因此不会出现两条协议流互相污染，
 * 也不需要为每次停止另起回收线程。{@link #search} 只做入队与通知，立即返回；
 * {@link StopToken#stop()} 只置位，由工作线程发送停止命令，不等进程退出，绝不阻塞 UI。
 *
 * <h2>轮间同步（过期输出不能窜进下一轮）</h2>
 * 引擎的停止是异步的：停止后还会排出最后一条终局行（Pikafish {@code bestmove}，
 * Rapfi 落子坐标）。因此一轮被停止或异常中断时，worker 会先<b>排空到终局行</b>
 * 再开始下一轮；Rapfi 还额外用 {@code ABOUT} 作就绪屏障（它在 {@code thinking} 期间会丢弃普通命令，
 * 见 {@code gomocup.cpp:804}）。排空/屏障在限定时间内做不完，就判定协议已失步，
 * 关掉进程、下一轮冷启动 —— 宁可付一次重启，也不让旧局面/旧结果混进新一轮。
 */
public abstract class AbstractEngineBridge implements EngineBridge {

    private static final String TAG = "EngineBridge";

    /** 引擎启动 + 权重加载的兜底超时。不计入搜索预算。 */
    protected static final long STARTUP_TIMEOUT_MS = 120_000;
    /** 停止后等待引擎自己收尾（并排空旧终局行）的时间；超时则冷重启。 */
    protected static final long STOP_GRACE_MS = 3_000;
    /** 空闲这么久就释放进程：权重与置换表还给系统，下次分析再冷启动。 */
    protected static final long DEFAULT_IDLE_TIMEOUT_MS = 45_000;
    /** 就绪屏障的单次等待与最多重发次数（命令可能被「思考中」的引擎丢弃）。 */
    private static final long BARRIER_WAIT_MS = 500;
    private static final int BARRIER_ATTEMPTS = 4;

    private final Object lock = new Object();
    private final AtomicLong tokenCounter = new AtomicLong();
    private final AtomicBoolean searching = new AtomicBoolean(false);

    /** 当前常驻进程；{@code null} 表示还没启动或已释放。 */
    private EngineChannel channel;
    /** 正在握手中、尚未发布的进程；{@link #shutdown()} 要能把它一起收掉。 */
    private EngineChannel openingChannel;
    /** 等待本次握手的最新请求。仅在 lock 内读写，显式停止后不再转交。 */
    private SearchSession openingOwner;
    /** 当前进程握手时的配置签名；与请求不符就要冷重启。 */
    private String channelSignature;
    /** 空闲释放的截止时刻。 */
    private long idleDeadline;
    /** 每次释放自增：握手期间发生释放时，用它判断「这个进程还该不该被发布」。 */
    private long releaseGeneration;
    /** 串行 worker 线程；没有活时它退出并把这里置空。 */
    private Thread worker;
    /** 只保留最新一条待跑请求。 */
    private SearchSession pending;
    /** 被新请求顶掉、还没上报的排队请求（由 worker 线程上报，避免在调用方线程重入）。 */
    private final ArrayDeque<SearchSession> superseded = new ArrayDeque<>();
    private volatile SearchSession active;
    private boolean releaseRequested;
    private boolean clearCacheRequested; // guarded by lock

    private volatile long idleTimeoutMillis = DEFAULT_IDLE_TIMEOUT_MS;
    private volatile long stopGraceMillis = STOP_GRACE_MS;
    private volatile long handshakeTimeoutMillis = STARTUP_TIMEOUT_MS;

    /**
     * 一个搜索会话：既是桥的内部状态，也是交给 UI 的 {@link StopToken}。
     *
     * <p>{@code stop()} 只置位，由工作线程发送停止命令，不等待、不起线程。
     */
    protected final class SearchSession implements StopToken {
        private final long token;
        private final SearchRequest request;
        private final EngineCallback callback;
        private final AtomicBoolean stopping = new AtomicBoolean(false);
        /** 搜索命令（{@code go} / {@code YXNBEST}）是否已经发出。 */
        private final AtomicBoolean searchStarted = new AtomicBoolean(false);
        /** 本轮自己的终局行是否已被消费。 */
        private final AtomicBoolean terminalSeen = new AtomicBoolean(false);
        /** 引擎通道是否已经不可复用（失步 / 进程死亡）。 */
        private final AtomicBoolean channelUnusable = new AtomicBoolean(false);
        private volatile boolean finished;
        private volatile boolean finishedReported;

        SearchSession(long token, SearchRequest request, EngineCallback callback) {
            this.token = token;
            this.request = request;
            this.callback = callback;
        }

        public SearchRequest request() {
            return request;
        }

        public EngineCallback callback() {
            return callback;
        }

        public boolean isStopping() {
            return stopping.get();
        }

        /** 结果是否已被丢弃（用户停止 / 已结束）。 */
        public boolean isAbandoned() {
            return stopping.get() || finished;
        }

        /** 搜索命令已发出：此后任何中断都必须排空终局行。 */
        public void markSearchStarted(boolean sent) {
            if (sent) {
                searchStarted.set(true);
            }
        }

        /** 本轮自己的终局行已消费。 */
        public void markTerminalLine() {
            terminalSeen.set(true);
        }

        /** 是否还欠一条终局行（停止/异常后需要排空）。 */
        boolean isAwaitingTerminal() {
            return searchStarted.get() && !terminalSeen.get();
        }

        /** 协议已失步，本轮的通道不能再用。 */
        public void markChannelUnusable() {
            channelUnusable.set(true);
        }

        boolean isChannelUnusable() {
            return channelUnusable.get();
        }

        void markFinished() {
            finished = true;
        }

        /** 是否已经向调用方报过最终结果（成功或失败）。 */
        public boolean isFinishedReported() {
            return finishedReported;
        }

        /** 上报进度；已停止或已结束的会话直接丢弃，不窜进新一轮。 */
        public boolean emitProgress(EngineResult result) {
            if (result == null || stopping.get() || finished) {
                return false;
            }
            callback.onProgress(result);
            return true;
        }

        /**
         * 交付最终结果（只允许一次）。被停止后的会话不再上报 —— UI 在点「停止」时
         * 已经自行复位，这里再送一次只会把界面拉回「分析结束」。
         *
         * @return 是否真的上报了
         */
        public boolean report(EngineResult result, boolean failed, String errorMessage) {
            return deliver(result, failed, errorMessage, false);
        }

        /**
         * 取消会话：即使已经 {@link #stop()} 过，也补一次唯一的收尾通知。
         *
         * <p>用于「释放引擎」（退后台/销毁）这种调用方不会再收到结果的场景：
         * {@code stop()} 本身刻意不上报（用户点停止时界面已经自行复位），
         * 但排队中或刚被撤掉的请求必须有个明确的结束，否则调用方的等待永远不释放。
         */
        void cancel(String reason) {
            stopping.set(true);
            deliver(null, true, reason, true);
        }

        private boolean deliver(EngineResult result, boolean failed, String errorMessage,
                                boolean evenIfStopped) {
            synchronized (this) {
                if (finishedReported) {
                    return false;
                }
                if (stopping.get() && !evenIfStopped) {
                    return false;
                }
                finishedReported = true;
                finished = true;
            }
            callback.onFinished(result, failed, errorMessage);
            return true;
        }

        @Override
        public void stop() {
            if (!stopping.compareAndSet(false, true)) {
                return;
            }
            // 只置位。停止命令由 worker 在它自己那一轮里发：调用方可能是 UI 线程，
            // 不能因为引擎暂时不读 stdin 而卡在 write/flush 上；而且由 worker 发
            // 也不会出现「迟到的 STOP 停掉下一轮」—— 它执行排空时才知道当前是哪一轮。
        }

        @Override
        public boolean isRunning() {
            return !finished && !stopping.get();
        }

        @Override
        public long requestToken() {
            return token;
        }
    }

    // —— 子类必须实现 ——

    /** 引擎可执行文件。 */
    protected abstract File executable();

    /** 进程工作目录（Rapfi 需要；Pikafish 可为数据目录）。 */
    protected abstract File workingDirectory();

    /** 向引擎发送「停止」命令（协议各异）。只写一行，不等待。 */
    protected abstract void sendStopCommand(EngineChannel channel);

    /** 请求引擎退出（协议各异）；随后由 {@link EngineChannel#close()} 兜底强杀。 */
    protected abstract void sendQuitCommand(EngineChannel channel);

    /**
     * 新进程的握手：只在<b>新启动</b>的进程上执行一次，负责把会清缓存的选项下发完。
     * 实现方应把等待都做成带超时的（用 {@link #awaitLine}），超时就抛 {@link IOException}。
     */
    protected abstract void handshake(EngineChannel channel, SearchRequest request) throws IOException;

    /**
     * 执行一轮搜索：只下发「本轮局面 + 搜索参数」，然后解析到终局行。
     *
     * <p>实现方必须：
     * <ol>
     *   <li>绝不发送清表命令（{@code ucinewgame} / {@code INFO SEARCH_TYPE} / {@code START} 等）；</li>
     *   <li>发出搜索命令后调用 {@link SearchSession#markSearchStarted}；</li>
     *   <li>消费终局行后调用 {@link SearchSession#markTerminalLine()} 再上报结果；</li>
     *   <li>尊重 {@link SearchSession#isAbandoned()}，一旦为真立即返回（把排空交给桥）。</li>
     * </ol>
     */
    protected abstract void runRound(EngineChannel channel, SearchSession session) throws IOException;

    /** 协议里的终局行判定，用于停止后排空旧输出。 */
    protected abstract boolean isTerminalLine(String line);

    /**
     * 配置签名：签名变化（线程/内存/棋规/棋盘尺寸）就要冷重启。
     * 返回 {@code null} 表示无论请求怎么变都可以复用进程。
     */
    protected String configSignature(SearchRequest request) {
        return null;
    }

    /**
     * 轮间就绪屏障命令；不需要屏障返回 {@code null}（Pikafish 就是这种情况，
     * {@code bestmove} 本身就是可靠的终局同步点）。
     */
    protected String readyBarrierCommand() {
        return null;
    }

    /** 屏障回应行的判定。 */
    protected boolean isBarrierResponse(String line) {
        return false;
    }

    // —— 对外 API（保持旧签名） ——

    @Override
    public final StopToken search(SearchRequest request, EngineCallback callback) {
        if (request == null) {
            throw new IllegalArgumentException("request 不能为 null");
        }
        if (callback == null) {
            throw new IllegalArgumentException("callback 不能为 null");
        }
        long token = request.requestToken() > 0 ? request.requestToken() : tokenCounter.incrementAndGet();
        SearchSession session = new SearchSession(token, request, callback);
        SearchSession toStop;
        synchronized (lock) {
            // 用户开始正式分析时，允许它接手仍在加载的同配置预热。
            // 已点过停止的启动必须回收，重试不应继承一次卡住的握手。
            if (openingOwner != null) {
                boolean compatible = openingOwner.isRunning() && !clearCacheRequested
                        && java.util.Objects.equals(configSignature(openingOwner.request()),
                                                    configSignature(request));
                openingOwner = compatible ? session : null;
            }
            if (pending != null) {
                // 排队中的旧请求还没跑：交给 worker 线程统一上报「已被取代」
                superseded.addLast(pending);
            }
            pending = session;
            toStop = active;
            // 新的搜索就是「重新开始」：撤掉上一次 shutdown 留下的释放意图，
            // 否则刚被释放过的桥会把紧随其后的第一次分析误判成「不允许发布进程」。
            releaseRequested = false;
            if (worker == null) {
                worker = new Thread(this::workerLoop, "engine-worker-" + engineId());
                worker.setDaemon(true);
                worker.start();
            }
            lock.notifyAll();
        }
        if (toStop != null && toStop != session && toStop.isRunning()) {
            // 正在跑的那一轮尽快收尾；不等待，worker 会排空旧终局行后接着跑新请求
            toStop.stop();
        }
        return session;
    }

    /** 当前是否有搜索在进行。 */
    public boolean isSearching() {
        return searching.get();
    }

    /**
     * 清空置换表：下一轮开始前释放当前进程（进程退出＝表清空），随后自动冷启动。
     * 不打断正在进行的搜索，异步生效。
     */
    @Override
    public void clearHash() {
        synchronized (lock) {
            clearCacheRequested = true;
            lock.notifyAll();
        }
    }

    /**
     * 释放常驻进程并让 worker 退出；不阻塞调用方，之后仍可再次 {@link #search}。
     *
     * <p>这里把「排队中的请求」也一并撤掉：否则退到后台以后，排队的那次分析还会
     * 拉起一个新进程。撤回与释放都在锁内决定，写管道与等待退出一律交给后台线程 ——
     * 调用方常常是 UI 线程，不能因为引擎不读 stdin 而卡住。
     */
    public void shutdown() {
        SearchSession activeSession;
        EngineChannel ch;
        EngineChannel opening;
        List<SearchSession> dropped = new ArrayList<>();
        synchronized (lock) {
            releaseRequested = true;
            releaseGeneration++;
            ch = channel;
            channel = null;
            channelSignature = null;
            // 正在握手的进程同样要能立刻回收，否则退后台时它会活到握手超时
            opening = openingChannel;
            openingChannel = null;
            openingOwner = null;
            activeSession = active;
            if (pending != null) {
                dropped.add(pending);
                pending = null;
            }
            while (!superseded.isEmpty()) {
                dropped.add(superseded.pollFirst());
            }
            if (activeSession != null) {
                dropped.add(activeSession);
            }
            lock.notifyAll();
        }
        for (SearchSession session : dropped) {
            session.cancel("引擎已释放（界面退到后台或销毁），本次分析已中止。");
        }
        if (ch != null) {
            releaseAsync(ch);
        }
        if (opening != null && opening != ch) {
            releaseAsync(opening);
        }
    }

    /**
     * 空闲释放时间（毫秒）。默认 45 秒：连续分析同一局时进程与置换表一直重用，
     * 长时间不动则归还内存。主要供测试缩短。
     */
    public void setIdleTimeoutMillis(long value) {
        if (value > 0) {
            idleTimeoutMillis = value;
        }
    }

    /** 停止后等待排空旧终局行的时间。测试可缩短。 */
    void setStopGraceMillis(long value) {
        if (value > 0) {
            stopGraceMillis = value;
        }
    }

    /** 握手（启动 + 权重加载）超时。测试可缩短。 */
    void setHandshakeTimeoutMillis(long value) {
        if (value > 0) {
            handshakeTimeoutMillis = value;
        }
    }

    /** 握手超时，供子类的 {@link #handshake} 使用。 */
    protected final long startupTimeoutMillis() {
        return handshakeTimeoutMillis;
    }

    /** 停止后等待排空的时间，供子类在轮间同步时复用。 */
    protected final long stopGraceTimeoutMillis() {
        return stopGraceMillis;
    }

    // —— worker：串行执行，队列只保留最新一条 ——

    private void workerLoop() {
        for (;;) {
            SearchSession job;
            EngineChannel toClose = null;
            List<SearchSession> cancelled;
            boolean exit = false;
            synchronized (lock) {
                for (;;) {
                    if (pending != null) {
                        break;
                    }
                    boolean idleExpired = channel != null
                            && System.currentTimeMillis() >= idleDeadline;
                    if (releaseRequested || clearCacheRequested || idleExpired) {
                        toClose = channel;
                        channel = null;
                        channelSignature = null;
                        releaseRequested = false;
                        clearCacheRequested = false;
                        break;
                    }
                    if (channel == null) {
                        break;   // 没活也没进程：线程退出，下次搜索再起
                    }
                    long waitMs = Math.max(5, idleDeadline - System.currentTimeMillis());
                    try {
                        lock.wait(waitMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        toClose = channel;
                        channel = null;
                        channelSignature = null;
                        break;
                    }
                }
                job = pending;
                pending = null;
                cancelled = new ArrayList<>(superseded);
                superseded.clear();
                if (job != null) {
                    active = job;
                    // 之后的搜索是「重新开始」：撤掉上一次释放的意图，
                    // 否则新进程会在握手结束时被误判为「已被释放」而不发布
                    releaseRequested = false;
                } else if (toClose != null || channel == null) {
                    // 先决定退出，再在锁内把 worker 置空：否则新请求会以为线程还活着而不启动
                    exit = true;
                    worker = null;
                }
            }
            if (toClose != null) {
                closeChannel(toClose);
            }
            for (SearchSession s : cancelled) {
                s.report(null, true, "已被更新的一次分析请求取代");
            }
            if (job == null) {
                if (exit) {
                    return;
                }
                continue;
            }
            runJob(job);
        }
    }

    private void runJob(SearchSession session) {
        EngineChannel ch = null;
        try {
            if (!session.isAbandoned()) {
                ch = ensureChannel(session);
                if (ch != null && !session.isAbandoned()) {
                    searching.set(true);
                    runRound(ch, session);
                }
            }
        } catch (IOException e) {
            // 这类失败的原因就是异常消息本身（权重缺失、架构不匹配、握手超时……），
            // 记消息即可；堆栈只会淹没 logcat
            Log.w(TAG, engineId() + " 启动或运行失败：" + e.getMessage());
            session.report(null, true, e.getMessage());
        } catch (RuntimeException e) {
            Log.e(TAG, engineId() + " 协议处理异常", e);
            session.report(null, true, "引擎协议处理异常：" + e.getMessage());
        } finally {
            session.markFinished();
            boolean broken = session.isChannelUnusable();
            if (ch != null && !broken && session.isAwaitingTerminal()) {
                // 被停止 / 看门狗超时 / 解析中断：旧终局行还没读走，必须排空后才能复用
                broken = !drainAfterAbort(ch, session);
            }
            if (ch != null && !broken && !ch.isAlive()) {
                broken = true;
            }
            if (!session.isFinishedReported() && !session.isStopping()) {
                // 兜底：实现方既没报错也没给结果，补一次明确的收尾通知，
                // 避免界面永远停在「分析中」。
                session.report(null, true, "引擎未给出结果（进程提前结束）");
            }
            boolean drop;
            synchronized (lock) {
                // A cancelled queued job has no channel: leave an outstanding clear for its successor.
                drop = broken || clearCacheRequested;
                if (ch != null) clearCacheRequested = false;
                if (active == session) {
                    active = null;
                }
                searching.set(false);
                if (channel != null) {
                    idleDeadline = System.currentTimeMillis() + idleTimeoutMillis;
                }
                if (drop && channel == ch) {
                    channel = null;
                    channelSignature = null;
                }
            }
            if (drop && ch != null) {
                closeChannel(ch);
            }
        }
    }

    /**
     * 确保有一条可用于本轮的通道：优先复用常驻进程；签名不符或进程已死则冷启动。
     */
    private EngineChannel ensureChannel(SearchSession session) throws IOException {
        SearchRequest request = session.request();
        String signature = configSignature(request);
        EngineChannel stale = null;
        EngineChannel current;
        long generation;
        synchronized (lock) {
            if (session.isAbandoned() || releaseRequested) return null;
            current = channel;
            boolean forceFresh = clearCacheRequested;
            clearCacheRequested = false;
            generation = releaseGeneration;
            if (current != null
                    && (forceFresh || !current.isAlive()
                            || (signature != null && !signature.equals(channelSignature)))) {
                stale = current;
                channel = null;
                channelSignature = null;
                current = null;
            }
        }
        if (stale != null) {
            Log.i(TAG, engineId() + " 配置或棋规变化，重启引擎进程以应用新设置");
            closeChannel(stale);
        }
        if (current != null) {
            return current;
        }
        EngineChannel fresh = new EngineChannel(newProcess());
        synchronized (lock) {
            // 发布之前先登记：shutdown() 要能把这个还在握手的进程直接收掉
            if (session.isAbandoned() || releaseGeneration != generation || releaseRequested) return null;
            openingChannel = fresh;
            openingOwner = session;
        }
        try {
            fresh.open();
            synchronized (lock) {
                if (releaseGeneration != generation || releaseRequested) {
                    throw new IOException("引擎已释放，取消握手");
                }
            }
            handshake(fresh, request);
        } catch (IOException | RuntimeException e) {
            synchronized (lock) {
                if (openingChannel == fresh) {
                    openingChannel = null;
                    openingOwner = null;
                }
            }
            closeChannel(fresh);
            if (session.isStopping()) return null;
            throw e;
        }
        boolean publish;
        synchronized (lock) {
            // 最后一条应答与停止可能同时发生，此时也不发布已撤销的进程。
            publish = openingChannel == fresh && openingOwner != null && openingOwner.isRunning()
                    && releaseGeneration == generation && !releaseRequested;
            if (openingChannel == fresh) {
                openingChannel = null;
                openingOwner = null;
            }
            if (publish) {
                channel = fresh;
                channelSignature = signature;
                idleDeadline = System.currentTimeMillis() + idleTimeoutMillis;
            }
        }
        if (!publish) {
            closeChannel(fresh);
            return null;
        }
        return fresh;
    }

    /** 只中断冷启动，正常轮间同步和停止后的排空仍须读完各自的应答。 */
    private boolean startupCancelled(EngineChannel ch) {
        synchronized (lock) {
            return openingChannel == ch && (openingOwner == null || !openingOwner.isRunning());
        }
    }

    /** 创建引擎进程。分开成方法便于替换实现。 */
    protected EngineProcess newProcess() {
        return new EngineProcess(executable(), workingDirectory(), null);
    }

    private void closeChannel(EngineChannel ch) {
        try {
            sendQuitCommand(ch);
        } catch (RuntimeException e) {
            Log.d(TAG, "发送退出命令失败：" + e.getMessage());
        }
        ch.close();
    }

    /**
     * 停止后回收进程：后台线程做「请求退出 + 等待 + 必要时强杀」，
     * 不占 UI 线程，也不长期挂着一个等待线程。
     */
    private void releaseAsync(EngineChannel ch) {
        Thread t = new Thread(() -> {
            try {
                sendQuitCommand(ch);
            } catch (RuntimeException e) {
                Log.d(TAG, "发送退出命令失败：" + e.getMessage());
            }
            try {
                ch.close();
            } catch (RuntimeException e) {
                Log.d(TAG, "回收引擎进程失败：" + e.getMessage());
            }
        }, "engine-release-" + engineId());
        t.setDaemon(true);
        t.start();
    }

    /**
     * 排空被中断那一轮的残留输出，直到旧终局行，再确认引擎可接收普通命令。
     *
     * @return {@code false} 表示在限定时间内没同步上；调用方应关掉进程冷重启
     */
    private boolean drainAfterAbort(EngineChannel ch, SearchSession session) {
        long deadline = System.currentTimeMillis() + stopGraceMillis;
        try {
            // 看门狗超时的场景里引擎可能还在搜：先让它收尾（重复发送无副作用）
            sendStopCommand(ch);
            while (System.currentTimeMillis() < deadline) {
                EngineChannel.Line line = ch.poll(Math.min(100,
                        Math.max(1, deadline - System.currentTimeMillis())));
                if (line == null) {
                    if (!ch.isAlive()) {
                        Log.w(TAG, engineId() + " 进程在排空阶段退出");
                        return false;
                    }
                    continue;
                }
                if (line.fromStdErr()) {
                    continue;
                }
                if (isTerminalLine(line.text())) {
                    return awaitReadyBarrier(ch, deadline);
                }
            }
        } finally {
            if (session.isAwaitingTerminal()) {
                // 无论成败，本轮的终局行都不再属于任何一轮
                session.markTerminalLine();
            }
        }
        Log.w(TAG, engineId() + " 停止后 " + stopGraceMillis
                + "ms 内未排空旧终局行，下一轮将冷启动");
        return false;
    }

    /**
     * 等引擎回到「可接收普通命令」的状态。
     *
     * <p>Rapfi 在 {@code thinking} 期间会<b>丢弃</b>非 STOP/END 的命令
     * （{@code gomocup.cpp:802-804}），而落子坐标是在锁内打印、{@code thinking=false} 在其后，
     * 所以刚收到终局行时还存在一个窗口。这里的做法是发一条无害的查询命令当屏障，
     * 没回应就有界重发；超出预算就当通道失步。
     */
    protected boolean awaitReadyBarrier(EngineChannel ch, long deadline) {
        String command = readyBarrierCommand();
        if (command == null) {
            return true;
        }
        for (int attempt = 0; attempt < BARRIER_ATTEMPTS; attempt++) {
            if (System.currentTimeMillis() >= deadline || !ch.send(command)) {
                return false;
            }
            long attemptDeadline = Math.min(deadline, System.currentTimeMillis() + BARRIER_WAIT_MS);
            while (System.currentTimeMillis() < attemptDeadline) {
                EngineChannel.Line line = ch.poll(Math.min(50,
                        Math.max(1, attemptDeadline - System.currentTimeMillis())));
                if (line == null) {
                    if (!ch.isAlive()) {
                        return false;
                    }
                    continue;
                }
                if (!line.fromStdErr() && isBarrierResponse(line.text())) {
                    return true;
                }
            }
        }
        Log.w(TAG, engineId() + " 未在限定时间内响应就绪屏障 " + command);
        return false;
    }

    /**
     * 握手用的屏障：只发<b>一次</b>，等到回应或超时。
     *
     * <p>握手阶段引擎不可能处于「思考中」，命令不会被丢弃，因此不需要重发；
     * 反过来重发会留下多余的 ACK，被下一轮的屏障误判为「引擎已空闲」。
     */
    protected boolean awaitSingleBarrier(EngineChannel ch, long deadline) {
        String command = readyBarrierCommand();
        if (command == null) {
            return true;
        }
        if (!ch.send(command)) {
            return false;
        }
        while (System.currentTimeMillis() < deadline) {
            if (startupCancelled(ch)) return false;
            EngineChannel.Line line = ch.poll(Math.min(200,
                    Math.max(1, deadline - System.currentTimeMillis())));
            if (line == null) {
                if (!ch.isAlive()) {
                    return false;
                }
                continue;
            }
            if (!line.fromStdErr() && isBarrierResponse(line.text())) {
                return true;
            }
        }
        Log.w(TAG, engineId() + " 握手期间未响应就绪屏障 " + command);
        return false;
    }

    /**
     * 停止后仍读到一行时调用：若这行正是本轮的终局行，就地<b>认掉</b>它并补做屏障。
     *
     * <p>不认掉的后果：桥会以为终局行还没来，再去排空一条永远不会出现的终止行，
     * 于是白白判定「通道失步」并冷重启（手机上要多等一次权重加载）。
     *
     * @return {@code true} 表示调用方可以直接结束本轮
     */
    protected boolean consumeAbandonedLine(EngineChannel ch, SearchSession session,
                                           EngineChannel.Line line) {
        if (line == null || line.fromStdErr() || !isTerminalLine(line.text())) {
            return false;
        }
        session.markTerminalLine();
        if (!awaitReadyBarrier(ch, System.currentTimeMillis() + stopGraceMillis)) {
            session.markChannelUnusable();
        }
        return true;
    }

    /**
     * 阻塞等待一条<b>整行精确等于</b> {@code token} 的输出（握手用）。
     *
     * @return {@code null} 表示等到；否则是可读的失败原因
     */
    protected String awaitLine(EngineChannel ch, String token, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        List<String> seen = new ArrayList<>();
        while (true) {
            if (startupCancelled(ch)) return "引擎启动已取消";
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) {
                return "等待 " + token + " 超时（" + timeoutMillis + "ms）。引擎输出：" + summarize(seen);
            }
            EngineChannel.Line line = ch.poll(Math.min(200, Math.max(1, remaining)));
            if (line == null) {
                if (!ch.isAlive() && ch.exitCode() != Integer.MIN_VALUE) {
                    return "引擎在等待 " + token + " 期间退出（退出码 " + ch.exitCode() + "）。"
                            + "常见原因：权重缺失或损坏、二进制与设备架构不匹配。引擎输出："
                            + summarize(seen);
                }
                continue;
            }
            if (line.fromStdErr()) {
                continue;
            }
            String text = line.text().trim();
            if (seen.size() < 20) {
                seen.add(text);
            }
            // 精确整行匹配：不做 endsWith 之类的宽松判断，免得把回显或错误文本当成握手成功
            if (token.equals(text)) {
                return null;
            }
            if (text.startsWith("ERROR")) {
                return "引擎报告错误：" + text;
            }
        }
    }

    private static String summarize(List<String> seen) {
        return seen.isEmpty() ? "（无输出）" : String.join(" | ", seen);
    }
}
