package com.qiyi.board.settings;

import java.util.Locale;

/**
 * 搜索参数：深度 / 时间 / 线程 / Hash。纯 Java，可单测。
 *
 * <p>本类里的上下限是<b>本 App 自己设定的资源上限</b>（手机内存与体验考虑），
 * <b>不是引擎能力的实证结论</b>。真实引擎各自的上限本机尚未运行核实：
 * 两个引擎在设定值越界时的行为也不一致 —— 已实证 Pikafish 对越界的 spin 选项
 * <b>静默忽略</b>（{@code src/ucioption.cpp:137-169} 的 {@code value_in_range}），
 * Rapfi 的 {@code INFO MAX_DEPTH} 读入<b>无范围校验也无钳位</b>
 * （{@code gomocup.cpp:246}）。因此客户端必须自己校验，不能依赖引擎报错。
 *
 * <p>本类所有默认值与本机实测无关，仅是首版选择。
 */
public final class SearchSettings {

    /** 搜索模式：按时间优先，或按深度。 */
    public enum Mode {
        TIME,
        DEPTH
    }

    public static final int MIN_DEPTH = 1;
    /**
     * 本 App 设定的深度上限 64，属产品选择，<b>不是引擎极限</b>。
     * Pikafish 的迭代加深层数上限与 Rapfi 的 {@code MAX_DEPTH} 语义不同，不可互比。
     */
    public static final int MAX_DEPTH = 64;

    public static final int MIN_MOVETIME_MS = 100;
    public static final int MAX_MOVETIME_MS = 60_000;

    public static final int MIN_THREADS = 1;
    /**
     * 本 App 设定的线程上限 8。理由是控制本 App 在手机上的资源占用，
     * <b>并非</b>「多线程一定会降低性能」这一未经本机实测的结论。
     */
    public static final int MAX_THREADS = 8;

    public static final int MIN_HASH_MB = 16;
    /**
     * 本 App 设定的 Hash 上限 128 MB，用于避免与 NNUE 权重一起超出手机内存预算。
     * 该值同样不是引擎上限。
     */
    public static final int MAX_HASH_MB = 128;

    /** 多 PV 条数，用于展示引擎真实的多候选变化。 */
    public static final int MIN_MULTI_PV = 1;
    public static final int MAX_MULTI_PV = 5;

    /** 默认按时间 3 秒思考，符合首版「可调深度/时间」的验收要求。 */
    public static final Mode DEFAULT_MODE = Mode.TIME;
    public static final int DEFAULT_MOVETIME_MS = 3_000;
    public static final int DEFAULT_DEPTH = 12;
    public static final int DEFAULT_THREADS = 2;
    public static final int DEFAULT_HASH_MB = 128;
    public static final int DEFAULT_MULTI_PV = 3;

    private Mode mode = DEFAULT_MODE;
    private int moveTimeMs = DEFAULT_MOVETIME_MS;
    private int depth = DEFAULT_DEPTH;
    private int threads = DEFAULT_THREADS;
    private int hashMb = DEFAULT_HASH_MB;
    private int multiPv = DEFAULT_MULTI_PV;

    public Mode mode() {
        return mode;
    }

    public int moveTimeMs() {
        return moveTimeMs;
    }

    public int depth() {
        return depth;
    }

    public int threads() {
        return threads;
    }

    public int hashMb() {
        return hashMb;
    }

    public int multiPv() {
        return multiPv;
    }

    public SearchSettings setMode(Mode mode) {
        this.mode = mode == null ? DEFAULT_MODE : mode;
        return this;
    }

    public SearchSettings setMoveTimeMs(int value) {
        this.moveTimeMs = clamp(value, MIN_MOVETIME_MS, MAX_MOVETIME_MS);
        return this;
    }

    public SearchSettings setDepth(int value) {
        this.depth = clamp(value, MIN_DEPTH, MAX_DEPTH);
        return this;
    }

    public SearchSettings setThreads(int value) {
        this.threads = clamp(value, MIN_THREADS, MAX_THREADS);
        return this;
    }

    public SearchSettings setHashMb(int value) {
        this.hashMb = clamp(value, MIN_HASH_MB, MAX_HASH_MB);
        return this;
    }

    public SearchSettings setMultiPv(int value) {
        this.multiPv = clamp(value, MIN_MULTI_PV, MAX_MULTI_PV);
        return this;
    }

    /** 校验一组候选值是否都在允许范围内，用于设置界面即时反馈。 */
    public static String validate(int depth, int moveTimeMs, int threads, int hashMb, int multiPv) {
        StringBuilder sb = new StringBuilder();
        if (depth < MIN_DEPTH || depth > MAX_DEPTH) {
            sb.append("深度需在 ").append(MIN_DEPTH).append("~").append(MAX_DEPTH).append("；");
        }
        if (moveTimeMs < MIN_MOVETIME_MS || moveTimeMs > MAX_MOVETIME_MS) {
            sb.append("时间需在 ").append(MIN_MOVETIME_MS).append("~").append(MAX_MOVETIME_MS)
                    .append(" 毫秒；");
        }
        if (threads < MIN_THREADS || threads > MAX_THREADS) {
            sb.append("线程需在 ").append(MIN_THREADS).append("~").append(MAX_THREADS).append("；");
        }
        if (hashMb < MIN_HASH_MB || hashMb > MAX_HASH_MB) {
            sb.append("Hash 需在 ").append(MIN_HASH_MB).append("~").append(MAX_HASH_MB)
                    .append(" MB；");
        }
        if (multiPv < MIN_MULTI_PV || multiPv > MAX_MULTI_PV) {
            sb.append("多候选需在 ").append(MIN_MULTI_PV).append("~").append(MAX_MULTI_PV)
                    .append("；");
        }
        return sb.toString();
    }

    /**
     * 与真实引擎的能力上限取交集：引擎自报上限小于本机安全上限时以引擎为准。
     * 传入 0 或负数表示引擎未上报该项，保持本机设置不变。
     */
    public SearchSettings clampToEngineLimits(int engineMaxThreads, int engineMaxHashMb,
                                              int engineMaxDepth) {
        if (engineMaxThreads > 0) {
            threads = clamp(threads, MIN_THREADS, Math.min(MAX_THREADS, engineMaxThreads));
        }
        if (engineMaxHashMb > 0) {
            hashMb = clamp(hashMb, MIN_HASH_MB, Math.min(MAX_HASH_MB, engineMaxHashMb));
        }
        if (engineMaxDepth > 0) {
            depth = clamp(depth, MIN_DEPTH, Math.min(MAX_DEPTH, engineMaxDepth));
        }
        return this;
    }

    public SearchSettings copy() {
        return new SearchSettings()
                .setMode(mode)
                .setMoveTimeMs(moveTimeMs)
                .setDepth(depth)
                .setThreads(threads)
                .setHashMb(hashMb)
                .setMultiPv(multiPv);
    }

    /** 供设置界面显示的一行摘要。 */
    public String summary() {
        String base = mode == Mode.TIME
                ? "按时间 " + formatSeconds(moveTimeMs) + " 秒"
                : "按深度 " + depth;
        return String.format(Locale.CHINA, "%s · %d 线程 · Hash %d MB · %d 候选",
                base, threads, hashMb, multiPv);
    }

    private static String formatSeconds(int millis) {
        if (millis % 1000 == 0) {
            return String.valueOf(millis / 1000);
        }
        return String.format(Locale.CHINA, "%.1f", millis / 1000.0);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
