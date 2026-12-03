package com.qiyi.board.engine;

import com.qiyi.board.model.BoardKind;

import java.util.EnumMap;
import java.util.Map;

/**
 * 引擎注册表：UI 通过它拿到某个棋种的引擎。
 *
 * <p>本类是引擎接入的唯一挂载点。引擎 Worker 只需在
 * {@link #install(EngineBridge)} 被调用处（或直接修改本类）注册真实适配器，
 * 其余 UI 代码不需要改动。
 *
 * <p>当前没有任何真实引擎被安装，因此 {@link #of(BoardKind)} 返回
 * {@link UnavailableEngine}，界面会明确显示「引擎未接入」。
 */
public final class EngineRegistry {

    private static final Map<BoardKind, EngineBridge> BRIDGES = new EnumMap<>(BoardKind.class);

    private EngineRegistry() {
    }

    /** 安装（或替换）某棋种的引擎适配器。重复安装覆盖旧的。 */
    public static synchronized void install(EngineBridge bridge) {
        if (bridge == null) {
            throw new IllegalArgumentException("bridge 不能为 null");
        }
        BRIDGES.put(bridge.boardKind(), bridge);
    }

    /** 卸载某棋种的引擎适配器（测试用）。 */
    public static synchronized void uninstall(BoardKind kind) {
        BRIDGES.remove(kind);
    }

    /** 取得该棋种的引擎；未接入时返回不可用占位实现，永不返回 {@code null}。 */
    public static synchronized EngineBridge of(BoardKind kind) {
        EngineBridge installed = BRIDGES.get(kind);
        if (installed != null) {
            return installed;
        }
        return new UnavailableEngine(kind);
    }

    /** 当前是否已接入该棋种的真实引擎。 */
    public static synchronized boolean hasEngine(BoardKind kind) {
        EngineBridge installed = BRIDGES.get(kind);
        return installed != null && installed.isAvailable();
    }
}
