package com.qiyi.board.model;

/**
 * 五子棋比赛开局模式。
 *
 * <p>{@link #rapfiRuleCode()} 是下发给 Rapfi 引擎的 Gomocup {@code INFO RULE} 取值：
 * 无禁手为 {@code 0}，其余比赛开局一律按连珠规则（{@code 4}）上报。
 *
 * <p>{@link #hasOpening()} 区分「有开局流程」与「直接对局」两类：
 * {@link #SWAP2}、{@link #RIF_THREE_SWAP_FIVE_TWO}、{@link #TARAGUCHI_10}、{@link #SOOSORV_8}
 * 需要 {@link OpeningFlow} 接管落子。
 *
 * <p>纯 Java，不依赖 Android，可直接在 JVM 单元测试中验证。
 */
public enum OpeningMode {

    /** 无禁手（Freestyle），无开局约束。 */
    FREESTYLE("无禁手", 0),

    /** 有禁手（连珠 Renju），无开局约束，禁手由 {@link RenjuReferee} 判定。 */
    RENJU("有禁手", 4),

    /** Swap2（两手交换）：先手摆黑、白、黑三子，后手可选执黑、执白或追加两子，再由先手选色。
     *  正式对局按无禁手（恰五胜、长连不算胜）。 */
    SWAP2("两手交换", 0),

    /** RIF：三手交换 + 五手两打。 */
    RIF_THREE_SWAP_FIVE_TWO("三手交换五手两打", 4),

    /** 塔拉山口-10：黑 1 天元起的天元/3×3/5×5/7×7 四手，黑方第 5 手可选单打或十打。 */
    TARAGUCHI_10("塔拉山口-10", 4),

    /** 索索夫-8：26 开局（天元/3×3/5×5）+ 白 4 任意 + 声明 1..8 个打点。 */
    SOOSORV_8("索索夫-8", 4);

    private final String label;
    private final int rapfiRuleCode;

    OpeningMode(String label, int rapfiRuleCode) {
        this.label = label;
        this.rapfiRuleCode = rapfiRuleCode;
    }

    /** 供界面显示的中文名称。 */
    public String label() {
        return label;
    }

    /** 下发 Rapfi 的 Gomocup {@code INFO RULE} 码。 */
    public int rapfiRuleCode() {
        return rapfiRuleCode;
    }

    /** 是否为有禁手规则（除无禁手外都按连珠判定黑棋禁手）。 */
    public boolean isRenju() {
        return this == RENJU || this == RIF_THREE_SWAP_FIVE_TWO
                || this == TARAGUCHI_10 || this == SOOSORV_8;
    }

    /** 是否带开局流程；{@code false} 表示直接进入正式对局。 */
    public boolean hasOpening() {
        return this == SWAP2
                || this == RIF_THREE_SWAP_FIVE_TWO
                || this == TARAGUCHI_10
                || this == SOOSORV_8;
    }
}