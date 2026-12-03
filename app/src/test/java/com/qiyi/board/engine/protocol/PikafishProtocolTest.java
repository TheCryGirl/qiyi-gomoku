package com.qiyi.board.engine.protocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.engine.EngineResult;

import org.junit.Test;

import java.util.List;

/**
 * Pikafish UCI 解析测试。用例取自源码实证的**真实输出形态**
 * （{@code src/uci.cpp:637-659} 的 info 行、{@code :673-678} 的 bestmove 行）。
 */
public class PikafishProtocolTest {

    @Test
    public void 解析典型info行含全部字段() {
        String line = "info depth 18 seldepth 25 multipv 1 score cp 37 nodes 1234567 "
                + "nps 900000 hashfull 123 tbhits 0 time 1372 pv h2e2 h7e7 h0g2";
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine(line, 7L);
        assertNotNull(parsed);
        EngineResult r = parsed.info();
        assertNotNull(r);
        assertEquals(7L, r.requestToken());
        assertEquals(18, r.depth());
        assertEquals(25, r.selDepth());
        assertEquals(1, r.multiPvIndex());
        assertEquals(37, r.scoreValue());
        assertEquals(EngineResult.ScoreKind.PIKAFISH_CP, r.scoreKind());
        assertEquals(1234567L, r.nodes());
        assertEquals(1372L, r.timeMillis());
        assertEquals(3, r.principalVariation().size());
        assertEquals("h2e2", r.principalVariation().get(0));
        assertFalse(r.finalResult());
    }

    @Test
    public void 解析mate分与bound() {
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine(
                "info depth 30 seldepth 40 multipv 1 score mate 3 lowerbound nodes 500 time 900 "
                        + "pv h2e2 h7e7", 1L);
        assertNotNull(parsed);
        EngineResult r = parsed.info();
        assertEquals(3, r.scoreValue());
        assertEquals(EngineResult.ScoreKind.PIKAFISH_MATE, r.scoreKind());
    }

    @Test
    public void 负数cp与负mate() {
        EngineResult negative = PikafishProtocol.parseLine(
                "info depth 12 score cp -250 nodes 1 time 1 pv a0a1", 1L).info();
        assertEquals(-250, negative.scoreValue());
        assertEquals(EngineResult.ScoreKind.PIKAFISH_CP, negative.scoreKind());

        EngineResult mated = PikafishProtocol.parseLine(
                "info depth 12 score mate -5 nodes 1 time 1 pv a0a1", 1L).info();
        assertEquals(-5, mated.scoreValue());
        assertEquals(EngineResult.ScoreKind.PIKAFISH_MATE, mated.scoreKind());
        assertEquals("将死 -5 步", mated.scoreText());
    }

    @Test
    public void wdl字段被跳过不影响PV() {
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine(
                "info depth 20 multipv 1 score cp 10 wdl 120 30 850 nodes 99 time 5 pv h2e2",
                1L);
        assertNotNull(parsed);
        EngineResult r = parsed.info();
        assertEquals(10, r.scoreValue());
        assertEquals(1, r.principalVariation().size());
        assertEquals("h2e2", r.principalVariation().get(0));
    }

    @Test
    public void 多PV各自携带自己的序号() {
        EngineResult first = PikafishProtocol.parseLine(
                "info depth 15 multipv 1 score cp 50 nodes 10 time 1 pv a0a1", 1L).info();
        EngineResult third = PikafishProtocol.parseLine(
                "info depth 15 multipv 3 score cp 12 nodes 10 time 1 pv c0c1", 1L).info();
        assertEquals(1, first.multiPvIndex());
        assertEquals(3, third.multiPvIndex());
        // 关键：候选 3 的分数不能被当成候选 1 的分数
        assertEquals(50, first.scoreValue());
        assertEquals(12, third.scoreValue());
    }

    @Test
    public void currmove进度行只有currmove时被忽略() {
        assertNull(PikafishProtocol.parseLine(
                "info depth 10 currmove h2e2 currmovenumber 5", 1L));
    }

    @Test
    public void 解析bestmove与ponder() {
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine(
                "bestmove h2e2 ponder h7e7", 3L);
        assertNotNull(parsed);
        assertTrue(parsed.isBestMoveLine());
        assertEquals("h2e2", parsed.bestMove());
        assertEquals("h7e7", parsed.ponder());
        assertNotNull(parsed.info());
        assertTrue(parsed.info().finalResult());
        assertEquals("h2e2", parsed.info().bestMove());
    }

