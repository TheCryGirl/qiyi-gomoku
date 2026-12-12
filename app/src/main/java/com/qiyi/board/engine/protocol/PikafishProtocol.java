package com.qiyi.board.engine.protocol;

import com.qiyi.board.engine.EngineResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Pikafish（Stockfish 系）UCI 输出解析器。纯 Java，可单测。
 *
 * <p>输出格式来自源码实证：
 * <ul>
 *   <li>info 行：{@code src/uci.cpp:637-659}
 *       {@code info depth <d> seldepth <sd> multipv <k> score cp|mate <v> [lowerbound|upperbound]
 *       [wdl ...] nodes <n> nps <x> hashfull <h> tbhits <t> time <ms> pv <moves...>}</li>
 *   <li>bestmove：{@code src/uci.cpp:673-678} {@code bestmove <move> [ponder <move>]}</li>
 *   <li>{@code score cp} 的视角是<b>行棋方</b>（{@code src/search.cpp} 递归取负）。</li>
 * </ul>
 *
 * <p>解析器<b>只做取值</b>：缺失字段留 {@link EngineResult#UNKNOWN}，绝不补零或推算。
 */
public final class PikafishProtocol {

    /** 一次解析结果：info 行给出候选，bestmove 行给出终局着法。 */
    public static final class Parsed {
        private final EngineResult info;
        private final String bestMove;
        private final String ponder;
        private final boolean isBestMoveLine;
        private final String errorLine;

        private Parsed(EngineResult info, String bestMove, String ponder,
                       boolean isBestMoveLine, String errorLine) {
            this.info = info;
            this.bestMove = bestMove;
            this.ponder = ponder;
            this.isBestMoveLine = isBestMoveLine;
            this.errorLine = errorLine;
        }

        /** info 行的解析结果；非 info 行为 {@code null}。 */
        public EngineResult info() {
            return info;
        }

        public String bestMove() {
            return bestMove;
        }

        public String ponder() {
            return ponder;
        }

        public boolean isBestMoveLine() {
            return isBestMoveLine;
        }

        public String errorLine() {
            return errorLine;
        }
    }

    private PikafishProtocol() {
    }

    /**
     * 解析一行。无法识别的行返回 {@code null}（调用方可原样展示）。
     *
     * @param line            引擎的一行输出（不含换行）
     * @param requestToken    本次搜索的序号，原样写入结果用于丢弃过期输出
     */
    public static Parsed parseLine(String line, long requestToken) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("bestmove")) {
            String[] parts = trimmed.split("\\s+");
            String best = parts.length > 1 ? parts[1] : null;
            String ponder = null;
            for (int i = 2; i + 1 < parts.length; i++) {
                if ("ponder".equals(parts[i])) {
                    ponder = parts[i + 1];
                    break;
                }
            }
            EngineResult result = EngineResult.builder(requestToken)
                    .finalResult(true)
                    .bestMove(best)
                    .rawLine(trimmed)
                    .build();
            return new Parsed(result, best, ponder, true, null);
        }
        if (trimmed.startsWith("info string")) {
            return new Parsed(null, null, null, false, trimmed.substring("info string".length()).trim());
        }
        if (!trimmed.startsWith("info")) {
            return null;
        }

        // 只有带 pv 的 info 行才是候选行；currmove 进度行不带 pv，跳过
        String[] tokens = trimmed.split("\\s+");
        EngineResult.Builder b = EngineResult.builder(requestToken).rawLine(trimmed);
        List<String> pv = new ArrayList<>();
        boolean sawPv = false;
        int i = 1;
        while (i < tokens.length) {
            String key = tokens[i];
            switch (key) {
                case "depth":
                    b.depth(parseInt(tokens, i + 1));
                    i += 2;
                    break;
                case "seldepth":
                    b.selDepth(parseInt(tokens, i + 1));
                    i += 2;
                    break;
                case "multipv":
                    b.multiPvIndex(parseInt(tokens, i + 1));
                    i += 2;
                    break;
                case "nodes":
                    b.nodes(parseLong(tokens, i + 1));
                    i += 2;
                    break;
                case "time":
                    b.timeMillis(parseLong(tokens, i + 1));
                    i += 2;
                    break;
                case "score":
                    // score cp <v> | score mate <v>；不读取 bound（lowerbound/upperbound）
                    if (i + 2 < tokens.length) {
                        String kind = tokens[i + 1];
                        int value = parseInt(tokens, i + 2);
                        if (value != EngineResult.UNKNOWN) {
                            if ("cp".equals(kind)) {
                                b.score(value, EngineResult.ScoreKind.PIKAFISH_CP);
                            } else if ("mate".equals(kind)) {
                                b.score(value, EngineResult.ScoreKind.PIKAFISH_MATE);
                            }
                        }
                    }
                    i += 3;
                    break;
                case "wdl":
                    // 形如 wdl <w> <d> <l>，本 App 不使用，跳过三个数字
                    i += 4;
                    break;
                case "pv":
                    sawPv = true;
                    for (int j = i + 1; j < tokens.length; j++) {
                        pv.add(tokens[j]);
                    }
                    i = tokens.length;
                    break;
                default:
                    // nps / hashfull / tbhits / currmove / currmovenumber / lowerbound / upperbound 等
                    i += 1;
                    break;
            }
        }
        if (!sawPv) {
            return null;
        }
        b.principalVariation(pv);
        return new Parsed(b.build(), null, null, false, null);
    }

    private static int parseInt(String[] tokens, int index) {
        if (index < 0 || index >= tokens.length) {
            return EngineResult.UNKNOWN;
        }
        try {
            return Integer.parseInt(tokens[index]);
        } catch (NumberFormatException e) {
            return EngineResult.UNKNOWN;
        }
    }

    private static long parseLong(String[] tokens, int index) {
        if (index < 0 || index >= tokens.length) {
            return EngineResult.UNKNOWN;
        }
        try {
            return Long.parseLong(tokens[index]);
        } catch (NumberFormatException e) {
            return EngineResult.UNKNOWN;
        }
    }

    // —— 对外命令构造（全部依据 docs/engine-integration.md 的确证结论）——

    public static String uci() {
        return "uci";
    }

    public static String isReady() {
        return "isready";
    }

    public static String uciNewGame() {
        return "ucinewgame";
    }

    public static String quit() {
        return "quit";
    }

    /** 停止搜索（{@code src/uci.cpp:113-114} → {@code engine.stop()}）。 */
    public static String stop() {
        return "stop";
    }

    public static String setOption(String name, String value) {
        return "setoption name " + name + " value " + value;
    }

    public static String setOptionButton(String name) {
        return "setoption name " + name;
    }

    /**
     * 设定局面。象棋用标准 UCI 走法列表；
     * 本 App 只摆棋不记谱，因此 {@code moves} 为空、只发 FEN。
     */
    public static String position(String fen) {
        return "position fen " + fen;
    }

    /** 按深度搜索。 */
    public static String goDepth(int depth) {
        return "go depth " + depth;
    }

    /** 按时间搜索（毫秒）。 */
    public static String goMovetime(int millis) {
        return "go movetime " + millis;
    }
}
