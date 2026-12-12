package com.qiyi.board.engine;

import com.qiyi.board.model.BoardKind;

/**
 * 未接入引擎时的占位实现。
 *
 * <p>行为被刻意限制为「只报告不可用」：不返回任何着法、分数或胜率，
 * 也不伪造搜索过程。界面据此显示“引擎未接入”，避免把假数据当真结果。
 */
public final class UnavailableEngine implements EngineBridge {

    private static final String REASON =
            "尚未接入真实引擎：Pikafish（象棋）与 Rapfi（五子棋）的 arm64 二进制与权重未打包进 APK。"
                    + "接入后本按钮会调用引擎真实搜索。";

    private final BoardKind kind;

    public UnavailableEngine(BoardKind kind) {
        this.kind = kind;
    }

    @Override
    public String engineId() {
        return kind == BoardKind.XIANGQI ? "Pikafish" : "Rapfi";
    }

    @Override
    public BoardKind boardKind() {
        return kind;
    }

    @Override
    public String engineVersion() {
        return "未接入";
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public String unavailableReason() {
        return REASON;
    }

    @Override
    public EngineLimits limits() {
        return EngineLimits.unknown();
    }

    @Override
    public StopToken search(SearchRequest request, EngineCallback callback) {
        if (callback != null) {
            callback.onFinished(null, true, REASON);
        }
        return new StopToken() {
            @Override
            public void stop() {
                // 无搜索可停
            }

            @Override
            public boolean isRunning() {
                return false;
            }

            @Override
            public long requestToken() {
                return request.requestToken();
            }
        };
    }

    @Override
    public void clearHash() {
        // 无引擎可清
    }
}
