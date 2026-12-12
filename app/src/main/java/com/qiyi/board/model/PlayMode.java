package com.qiyi.board.model;

/**
 * 对局模式：自由摆棋 vs 规则对局。
 *
 * <p>自由摆棋允许任意摆放和移动棋子（分析工具模式），
 * 规则对局强制走子规则和轮次交替（对局模式）。
 */
public enum PlayMode {
    /** 自由摆棋：不检查走子规则，允许同色连走，用于复盘分析。 */
    FREE_SETUP("自由摆棋"),

    /** 规则对局：严格走子规则，强制轮次交替，用于正式对局。 */
    RULE_BASED("规则对局");

    private final String label;

    PlayMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
