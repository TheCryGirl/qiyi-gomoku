package com.qiyi.board.engine;

import com.qiyi.board.model.Piece;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 引擎一次搜索中上报的结果。字段全部来自引擎真实输出；
 * 引擎没有上报的字段必须保持 {@link #UNKNOWN}，不得推算或填充。
 *
 * <p><b>不可变</b>：构造时对 PV 做防御性复制。解析器通常复用一个可变列表来减少分配，
 * 若直接把那个列表交出去，异步过程中会被下一次解析覆盖，界面就会读到错乱的 PV。
 *
 * <p><b>分值量纲分开</b>：{@link ScoreKind} 说明这个数字到底是什么。
 * Pikafish 给的是厘兵（{@code cp}）或杀棋步数；Rapfi 给的是它自己的评估值
 * （可能带 {@code -M} 杀棋标记），两者<b>不是同一量纲</b>，不得互相比大小或换算。
 */
public final class EngineResult {

    /** 引擎未上报该数值时的占位值。 */
    public static final int UNKNOWN = Integer.MIN_VALUE;

    /** 引擎未上报胜率时的占位值。 */
    public static final double UNKNOWN_WIN_RATE = Double.NaN;

    /** 分值的来源与量纲。 */
    public enum ScoreKind {
        /** 引擎未给分值。 */
        NONE,
        /**
         * Pikafish 的 {@code score cp}：厘兵，视角为<b>行棋方</b>。
         * 依据：{@code src/search.cpp} 的 PVS 递归全部取负
         * （如 {@code value = -search<NonPV>(pos, ...)}），故根节点 value 相对当前行棋方。
         */
        PIKAFISH_CP,
        /** Pikafish 的 {@code score mate}：还有多少步将死，正数表示行棋方胜。 */
        PIKAFISH_MATE,
        /** Rapfi 的 {@code INFO EVAL}：Rapfi 自己的评估值，量纲由引擎内部定义，不等于厘兵。 */
        RAPFI_EVAL,
        /** Rapfi 的 {@code -M} 杀棋标记。 */
        RAPFI_MATE
    }

    private final long requestToken;
    private final int depth;
    private final int selDepth;
    /** 候选序号（UCI multipv / Rapfi PV 序号），从 1 开始；未知为 {@link #UNKNOWN}。 */
    private final int multiPvIndex;
    private final int scoreValue;
    private final ScoreKind scoreKind;
    private final long nodes;
    private final long timeMillis;
    /** Rapfi 自报胜率，范围 0..1；未上报为 {@link #UNKNOWN_WIN_RATE}。 */
    private final double winRate;
    private final Piece.Kind winRateSide;
    private final boolean balancedMove;
    private final List<String> principalVariation;
    private final boolean finalResult;
    private final String bestMove;
    private final String rawLine;

    private EngineResult(Builder b) {
        this.requestToken = b.requestToken;
        this.depth = b.depth;
        this.selDepth = b.selDepth;
        this.multiPvIndex = b.multiPvIndex;
        this.scoreValue = b.scoreValue;
        this.scoreKind = b.scoreKind;
        this.nodes = b.nodes;
        this.timeMillis = b.timeMillis;
        this.winRate = b.winRate;
        this.winRateSide = b.winRateSide;
        this.balancedMove = b.balancedMove;
        // 防御性复制：绝不让调用方与解析器共享同一个可变列表
        this.principalVariation = Collections.unmodifiableList(new ArrayList<>(b.principalVariation));
        this.finalResult = b.finalResult;
        this.bestMove = b.bestMove;
        this.rawLine = b.rawLine;
    }

    public long requestToken() {
        return requestToken;
    }

    public int depth() {
        return depth;
    }

    public int selDepth() {
        return selDepth;
    }

    public int multiPvIndex() {
        return multiPvIndex;
    }

    /** 分值本体；含义由 {@link #scoreKind()} 决定。未知为 {@link #UNKNOWN}。 */
    public int scoreValue() {
        return scoreValue;
    }

    public ScoreKind scoreKind() {
        return scoreKind;
    }

    public long nodes() {
        return nodes;
    }

    public long timeMillis() {
        return timeMillis;
    }

    /** Rapfi 自报胜率（0..1）；未上报为 {@link #UNKNOWN_WIN_RATE}。 */
    public double winRate() {
        return winRate;
    }

    /** The color whose odds Rapfi reported; null when the calling context is unknown. */
    public Piece.Kind winRateSide() {
        return winRateSide;
    }

    /** True if the estimate describes choosing this move to keep the game balanced. */
    public boolean balancedMove() {
        return balancedMove;
    }

    public boolean hasWinRate() {
        return !Double.isNaN(winRate);
    }

    /** 胜率文本，例如 {@code 52.3%}；没有上报时返回「—」。 */
    public String winRateText() {
        if (!hasWinRate()) {
            return "—";
        }
        return String.format(java.util.Locale.CHINA, "%.1f%%", winRate * 100.0);
    }

    /** 引擎给出的主要变化（可能为空）。返回不可变列表。 */
    public List<String> principalVariation() {
        return principalVariation;
    }

    /** 是否为该次搜索的最终结论（UCI {@code bestmove} / Rapfi 落子行）。 */
    public boolean finalResult() {
        return finalResult;
    }

    /** 引擎最终落子（UCI 着法文本或 Rapfi {@code x,y}），未知为 {@code null}。 */
    public String bestMove() {
        return bestMove;
    }

    /** 原始输出行，便于界面展示与排错；不修改、不美化。 */
    public String rawLine() {
        return rawLine;
    }

    /** 供界面显示的分值文本；量纲不同则写法不同，不做任何换算。 */
    public String scoreText() {
        if (scoreValue == UNKNOWN || scoreKind == ScoreKind.NONE) {
            return "—";
        }
        switch (scoreKind) {
            case PIKAFISH_CP:
                return scoreValue + " cp（行棋方视角）";
            case PIKAFISH_MATE:
                return "将死 " + scoreValue + " 步";
            case RAPFI_EVAL:
                return "评估 " + scoreValue;
            case RAPFI_MATE:
                return "杀棋 " + scoreValue;
            default:
                return "—";
        }
    }

    public static Builder builder(long requestToken) {
        return new Builder(requestToken);
    }

    /** 结果构造器。 */
    public static final class Builder {
        private final long requestToken;
        private int depth = UNKNOWN;
        private int selDepth = UNKNOWN;
        private int multiPvIndex = UNKNOWN;
        private int scoreValue = UNKNOWN;
        private ScoreKind scoreKind = ScoreKind.NONE;
        private long nodes = UNKNOWN;
        private long timeMillis = UNKNOWN;
        private double winRate = UNKNOWN_WIN_RATE;
        private Piece.Kind winRateSide;
        private boolean balancedMove;
        private List<String> principalVariation = Collections.emptyList();
        private boolean finalResult;
        private String bestMove;
        private String rawLine = "";

        private Builder(long requestToken) {
            this.requestToken = requestToken;
        }

        public Builder depth(int value) {
            this.depth = value;
            return this;
        }

        public Builder selDepth(int value) {
            this.selDepth = value;
            return this;
        }

        public Builder multiPvIndex(int value) {
            this.multiPvIndex = value;
            return this;
        }

        public Builder score(int value, ScoreKind kind) {
            this.scoreValue = value;
            this.scoreKind = kind == null ? ScoreKind.NONE : kind;
            return this;
        }

        public Builder nodes(long value) {
            this.nodes = value;
            return this;
        }

        public Builder timeMillis(long value) {
            this.timeMillis = value;
            return this;
        }

        public Builder winRate(double value) {
            this.winRate = value;
            return this;
        }

        public Builder winRateContext(Piece.Kind side, boolean balance) {
            this.winRateSide = side;
            this.balancedMove = balance;
            return this;
        }

        public Builder principalVariation(List<String> value) {
            this.principalVariation = value == null ? Collections.emptyList() : value;
            return this;
        }

        public Builder finalResult(boolean value) {
            this.finalResult = value;
            return this;
        }

        public Builder bestMove(String value) {
            this.bestMove = value;
            return this;
        }

        public Builder rawLine(String value) {
            this.rawLine = value == null ? "" : value;
            return this;
        }

        public EngineResult build() {
            return new EngineResult(this);
        }
    }
}
