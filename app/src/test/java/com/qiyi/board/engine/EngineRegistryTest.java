package com.qiyi.board.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.model.ArrowSet;
import com.qiyi.board.model.BoardArrow;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.XiangqiBoard;

import org.junit.After;
import org.junit.Test;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

/** 引擎接口与未接入占位的行为：只报告不可用，不伪造任何结果。 */
public class EngineRegistryTest {

    @After
    public void cleanup() {
        EngineRegistry.uninstall(BoardKind.GOMOKU);
        EngineRegistry.uninstall(BoardKind.XIANGQI);
    }

    @Test
    public void 未接入时返回不可用占位且永不返回null() {
        EngineBridge gomoku = EngineRegistry.of(BoardKind.GOMOKU);
        EngineBridge xiangqi = EngineRegistry.of(BoardKind.XIANGQI);
        assertNotNull(gomoku);
        assertNotNull(xiangqi);
        assertFalse(gomoku.isAvailable());
        assertFalse(xiangqi.isAvailable());
        assertFalse(EngineRegistry.hasEngine(BoardKind.GOMOKU));
        // 棋种与引擎对应关系：五子棋 Rapfi、象棋 Pikafish
        assertEquals("Rapfi", gomoku.engineId());
        assertEquals("Pikafish", xiangqi.engineId());
        assertNotNull(gomoku.unavailableReason());
        assertTrue(gomoku.unavailableReason().contains("尚未接入"));
    }

    @Test
    public void 未接入时搜索回调只报失败不给结果() {
        EngineBridge bridge = EngineRegistry.of(BoardKind.GOMOKU);
        GomokuBoard board = new GomokuBoard();
        SearchRequest request = SearchRequest.builder(board, "b7,7;turn=w", 1L).build();

        final AtomicReference<EngineResult> result = new AtomicReference<>();
        final AtomicReference<String> error = new AtomicReference<>();
        bridge.search(request, new EngineCallback() {
            @Override
            public void onProgress(EngineResult r) {
                result.set(r);
            }

            @Override
            public void onFinished(EngineResult r, boolean failed, String errorMessage) {
                result.set(r);
                error.set(errorMessage);
            }
        });
        assertNull(result.get());
        assertNotNull(error.get());
        assertTrue(error.get().contains("尚未接入"));
    }

    @Test
    public void 未接入时停止句柄可用且token原样返回() {
        EngineBridge bridge = EngineRegistry.of(BoardKind.XIANGQI);
        XiangqiBoard board = new XiangqiBoard();
        SearchRequest request = SearchRequest.builder(board, "9/9/9/9/9/9/9/9/9/9 w", 42L).build();
        StopToken token = bridge.search(request, new EngineCallback() {
            @Override
            public void onProgress(EngineResult result) {
            }

            @Override
            public void onFinished(EngineResult result, boolean failed, String errorMessage) {
            }
        });
        assertEquals(42L, token.requestToken());
        assertFalse(token.isRunning());
        token.stop(); // 幂等，不抛异常
        token.stop();
    }

    @Test
    public void 未上报字段保持UNKNOWN() {
        EngineResult result = EngineResult.builder(7L).rawLine("info depth 10").build();
        assertEquals(EngineResult.UNKNOWN, result.scoreValue());
        assertEquals(EngineResult.ScoreKind.NONE, result.scoreKind());
        assertEquals(EngineResult.UNKNOWN, result.depth());
        assertEquals(EngineResult.UNKNOWN, result.selDepth());
        assertEquals(EngineResult.UNKNOWN, result.multiPvIndex());
        assertEquals(EngineResult.UNKNOWN, result.nodes());
        assertEquals(EngineResult.UNKNOWN, result.timeMillis());
        assertNull(result.bestMove());
        assertTrue(result.principalVariation().isEmpty());
        assertFalse(result.finalResult());
        assertEquals(7L, result.requestToken());
        // 未上报分值时必须显示占位符，不能显示 0
        assertEquals("—", result.scoreText());
    }

    @Test
    public void PV列表在构造时被防御性复制() {
        // 解析器常复用可变列表；若结果直接持有它，异步过程中会被下一次解析污染
        java.util.List<String> mutable = new java.util.ArrayList<>();
        mutable.add("h2e2");
        EngineResult result = EngineResult.builder(1L)
                .principalVariation(mutable)
                .build();
        mutable.add("h7e7"); // 构造之后继续改原列表
        assertEquals("结果必须持有快照，不能跟着原列表变", 1, result.principalVariation().size());
        try {
            result.principalVariation().add("x");
            org.junit.Assert.fail("PV 列表应当只读");
        } catch (UnsupportedOperationException expected) {
            // 正确
        }
    }

