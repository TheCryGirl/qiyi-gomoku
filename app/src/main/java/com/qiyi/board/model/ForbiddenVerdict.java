package com.qiyi.board.model;

/**
 * 连珠禁手判定结论。
 */
public enum ForbiddenVerdict {
    /** 不是禁手（合法落子，或同手达成五连）。 */
    NONE(null),

    /** 长连禁手（黑棋形成六子及以上连线，或同线双四）。 */
    OVERLINE("长连禁手"),

    /** 双四禁手（黑棋同时形成两个或两个以上的四）。 */
    DOUBLE_FOUR("双四禁手"),

    /** 双三禁手（黑棋同时形成两个或两个以上的活三）。 */
    DOUBLE_THREE("双三禁手");

    private final String reason;

    ForbiddenVerdict(String reason) {
        this.reason = reason;
    }

    public boolean isForbidden() {
        return this != NONE;
    }

    public String reason() {
        return reason;
    }
}
