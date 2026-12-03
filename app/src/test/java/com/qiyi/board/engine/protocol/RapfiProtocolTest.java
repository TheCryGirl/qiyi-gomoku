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
 * Rapfi（Piskvork）解析测试。用例严格取自源码实证的真实输出组：
 * {@code searchoutput.cpp:112-126}（逐层）与 {@code :177-194}（根节点多候选），
 * 每组分隔为 {@code INFO PV <idx>} … {@code INFO PV DONE}。
 */
public class RapfiProtocolTest {

    /** 喂一整组 PV 输出（含 NUMPV/DEPTH/…/BESTLINE/PV DONE）。 */
    private static RapfiProtocol.Parsed feedGroup(RapfiProtocol parser, long token,
                                                  int pvIndex, int numPv, int eval,
                                                  String bestline, int totalNodes) {
        RapfiProtocol.Parsed last = null;
        last = parser.parseLine("INFO PV " + pvIndex, token);
        parser.parseLine("INFO NUMPV " + numPv, token);
        parser.parseLine("INFO DEPTH 12", token);
        parser.parseLine("INFO SELDEPTH 18", token);
        parser.parseLine("INFO NODES 1000", token);
        parser.parseLine("INFO TOTALNODES " + totalNodes, token);
        parser.parseLine("INFO TOTALTIME 1500", token);
        parser.parseLine("INFO SPEED 666", token);
        parser.parseLine("INFO EVAL " + eval, token);
        parser.parseLine("INFO BESTLINE " + bestline, token);
        last = parser.parseLine("INFO PV DONE", token);
        return last;
    }

    @Test
    public void 结构化PV组在DONE时才产出结果() {
        RapfiProtocol parser = new RapfiProtocol();
        long token = 42L;
        assertNull(parser.parseLine("INFO PV 0", token));
        assertNull(parser.parseLine("INFO NUMPV 1", token));
        assertNull(parser.parseLine("INFO DEPTH 10", token));
        assertNull(parser.parseLine("INFO EVAL 123", token));
        assertNull(parser.parseLine("INFO BESTLINE 7,7", token));

        RapfiProtocol.Parsed done = parser.parseLine("INFO PV DONE", token);
        assertNotNull(done);
        assertTrue(done.isPvGroupDone());
        EngineResult r = done.result();
        assertNotNull(r);
        assertEquals(token, r.requestToken());
        // Rapfi 的 PV 序号是 0 起，本解析器转成 1 起
        assertEquals(1, r.multiPvIndex());
        assertEquals(10, r.depth());
        assertEquals(123, r.scoreValue());
        assertEquals(EngineResult.ScoreKind.RAPFI_EVAL, r.scoreKind());
        assertEquals(1, r.principalVariation().size());
        assertEquals("7,7", r.principalVariation().get(0));
        assertFalse(r.finalResult());
    }

    @Test
    public void 胜率随PV组上报且越界按未上报处理() {
        RapfiProtocol parser = new RapfiProtocol();
        parser.parseLine("INFO PV 0", 7L);
        parser.parseLine("INFO DEPTH 10", 7L);
        parser.parseLine("INFO WINRATE 0.523", 7L);
        parser.parseLine("INFO BESTLINE 7,7", 7L);
        EngineResult r = parser.parseLine("INFO PV DONE", 7L).result();
        assertNotNull(r);
        assertTrue(r.hasWinRate());
        assertEquals(0.523, r.winRate(), 1e-9);
        assertEquals("52.3%", r.winRateText());

        // 越界、非数字一律不猜：保留「未上报」
        for (String bad : new String[]{"1.5", "-0.2", "abc", "NaN"}) {
            RapfiProtocol p = new RapfiProtocol();
            p.parseLine("INFO PV 0", 8L);
            p.parseLine("INFO WINRATE " + bad, 8L);
            p.parseLine("INFO BESTLINE 7,7", 8L);
            EngineResult q = p.parseLine("INFO PV DONE", 8L).result();
            assertFalse("不应接受 " + bad, q.hasWinRate());
            assertEquals("—", q.winRateText());
        }
    }

