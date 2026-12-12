package com.qiyi.board.engine.protocol;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.Piece;

import java.util.ArrayList;
import java.util.List;

/**
 * Rapfi（Piskvork / Yixin-Board 扩展）输出解析器。纯 Java，可单测。
 *
 * <p>关键事实（全部有源码出处，见 docs/engine-integration.md 与 gomocup 取证）：
 * <ul>
 *   <li><b>结构化多 PV 组</b>：{@code searchoutput.cpp:112-126} 与 {@code :177-194} 逐条打印
 *       {@code INFO PV <idx>} → {@code NUMPV} → ({@code DEPTH}) → {@code SELDEPTH} →
 *       {@code TOTALNODES}/{@code TOTALTIME} → {@code EVAL} → {@code BESTLINE}
 *       → 最后 {@code INFO PV DONE} 收尾。{@code idx} 是 <b>0 起</b>，本类转成 1 起。
 *       因此<b>不需要</b>去解析人类可读的 MESSAGE 行。</li>
 *   <li>触发条件：{@code INFO SHOW_DETAIL} 必须带 {@code INFO_DETAIL}(0b10) 位，
 *       即值 2 或 3（{@code searchcommon.h:124-129}、{@code gomocup.cpp:262}）。
 *       只发 1（REALTIME）不会输出这些行。</li>
 *   <li>{@code BESTLINE} 是 {@code x,y} 坐标列表（{@code iohelper.cpp:154-158} + {@code :160-170}），
 *       不是 UCI 着法串。</li>
 *   <li>最终落子是<b>裸坐标行</b>（{@code gomocup.cpp:70}），不是 {@code bestmove}。</li>
 *   <li>{@code EVAL} 是 Rapfi 自己的评估值，<b>不是厘兵</b>；{@code -M} 前缀表示杀棋
 *       （{@code iohelper.cpp:140} 附近）。</li>
 * </ul>
 *
 * <p>{@code INFO PV DONE} 表示一条候选已完整输出，调用方此时才能发布不可变结果 ——
 * 避免把只填了一半的候选交出去。
 */
public final class RapfiProtocol {

    /** 一行解析结果。 */
    public static final class Parsed {
        private final EngineResult result;
        private final boolean pvGroupDone;
        private final boolean isFinalMove;
        private final String finalMove;
        private final String errorLine;

        private Parsed(EngineResult result, boolean pvGroupDone, boolean isFinalMove,
                       String finalMove, String errorLine) {
            this.result = result;
            this.pvGroupDone = pvGroupDone;
            this.isFinalMove = isFinalMove;
            this.finalMove = finalMove;
            this.errorLine = errorLine;
        }

        /** 该行携带的候选数据；不是 INFO 行则为 {@code null}。 */
        public EngineResult result() {
            return result;
        }

        /** 该行是否为 {@code INFO PV DONE}（一条候选结束，可以发布）。 */
        public boolean isPvGroupDone() {
            return pvGroupDone;
        }

        public boolean isFinalMove() {
            return isFinalMove;
        }

        public String finalMove() {
            return finalMove;
        }

        public String errorLine() {
            return errorLine;
        }
    }

    /** {@code INFO SHOW_DETAIL} 取值：只开详情（PV 组）。 */
    public static final int SHOW_DETAIL_ONLY = 2;
    /** {@code INFO SHOW_DETAIL} 取值：实时 + 详情。 */
    public static final int SHOW_DETAIL_AND_REALTIME = 3;

    private final Piece.Kind winRateSide;
    private final boolean balancedMove;

    public RapfiProtocol() {
        this(null, false);
    }

    public RapfiProtocol(Piece.Kind winRateSide, boolean balancedMove) {
        this.winRateSide = winRateSide;
        this.balancedMove = balancedMove;
    }

    private final List<String> bestline = new ArrayList<>();
    private int pendingPvIndex = EngineResult.UNKNOWN;
    private int pendingNumPv = EngineResult.UNKNOWN;
    private int pendingDepth = EngineResult.UNKNOWN;
    private int pendingSelDepth = EngineResult.UNKNOWN;
    private long pendingTotalNodes = EngineResult.UNKNOWN;
    private long pendingTotalTime = EngineResult.UNKNOWN;
    private int pendingEval = EngineResult.UNKNOWN;
    private EngineResult.ScoreKind pendingEvalKind = EngineResult.ScoreKind.NONE;
    /** Rapfi 自报胜率（0..1）；本组还没出现时为 NaN。 */
    private double pendingWinRate = EngineResult.UNKNOWN_WIN_RATE;