    @Test
    public void 分值量纲分开标注() {
        EngineResult pikafish = EngineResult.builder(1L)
                .score(37, EngineResult.ScoreKind.PIKAFISH_CP).build();
        EngineResult rapfi = EngineResult.builder(1L)
                .score(37, EngineResult.ScoreKind.RAPFI_EVAL).build();
        // 同样是 37，但量纲不同，展示文案必须不同
        assertFalse(pikafish.scoreText().equals(rapfi.scoreText()));
        assertTrue(pikafish.scoreText().contains("cp"));
        assertTrue(rapfi.scoreText().contains("评估"));
    }

    @Test
    public void 安装后可取回真实桥并可卸载() {
        EngineBridge fake = new EngineBridge() {
            @Override
            public String engineId() {
                return "FakeEngine";
            }

            @Override
            public BoardKind boardKind() {
                return BoardKind.XIANGQI;
            }

            @Override
            public String engineVersion() {
                return "test";
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return null;
            }

            @Override
            public EngineLimits limits() {
                return new EngineLimits(4, 64, 30);
            }

            @Override
            public StopToken search(SearchRequest request, EngineCallback callback) {
                return new StopToken() {
                    @Override
                    public void stop() {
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
            }
        };
        EngineRegistry.install(fake);
        assertEquals("FakeEngine", EngineRegistry.of(BoardKind.XIANGQI).engineId());
        assertTrue(EngineRegistry.hasEngine(BoardKind.XIANGQI));
        // 另一棋种不受影响
        assertFalse(EngineRegistry.hasEngine(BoardKind.GOMOKU));
        EngineRegistry.uninstall(BoardKind.XIANGQI);
        assertFalse(EngineRegistry.hasEngine(BoardKind.XIANGQI));
    }

    @Test
    public void 箭头集合有上限且可清空() {
        ArrowSet set = new ArrowSet();
        assertTrue(set.isEmpty());
        final int[] notified = {0};
        set.setListener(s -> notified[0]++);
        set.set(Collections.singletonList(new BoardArrow(0, 0, 1, 1, "推荐", 0xFF1565C0)));
        assertEquals(1, set.size());
        assertFalse(set.isEmpty());
        assertEquals(1, notified[0]);
        set.set(Collections.emptyList());
        assertTrue(set.isEmpty());
        assertEquals(2, notified[0]);
    }

    @Test
    public void 箭头超过上限时截断而不抛异常() {
        ArrowSet set = new ArrowSet();
        java.util.List<BoardArrow> many = new java.util.ArrayList<>();
        for (int i = 0; i < ArrowSet.MAX_ARROWS + 5; i++) {
            many.add(new BoardArrow(0, 0, 1, i % 15, null, 0xFF000000));
        }
        set.set(many);
        assertEquals(ArrowSet.MAX_ARROWS, set.size());
    }

    @Test
    public void 搜索请求携带防串局token与全部参数() {
        XiangqiBoard board = new XiangqiBoard();
        SearchRequest request = SearchRequest.builder(board, "fen", 99L)
                .byDepth(false)
                .depth(20)
                .moveTimeMillis(3000)
                .threads(2)
                .hashMb(128)
                .multiPv(3)
                .watchdogMillis(13_000L)
                .build();
        assertEquals(99L, request.requestToken());
        assertEquals(BoardKind.XIANGQI, request.boardKind());
        assertFalse(request.byDepth());
        assertEquals(20, request.depth());
        assertEquals(3000, request.moveTimeMillis());
        assertEquals(2, request.threads());
        assertEquals(128, request.hashMb());
        assertEquals(3, request.multiPv());
        assertEquals(13_000L, request.watchdogMillis());
        assertEquals("fen", request.positionText());
    }

    @Test
    public void 按深度模式默认不设看门狗() {
        // 深度搜索不应有隐藏的墙钟期限：默认 watchdogMillis 必须是 0（不设）
        XiangqiBoard board = new XiangqiBoard();
        SearchRequest request = SearchRequest.builder(board, "fen", 1L)
                .byDepth(true)
                .depth(20)
                .build();
        assertTrue(request.byDepth());
        assertEquals(0L, request.watchdogMillis());
    }
}
