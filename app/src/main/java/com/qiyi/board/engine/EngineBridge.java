package com.qiyi.board.engine;

import com.qiyi.board.model.BoardKind;

/**
 * 一个可被 UI 调用的棋类引擎能力描述。
 *
 * <p>「桥/适配器」由引擎接入方实现，UI 只依赖本接口。没有实现时
 * {@link EngineRegistry} 返回 {@link UnavailableEngine}，界面必须显示“未接入引擎”，
 * 不得显示任何猜测的分数、胜率或着法。
 */
public interface EngineBridge {

    /** 引擎标识，如 {@code "Pikafish"}、{@code "Rapfi"}。 */
    String engineId();

    /** 该引擎服务的棋种。 */
    BoardKind boardKind();

    /** 引擎自报的版本字符串；未知时返回 {@code "unknown"}。 */
    String engineVersion();

    /** 是否可用（二进制存在、权重存在、协议握手成功）。 */
    boolean isAvailable();

    /** 不可用时的原因，供界面原样展示；可用时返回 {@code null}。 */
    String unavailableReason();

    /** 引擎自报能力上限，用于把设置钳制到合法范围。未上报的项返回 0。 */
    EngineLimits limits();

    /**
     * 启动一次搜索。实现方必须：
     * <ol>
     *   <li>不阻塞调用线程（内部自己起线程或交给队列）；</li>
     *   <li>在回调中带上 {@code requestToken}，让 UI 丢弃过期结果；</li>
     *   <li>尊重 {@link SearchRequest#watchdogMillis()} 与 {@link #stop(StopToken)}。</li>
     * </ol>
     *
     * @return 控制句柄，可用于停止本次搜索
     */
    StopToken search(SearchRequest request, EngineCallback callback);

    /** 清空哈希表（对应 UCI 的 {@code Clear Hash} / Rapfi 的 {@code RESTART}）。 */
    void clearHash();
}
