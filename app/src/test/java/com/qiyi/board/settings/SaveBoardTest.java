package com.qiyi.board.settings;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

/** Simulate the Android preferences boundary, not the application's key mapping. */
public class SaveBoardTest {
    @Test public void writesOneSnapshotAndToleratesBadSettingTypes() {
        Map<String,Object> saved = new HashMap<>(), draft = new HashMap<>();
        int[] commits = {0};
        ClassLoader loader = getClass().getClassLoader();
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(loader,
                new Class[]{SharedPreferences.Editor.class}, (proxy,m,args) -> {
            if (m.getName().equals("putString")) { draft.put((String)args[0], args[1]); return proxy; }
            if (m.getName().equals("apply")) { saved.putAll(draft); draft.clear(); commits[0]++; return null; }
            throw new AssertionError(m);
        });
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(loader,
                new Class[]{SharedPreferences.class}, (proxy,m,args) -> {
            if (m.getName().equals("edit")) return editor;
            Object value = saved.getOrDefault(args[0], args[1]);
            if (m.getName().equals("getString")) return (String)value;
            if (m.getName().equals("getInt")) return (Integer)value;
            throw new AssertionError(m);
        });
        SearchSettingsStore store = new SearchSettingsStore(prefs);
        SearchSettingsStore.BoardWrite write = store.boardWrite("GOMOKU");
        write.saveGomokuCells("...|b");
        write.saveGomokuRuleName("RENJU");
        write.saveGomokuPlayModeName("RULE_BASED");
        write.saveOpeningModeName("RENJU");
        write.saveOpeningState("NORMAL");
        assertTrue(saved.isEmpty());
        write.apply();
        assertEquals(1, commits[0]);
        assertEquals("...|b", saved.get("gomoku.cells"));
        assertEquals("RENJU", store.gomokuRuleName());
        assertEquals("RULE_BASED", store.gomokuPlayModeName());
        assertEquals("NORMAL", store.openingState());
        assertEquals("RENJU", store.openingModeName());
        assertEquals("GOMOKU", store.boardKindName());
        saved.put("search.mode", 11); saved.put("search.depth", "x");
        assertEquals(SearchSettings.DEFAULT_MODE, store.load().mode());
        assertEquals(SearchSettings.DEFAULT_DEPTH, store.load().depth());
    }
}
