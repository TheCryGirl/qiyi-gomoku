package com.qiyi.board.engine;

import com.qiyi.board.model.BoardArrow;

import java.util.List;

/**
 * 引擎回调。实现方必须保证：所有回调都在 UI 可用的线程之外的线程上触发，
 * UI 层负责切回主线程；{@link #onResult} / {@link #onFinished} 携带的 token
 * 必须原样来自 {@link SearchRequest#requestToken()}。
 */
public interface EngineCallback {

    /** 搜索进度（引擎的 info 行）。可多次触发。 */
    void onProgress(EngineResult result);

    /** 该次搜索的最终结果；{@code failed=true} 时 {@code result} 可能为 null。 */
    void onFinished(EngineResult result, boolean failed, String errorMessage);

    /**
     * 引擎给出的推荐着法箭头。默认实现为空 —— 引擎适配器解析出着法后
     * 向上转换为 {@link BoardArrow} 再上报，UI 只负责画。
     */
    default void onArrows(List<BoardArrow> arrows) {
        // 默认不支持箭头；不产生任何占位数据
    }
}