    @Test
    public void 无ponder的bestmove也解析() {
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine("bestmove a0a1", 1L);
        assertEquals("a0a1", parsed.bestMove());
        assertNull(parsed.ponder());
    }

    @Test
    public void 残局无着法bestmove_none() {
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine("bestmove (none)", 1L);
        assertTrue(parsed.isBestMoveLine());
        assertEquals("(none)", parsed.bestMove());
    }

    @Test
    public void info_string作为错误信息传出() {
        PikafishProtocol.Parsed parsed = PikafishProtocol.parseLine(
                "info string CRITICAL ERROR: Command failed.", 1L);
        assertNotNull(parsed);
        assertNotNull(parsed.errorLine());
        assertTrue(parsed.errorLine().contains("CRITICAL ERROR"));
        assertNull(parsed.info());
    }

    @Test
    public void uciok与readyok不是info行() {
        assertNull(PikafishProtocol.parseLine("uciok", 1L));
        assertNull(PikafishProtocol.parseLine("readyok", 1L));
    }

    @Test
    public void 缺字段时不臆造数值() {
        EngineResult r = PikafishProtocol.parseLine("info depth 5 pv a0a1", 1L).info();
        assertEquals(5, r.depth());
        assertEquals(EngineResult.UNKNOWN, r.scoreValue());
        assertEquals(EngineResult.ScoreKind.NONE, r.scoreKind());
        assertEquals(EngineResult.UNKNOWN, r.nodes());
        assertEquals(EngineResult.UNKNOWN, r.timeMillis());
        assertEquals(EngineResult.UNKNOWN, r.selDepth());
        assertEquals(EngineResult.UNKNOWN, r.multiPvIndex());
        assertEquals("—", r.scoreText());
    }

    @Test
    public void 数值字段非法时不抛异常() {
        // 真实引擎不会这样发，但解析器绝不能因此抛异常中断整轮搜索
        EngineResult r = PikafishProtocol.parseLine(
                "info depth abc multipv x score cp NaN nodes abc time zz pv a0a1", 1L).info();
        assertNotNull(r);
        assertEquals(EngineResult.UNKNOWN, r.depth());
        assertEquals(EngineResult.UNKNOWN, r.multiPvIndex());
        assertEquals(EngineResult.ScoreKind.NONE, r.scoreKind());
        assertEquals("a0a1", r.principalVariation().get(0));
    }

    @Test
    public void PV列表不可被外部修改() {
        EngineResult r = PikafishProtocol.parseLine(
                "info depth 1 pv a0a1 b0b1", 1L).info();
        List<String> pv = r.principalVariation();
        try {
            pv.add("hacked");
            org.junit.Assert.fail("PV 列表应当是只读的");
        } catch (UnsupportedOperationException expected) {
            // 正确：返回不可变视图
        }
        assertEquals(2, r.principalVariation().size());
    }

    @Test
    public void 行首空白与制表符容错() {
        EngineResult r = PikafishProtocol.parseLine(
                "   info   depth   9   pv   a0a1   ", 1L).info();
        assertNotNull(r);
        assertEquals(9, r.depth());
        assertEquals("a0a1", r.principalVariation().get(0));
    }

    @Test
    public void 命令构造符合UCI规范() {
        assertEquals("uci", PikafishProtocol.uci());
        assertEquals("isready", PikafishProtocol.isReady());
        assertEquals("ucinewgame", PikafishProtocol.uciNewGame());
        assertEquals("stop", PikafishProtocol.stop());
        assertEquals("setoption name EvalFile value /data/x/pikafish.nnue",
                PikafishProtocol.setOption("EvalFile", "/data/x/pikafish.nnue"));
        assertEquals("position fen 9/9/9/9/9/9/9/9/9/9 w - - 0 1",
                PikafishProtocol.position("9/9/9/9/9/9/9/9/9/9 w - - 0 1"));
        assertEquals("go depth 18", PikafishProtocol.goDepth(18));
        assertEquals("go movetime 3000", PikafishProtocol.goMovetime(3000));
    }
}