    /**
     * 解析一行并累积候选状态。
     * <p>返回 {@code null} 表示该行与本协议无关（例如 MESSAGE 行），调用方可忽略或原样展示。
     */
    public Parsed parseLine(String line, long requestToken) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return null;
        }

        if (trimmed.startsWith("INFO ")) {
            return parseInfoLine(trimmed, requestToken);
        }

        if (trimmed.startsWith("ERROR")) {
            return new Parsed(null, false, false, null, trimmed);
        }
        if (trimmed.startsWith("MESSAGE")) {
            // 人类可读行（含 NORMAL 模式的多候选列表）；结构化数据已由 INFO 组提供，故忽略
            return null;
        }

        // 落子行：裸坐标 "x,y"（可能两枚：SWAP2 双落，故最多两个坐标）
        if (isCoordinateLine(trimmed)) {
            return new Parsed(null, false, true, trimmed, null);
        }
        return null;
    }

    private Parsed parseInfoLine(String line, long requestToken) {
        String body = line.substring("INFO ".length()).trim();
        int space = body.indexOf(' ');
        String key = space < 0 ? body : body.substring(0, space);
        String value = space < 0 ? "" : body.substring(space + 1).trim();

        switch (key) {
            case "PV":
                if ("DONE".equalsIgnoreCase(value)) {
                    return buildDone(requestToken);
                }
                pendingPvIndex = parseInt(value, EngineResult.UNKNOWN);
                bestline.clear();
                return null;
            case "NUMPV":
                pendingNumPv = parseInt(value, EngineResult.UNKNOWN);
                return null;
            case "DEPTH":
                pendingDepth = parseInt(value, EngineResult.UNKNOWN);
                return null;
            case "SELDEPTH":
                pendingSelDepth = parseInt(value, EngineResult.UNKNOWN);
                return null;
            case "TOTALNODES":
                pendingTotalNodes = parseLong(value, EngineResult.UNKNOWN);
                return null;
            case "TOTALTIME":
                pendingTotalTime = parseLong(value, EngineResult.UNKNOWN);
                return null;
            case "EVAL":
                // Value 的 operator<<（iohelper.cpp:120-143）可能输出：
                //   VAL_NONE / VAL_INF / -VAL_INF / +M* / -M* / +M3 / -M3 / 普通整数
                // 因此绝不能用 Integer.parseInt 直接怼，否则异常会中断整轮搜索。
                parseEval(value);
                return null;
            case "BESTLINE":
                bestline.clear();
                if (!value.isEmpty()) {
                    for (String coord : value.split("\\s+")) {
                        if (!coord.isEmpty()) {
                            bestline.add(coord);
                        }
                    }
                }
                return null;
            case "WINRATE":
                // searchoutput.cpp:122 输出 Evaluation::valueToWinRate，范围 0..1；
                // 只接受可解析的有限数，绝不猜值。
                pendingWinRate = parseWinRate(value);
                return null;
            default:
                // NODES / SPEED / WINRATE / DRAWRATE / PRIOR / STDEV / LCBVALUE / HASHFULL 等
                // 本 App 当前不展示；一律忽略而不是猜测其含义
                return null;
        }
    }

    private Parsed buildDone(long requestToken) {
        // PV DONE：此刻才把累积状态固化成不可变结果
        int index1Based = pendingPvIndex == EngineResult.UNKNOWN
                ? EngineResult.UNKNOWN : pendingPvIndex + 1;
        EngineResult result = EngineResult.builder(requestToken)
                .multiPvIndex(index1Based)
                .depth(pendingDepth)
                .selDepth(pendingSelDepth)
                .score(pendingEval, pendingEvalKind)
                .nodes(pendingTotalNodes)
                .timeMillis(pendingTotalTime)
                .winRate(pendingWinRate)
                .winRateContext(winRateSide, balancedMove)
                // 复制一份交给结果对象（EngineResult 内部还会再复制一次）
                .principalVariation(new ArrayList<>(bestline))
                .rawLine("INFO PV " + pendingPvIndex + " ... DONE")
                .build();

        pendingPvIndex = EngineResult.UNKNOWN;
        pendingNumPv = EngineResult.UNKNOWN;
        pendingDepth = EngineResult.UNKNOWN;
        pendingSelDepth = EngineResult.UNKNOWN;
        pendingTotalNodes = EngineResult.UNKNOWN;
        pendingTotalTime = EngineResult.UNKNOWN;
        pendingEval = EngineResult.UNKNOWN;
        pendingEvalKind = EngineResult.ScoreKind.NONE;
        pendingWinRate = EngineResult.UNKNOWN_WIN_RATE;
        bestline.clear();

        return new Parsed(result, true, false, null, null);
    }

    /** 上一次 {@code NUMPV} 报告的值，未见过为 {@link EngineResult#UNKNOWN}。 */
    public int lastNumPv() {
        return pendingNumPv;
    }

    /** EVAL 的原始文本（例如 {@code +M3} / {@code VAL_INF}），供界面原样展示。 */
    private String pendingEvalRaw = "";

    /**
     * 解析 Rapfi 的 EVAL 值。覆盖 {@code iohelper.cpp:120-143} 的全部输出形态，
     * 任何无法识别的形态都退化为「无数值 + 保留原始文本」，绝不抛异常。
     */
    private void parseEval(String raw) {
        pendingEvalRaw = raw;
        pendingEval = EngineResult.UNKNOWN;
        pendingEvalKind = EngineResult.ScoreKind.NONE;
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String v = raw.trim();
        if ("VAL_NONE".equals(v)) {
            return;
        }
        if ("VAL_INF".equals(v) || "+VAL_INF".equals(v) || "-VAL_INF".equals(v)) {
            // 无穷值：不给出可比较的数字，只保留原文
            pendingEvalKind = EngineResult.ScoreKind.RAPFI_EVAL;
            return;
        }
        if (v.startsWith("+M") || v.startsWith("-M")) {
            pendingEvalKind = EngineResult.ScoreKind.RAPFI_MATE;
            String rest = v.substring(2);
            if ("*".equals(rest)) {
                // 来自数据库的杀棋分数，没有步数可展示
                return;
            }
            try {
                int steps = Integer.parseInt(rest);
                pendingEval = v.startsWith("-") ? -steps : steps;
            } catch (NumberFormatException e) {
                // 形态超出预期：保留 kind 与原文，数值留 UNKNOWN，不中断搜索
                pendingEval = EngineResult.UNKNOWN;
            }
            return;
        }
        try {
            pendingEval = Integer.parseInt(v);
            pendingEvalKind = EngineResult.ScoreKind.RAPFI_EVAL;
        } catch (NumberFormatException e) {
            // 未知形态：不猜测其含义
            pendingEvalKind = EngineResult.ScoreKind.NONE;
        }
    }

    /** EVAL 的原始文本，用于在数值无法解析时仍能如实展示引擎输出。 */
    public String lastEvalRaw() {
        return pendingEvalRaw;
    }

    /**
     * 是否是引擎的落子行（裸坐标 {@code "x,y"}，可能两枚 {@code "x,y x,y"}）。
     *
     * <p>公开是因为桥接层要用它判定「本轮终局行」—— 停止后据此排空旧输出。
     */
    public static boolean isCoordinateLine(String line) {
        if (line == null || line.isEmpty()) {
            return false;
        }
        // 形如 "7,7" 或 "7,7 8,8"
        for (String token : line.split("\\s+")) {
            String[] xy = token.split(",");
            if (xy.length != 2) {
                return false;
            }
            try {
                Integer.parseInt(xy[0].trim());
                Integer.parseInt(xy[1].trim());
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return !line.isEmpty();
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 胜率只接受 [0,1] 内的有限数；越界或不可解析都按「未上报」处理，不钳位、不猜。 */
    private static double parseWinRate(String value) {
        try {
            double rate = Double.parseDouble(value.trim());
            if (Double.isNaN(rate) || Double.isInfinite(rate) || rate < 0.0 || rate > 1.0) {
                return EngineResult.UNKNOWN_WIN_RATE;
            }
            return rate;
        } catch (NumberFormatException e) {
            return EngineResult.UNKNOWN_WIN_RATE;
        }
    }

    // —— 命令构造（依据 gomocup.cpp 取证）——

    /** 棋盘尺寸（{@code gomocup.cpp:456-471}）。 */
    public static String start(int boardSize) {
        return "START " + boardSize;
    }

    /** 让引擎在 GUI 模式自报容量（{@code :143-151}）。 */
    public static String yxShowInfo() {
        return "YXSHOWINFO";
    }

    public static String infoRule(int rule) {
        return "INFO RULE " + rule;
    }

    /** 线程数（{@code :296-302}）。 */
    public static String infoThreadNum(int threads) {
        return "INFO THREAD_NUM " + threads;
    }

    /**
     * Hash 大小。<b>单位是 KiB</b>，证据 {@code gomocup.cpp:192-194}：
     * {@code MAX_MEMORY} 与 {@code HASH_SIZE} 共用同一分支，{@code size_t maxMemSizeKB = val;}，
     * 只有 {@code MAX_MEMORY} 才会做 {@code val >> 10} 的字节→KiB 换算。
     * 因此 128 MB 必须发 {@code INFO HASH_SIZE 131072}。
     */
    public static String infoHashSizeKib(int kib) {
        return "INFO HASH_SIZE " + kib;
    }

    /**
     * {@code MAX_MEMORY} 的分支会把参数当<b>字节</b>（{@code val >> 10} 转 KiB），
     * 因此这里按字节发。两种单位不能混用，本类分别提供两个方法以免写错。
     */
    public static String infoMaxMemoryBytes(long bytes) {
        return "INFO MAX_MEMORY " + bytes;
    }

    /** 搜索深度上限（{@code :245-247}）。 */
    public static String infoMaxDepth(int depth) {
        return "INFO MAX_DEPTH " + depth;
    }

    /**
     * 起始深度（{@code :248-250}）。默认 2（{@code searchcommon.h:137}），
     * 因此要让深度 1 真正生效，必须先发 {@code INFO START_DEPTH 1}。
     */
    public static String infoStartDepth(int depth) {
        return "INFO START_DEPTH " + depth;
    }

    /** 单步限时，毫秒（{@code :173-178}）。 */
    public static String infoTimeoutTurn(int millis) {
        return "INFO TIMEOUT_TURN " + millis;
    }

    /**
     * 输出详略：{@code 2} = 仅详情（含结构化 PV 组），{@code 3} = 实时 + 详情。
     * 只发 1 不会输出 PV 组（{@code searchcommon.h:124-129}）。
     */
    public static String infoShowDetail(int mode) {
        return "INFO SHOW_DETAIL " + mode;
    }

    /** 固定搜索器为 AB，保证 {@code MAX_DEPTH} 生效（MCTS 不看 maxDepth，见取证 §2.2.1）。 */
    public static String infoSearchType(String name) {
        return "INFO SEARCH_TYPE " + name;
    }

    /** AB 搜索器名称，证据 {@code searchengine.cpp:121} {@code DefaultSearcherName = "alphabeta"}。 */
    public static String searchTypeAlphaBeta() {
        return infoSearchType("alphabeta");
    }

    /** 载入局面但<b>不</b>开始思考（{@code :843} → {@code getPosition(false)}）。 */
    public static String yxBoard() {
        return "YXBOARD";
    }

    /** 局面序列结束标记（{@code :530}）。 */
    public static String done() {
        return "DONE";
    }

    /**
     * 要求 n 条候选并开始思考（{@code :621-625}）。
     * <b>顺序很重要</b>：{@code BOARD/YXBOARD} 会在 {@code getPosition} 里把
     * {@code options.multiPV} 重置为 1（{@code :518}），因此不能先发 {@code BOARD} 再发本命令 ——
     * 那会撞上 {@code :804}「思考中到达的其它命令被直接丢弃」。
     */
    public static String yxNBest(int count) {
        return "YXNBEST " + count;
    }

    /** 仅在根节点选一手趋近均衡，其后仍按双方各走强手搜索。 */
    public static String yxBalanceOne() {
        return "YXBALANCEONE 0";
    }

    public static String yxBlockReset() {
        return "YXBLOCKRESET";
    }

    public static String yxBlock(List<String> moves) {
        return "YXBLOCK " + String.join(" ", moves) + " DONE";
    }

    /** 停止思考（{@code :803}）。 */
    public static String stop() {
        return "STOP";
    }

    /** 结束（{@code :802}）。 */
    public static String end() {
        return "END";
    }

    public static String restart() {
        return "RESTART";
    }

    /** 清空置换表（{@code :385-389}）。 */
    public static String clearHash() {
        return "YXHASHCLEAR";
    }
}
