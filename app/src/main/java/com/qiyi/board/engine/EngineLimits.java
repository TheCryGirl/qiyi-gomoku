package com.qiyi.board.engine;

/**
 * 引擎自报的能力上限。用于把手动设置钳制到合法范围。
 *
 * <p>Pikafish 的 {@code Threads} 上限是运行时值（{@code max(1024, 4×CPU核数)}），
 * {@code Hash} 上限为 33554432 MB；Rapfi 通过 {@code INFO MAX_THREAD_NUM} /
 * {@code INFO MAX_HASH_SIZE} 自报。因此这里不写死任何具体上限，全部由适配器填入。
 */
public final class EngineLimits {

    /** 未上报。 */
    public static final int UNKNOWN = 0;

    private final int maxThreads;
    private final int maxHashMb;
    private final int maxDepth;

    public EngineLimits(int maxThreads, int maxHashMb, int maxDepth) {
        this.maxThreads = maxThreads;
        this.maxHashMb = maxHashMb;
        this.maxDepth = maxDepth;
    }

    public static EngineLimits unknown() {
        return new EngineLimits(UNKNOWN, UNKNOWN, UNKNOWN);
    }

    public int maxThreads() {
        return maxThreads;
    }

    public int maxHashMb() {
        return maxHashMb;
    }

    public int maxDepth() {
        return maxDepth;
    }
}