    @Test
    public void 多候选各自序号与分值互不混淆() {
        RapfiProtocol parser = new RapfiProtocol();
        RapfiProtocol.Parsed first = feedGroup(parser, 1L, 0, 3, 5000, "7,7 8,8", 100);
        RapfiProtocol.Parsed third = feedGroup(parser, 1L, 2, 3, -1200, "3,3", 300);
        assertEquals(1, first.result().multiPvIndex());
        assertEquals(5000, first.result().scoreValue());
        assertEquals(3, third.result().multiPvIndex());
        assertEquals(-1200, third.result().scoreValue());
        // 候选 3 的分值绝不能出现在候选 1 上
        assertFalse(first.result().scoreValue() == third.result().scoreValue());
    }

    @Test
    public void 坐标序列解析为PV列表() {
        RapfiProtocol parser = new RapfiProtocol();
        RapfiProtocol.Parsed done = feedGroup(parser, 1L, 0, 1, 100, "7,7 8,8 9,9", 50);
        List<String> pv = done.result().principalVariation();
        assertEquals(3, pv.size());
        assertEquals("7,7", pv.get(0));
        assertEquals("8,8", pv.get(1));
        assertEquals("9,9", pv.get(2));
    }

    @Test
    public void 空BESTLINE不产生虚假着法() {
        RapfiProtocol parser = new RapfiProtocol();
        RapfiProtocol.Parsed done = feedGroup(parser, 1L, 0, 1, 100, "", 10);
        assertTrue(done.result().principalVariation().isEmpty());
    }

    @Test
    public void EVAL容忍全部Value输出形态() {
        // iohelper.cpp:120-143 的普通整数形态
        String[] valued = {"0", "-350", "12345"};
        for (String v : valued) {
            RapfiProtocol parser = new RapfiProtocol();
            parser.parseLine("INFO PV 0", 1L);
            parser.parseLine("INFO EVAL " + v, 1L);
            parser.parseLine("INFO BESTLINE 7,7", 1L);
            RapfiProtocol.Parsed done = parser.parseLine("INFO PV DONE", 1L);
            assertNotNull(done);
            assertEquals(Integer.parseInt(v), done.result().scoreValue());
            assertEquals(EngineResult.ScoreKind.RAPFI_EVAL, done.result().scoreKind());
            assertEquals("7,7", done.result().principalVariation().get(0));
        }
    }

    @Test
    public void EVAL非数值形态不抛异常() {
        String[] weird = {"VAL_NONE", "VAL_INF", "-VAL_INF", "+M*", "-M*"};
        for (String v : weird) {
            RapfiProtocol p = new RapfiProtocol();
            p.parseLine("INFO PV 0", 1L);
            p.parseLine("INFO EVAL " + v, 1L);
            p.parseLine("INFO BESTLINE 7,7", 1L);
            RapfiProtocol.Parsed d = p.parseLine("INFO PV DONE", 1L);
            assertNotNull("EVAL=" + v + " 不应中断搜索", d);
            assertNotNull(d.result());
            // 无步数可展示时数值保持 UNKNOWN，但 PV 与序号仍要正常
            assertEquals(1, d.result().multiPvIndex());
            assertEquals("7,7", d.result().principalVariation().get(0));
        }
    }

    @Test
    public void EVAL杀棋形态带步数() {
        RapfiProtocol positive = new RapfiProtocol();
        positive.parseLine("INFO PV 0", 1L);
        positive.parseLine("INFO EVAL +M3", 1L);
        positive.parseLine("INFO BESTLINE 7,7", 1L);
        RapfiProtocol.Parsed pd = positive.parseLine("INFO PV DONE", 1L);
        assertEquals(3, pd.result().scoreValue());
        assertEquals(EngineResult.ScoreKind.RAPFI_MATE, pd.result().scoreKind());

        RapfiProtocol negative = new RapfiProtocol();
        negative.parseLine("INFO PV 0", 1L);
        negative.parseLine("INFO EVAL -M4", 1L);
        RapfiProtocol.Parsed nd = negative.parseLine("INFO PV DONE", 1L);
        assertEquals(-4, nd.result().scoreValue());
        assertEquals(EngineResult.ScoreKind.RAPFI_MATE, nd.result().scoreKind());
    }

    @Test
    public void 落子行为裸坐标不是bestmove() {
        RapfiProtocol parser = new RapfiProtocol();
        RapfiProtocol.Parsed parsed = parser.parseLine("7,7", 9L);
        assertNotNull(parsed);
        assertTrue(parsed.isFinalMove());
        assertEquals("7,7", parsed.finalMove());
        assertFalse(parsed.isPvGroupDone());
    }

