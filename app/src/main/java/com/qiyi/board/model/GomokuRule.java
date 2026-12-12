package com.qiyi.board.model;

/**
 * 五子棋规则模式：无禁手（Freestyle）与有禁手（连珠 Renju）。
 */
public enum GomokuRule {
    /** 无禁手：五连及以上均算胜，黑白均无禁手限制。Gomocup INFO RULE 0。 */
    FREESTYLE("无禁手", 0),

    /** 有禁手（连珠）：黑棋禁长连、双四、双三；成五优先；白棋无禁手且长连算胜。Gomocup INFO RULE 4。 */
    RENJU("有禁手", 4);

    private final String label;
    private final int rapfiRuleCode;

    GomokuRule(String label, int rapfiRuleCode) {
        this.label = label;
        this.rapfiRuleCode = rapfiRuleCode;
    }

    public String label() {
        return label;
    }

    public int rapfiRuleCode() {
        return rapfiRuleCode;
    }

    public boolean isRenju() {
        return this == RENJU;
    }
}
