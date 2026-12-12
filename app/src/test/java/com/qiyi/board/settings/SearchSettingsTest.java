package com.qiyi.board.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 搜索参数的范围校验、默认值与引擎上限收敛。 */
public class SearchSettingsTest {

    @Test
    public void 默认值符合首版方案() {
        SearchSettings s = new SearchSettings();
        assertEquals(SearchSettings.Mode.TIME, s.mode());
        assertEquals(3_000, s.moveTimeMs());
        assertEquals(2, s.threads());
        assertEquals(128, s.hashMb());
        assertEquals(SearchSettings.DEFAULT_DEPTH, s.depth());
        assertEquals(SearchSettings.DEFAULT_MULTI_PV, s.multiPv());
    }

    @Test
    public void 上限不超手机安全值() {
        assertEquals(8, SearchSettings.MAX_THREADS);
        assertEquals(128, SearchSettings.MAX_HASH_MB);
        assertEquals(60_000, SearchSettings.MAX_MOVETIME_MS);
        assertEquals(64, SearchSettings.MAX_DEPTH);
    }

    @Test
    public void 越界值被钳制到下界() {
        SearchSettings s = new SearchSettings();
        s.setDepth(0).setThreads(0).setHashMb(1).setMoveTimeMs(0).setMultiPv(0);
        assertEquals(SearchSettings.MIN_DEPTH, s.depth());
        assertEquals(SearchSettings.MIN_THREADS, s.threads());
        assertEquals(SearchSettings.MIN_HASH_MB, s.hashMb());
        assertEquals(SearchSettings.MIN_MOVETIME_MS, s.moveTimeMs());
        assertEquals(SearchSettings.MIN_MULTI_PV, s.multiPv());
    }

    @Test
    public void 越界值被钳制到上界() {
        SearchSettings s = new SearchSettings();
        s.setDepth(Integer.MAX_VALUE)
                .setThreads(9999)
                .setHashMb(999_999)
                .setMoveTimeMs(Integer.MAX_VALUE)
                .setMultiPv(99);
        assertEquals(SearchSettings.MAX_DEPTH, s.depth());
        assertEquals(SearchSettings.MAX_THREADS, s.threads());
        assertEquals(SearchSettings.MAX_HASH_MB, s.hashMb());
        assertEquals(SearchSettings.MAX_MOVETIME_MS, s.moveTimeMs());
        assertEquals(SearchSettings.MAX_MULTI_PV, s.multiPv());
    }

    @Test
    public void 边界值本身合法() {
        SearchSettings s = new SearchSettings();
        s.setDepth(SearchSettings.MIN_DEPTH).setThreads(SearchSettings.MIN_THREADS)
                .setHashMb(SearchSettings.MIN_HASH_MB)
                .setMoveTimeMs(SearchSettings.MIN_MOVETIME_MS)
                .setMultiPv(SearchSettings.MIN_MULTI_PV);
        assertTrue(SearchSettings.validate(s.depth(), s.moveTimeMs(), s.threads(),
                s.hashMb(), s.multiPv()).isEmpty());
        s.setDepth(SearchSettings.MAX_DEPTH).setThreads(SearchSettings.MAX_THREADS)
                .setHashMb(SearchSettings.MAX_HASH_MB)
                .setMoveTimeMs(SearchSettings.MAX_MOVETIME_MS)
                .setMultiPv(SearchSettings.MAX_MULTI_PV);
        assertTrue(SearchSettings.validate(s.depth(), s.moveTimeMs(), s.threads(),
                s.hashMb(), s.multiPv()).isEmpty());
    }

    @Test
    public void validate能报出每一项越界() {
        assertTrue(SearchSettings.validate(0, 3000, 2, 128, 3).contains("深度"));
        assertTrue(SearchSettings.validate(12, 10, 2, 128, 3).contains("时间"));
        assertTrue(SearchSettings.validate(12, 3000, 0, 128, 3).contains("线程"));
        assertTrue(SearchSettings.validate(12, 3000, 2, 4096, 3).contains("Hash"));
        assertTrue(SearchSettings.validate(12, 3000, 2, 128, 99).contains("多候选"));
        assertTrue(SearchSettings.validate(12, 3000, 2, 128, 3).isEmpty());
    }

    @Test
    public void 收敛到引擎自报上限() {
        SearchSettings s = new SearchSettings().setThreads(8).setHashMb(128).setDepth(64);
        s.clampToEngineLimits(4, 64, 30);
        assertEquals(4, s.threads());
        assertEquals(64, s.hashMb());
        assertEquals(30, s.depth());
    }

    @Test
    public void 引擎未上报时保持原值() {
        SearchSettings s = new SearchSettings().setThreads(8).setHashMb(128).setDepth(64);
        s.clampToEngineLimits(0, 0, 0);
        assertEquals(8, s.threads());
        assertEquals(128, s.hashMb());
        assertEquals(64, s.depth());
    }

    @Test
    public void 引擎上限不该放大本机安全值() {
        SearchSettings s = new SearchSettings().setThreads(8).setHashMb(128).setDepth(64);
        s.clampToEngineLimits(1024, 33_554_432, 99);
        assertEquals(8, s.threads());
        assertEquals(128, s.hashMb());
        assertEquals(64, s.depth());
    }

    @Test
    public void 深模式与时间模式各自摘要() {
        SearchSettings s = new SearchSettings().setMode(SearchSettings.Mode.TIME)
                .setMoveTimeMs(3000);
        assertTrue(s.summary().contains("按时间 3 秒"));
        s.setMode(SearchSettings.Mode.DEPTH).setDepth(20);
        assertTrue(s.summary().contains("按深度 20"));
        assertTrue(s.summary().contains("Hash 128 MB"));
        assertFalse(s.summary().contains("按时间"));
    }

    @Test
    public void copy是独立副本() {
        SearchSettings s = new SearchSettings().setThreads(4);
        SearchSettings copy = s.copy();
        copy.setThreads(1);
        assertEquals(4, s.threads());
        assertEquals(1, copy.threads());
    }
}
