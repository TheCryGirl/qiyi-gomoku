package com.qiyi.board.engine;

/**
 * 一次搜索的停止句柄。实现方须保证 {@link #stop()} 幂等且不阻塞 UI，
 * 以及停止后不会再为同一个 token 触发 {@link EngineCallback#onFinished} 之外的进度回调。
 */
public interface StopToken {

    void stop();

    /** 该次搜索是否仍在进行。 */
    boolean isRunning();

    /** 本次搜索使用的请求 token。 */
    long requestToken();
}