    @Test
    public void 坐标行不会把错误行误当落子() {
        RapfiProtocol parser = new RapfiProtocol();
        assertNull(parser.parseLine("MESSAGE Depth 12", 1L));
        RapfiProtocol.Parsed error = parser.parseLine("ERROR Consecutive pass is not supported.", 1L);
        assertNotNull(error);
        assertNotNull(error.errorLine());
        assertFalse(error.isFinalMove());
    }

    @Test
    public void PASS坐标负一负一可被识别为落子行() {
        RapfiProtocol parser = new RapfiProtocol();
        RapfiProtocol.Parsed parsed = parser.parseLine("-1,-1", 1L);
        assertTrue(parsed.isFinalMove());
        assertEquals("-1,-1", parsed.finalMove());
    }

    @Test
    public void 人类可读候选行被忽略不误解析() {
        RapfiProtocol parser = new RapfiProtocol();
        // NORMAL 模式的多候选人类可读行（searchoutput.cpp:200-204）
        assertNull(parser.parseLine("(1) 5000 (W 99.00, D 0.50, S 12.3) | V 1.2K | SD 18 | H8 H9", 1L));
        // UCILIKE 模式行（:206-213）—— 结构化数据来自 INFO 组，这一行也忽略
        assertNull(parser.parseLine("multipv 1 ev 5000 w 99 d 0 stdev 1 v 100 seldepth 18 n 200 n/ms 5 tm 40 prior 0.1 pv 7,7", 1L));
    }

    @Test
    public void PV列表不可变() {
        RapfiProtocol parser = new RapfiProtocol();
        RapfiProtocol.Parsed done = feedGroup(parser, 1L, 0, 1, 10, "7,7 8,8", 1);
        List<String> pv = done.result().principalVariation();
        try {
            pv.add("x");
            org.junit.Assert.fail("PV 列表应当只读");
        } catch (UnsupportedOperationException expected) {
            // 正确
        }
    }

    @Test
    public void HASH_SIZE单位是KiB而MAX_MEMORY是字节() {
        // 关键单位防错：gomocup.cpp:192-194 中 HASH_SIZE 直接按 KiB 使用，
        // 只有 MAX_MEMORY 才做 val>>10 的字节→KiB 换算。
        assertEquals("INFO HASH_SIZE 131072", RapfiProtocol.infoHashSizeKib(128 * 1024));
        assertEquals("INFO HASH_SIZE 65536", RapfiProtocol.infoHashSizeKib(64 * 1024));
        assertEquals("INFO MAX_MEMORY 134217728",
                RapfiProtocol.infoMaxMemoryBytes(128L * 1024 * 1024));
        // 两者数值必须不同（128MB 在两种单位下差 1024 倍）
        assertFalse(RapfiProtocol.infoHashSizeKib(128 * 1024)
                .equals(RapfiProtocol.infoMaxMemoryBytes(128L * 1024 * 1024)));
    }

    @Test
    public void START_DEPTH与SEARCH_TYPE命令构造() {
        assertEquals("INFO START_DEPTH 1", RapfiProtocol.infoStartDepth(1));
        assertEquals("INFO MAX_DEPTH 20", RapfiProtocol.infoMaxDepth(20));
        assertEquals("INFO SEARCH_TYPE alphabeta", RapfiProtocol.searchTypeAlphaBeta());
        // AB 搜索器名有源码出处：searchengine.cpp:121 DefaultSearcherName = "alphabeta"
        assertEquals("INFO SEARCH_TYPE alphabeta", RapfiProtocol.infoSearchType("alphabeta"));
    }

    @Test
    public void 局面与搜索命令顺序相关标记() {
        assertEquals("START 15", RapfiProtocol.start(15));
        assertEquals("YXBOARD", RapfiProtocol.yxBoard());
        assertEquals("DONE", RapfiProtocol.done());
        assertEquals("YXNBEST 3", RapfiProtocol.yxNBest(3));
        assertEquals("INFO SHOW_DETAIL 2", RapfiProtocol.infoShowDetail(2));
        assertEquals("INFO RULE 0", RapfiProtocol.infoRule(0));
        assertEquals("STOP", RapfiProtocol.stop());
    }
}
