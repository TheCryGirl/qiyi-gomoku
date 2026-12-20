package com.qiyi.board.settings;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 搜索设置的持久化（SharedPreferences，无第三方依赖）。
 *
 * <p>读取时会逐项做范围校验：越界或缺失的值回落到 {@link SearchSettings} 的默认值，
 * 因此手工改坏的配置不会让引擎收到非法参数。
 */
public final class SearchSettingsStore {

    private static final String FILE = "qiyi_settings";
    private static final String KEY_MODE = "search.mode";
    private static final String KEY_MOVETIME = "search.movetime_ms";
    private static final String KEY_DEPTH = "search.depth";
    private static final String KEY_THREADS = "search.threads";
    private static final String KEY_HASH = "search.hash_mb";
    private static final String KEY_MULTIPV = "search.multipv";
    private static final String KEY_BOARD = "ui.board_kind";
    private static final String KEY_FEN = "xiangqi.fen";
    private static final String KEY_GOMOKU = "gomoku.cells";
    private static final String KEY_GOMOKU_HISTORY = "gomoku.history";
    /** 五子棋规则名（GomokuRule.name()）。默认「无禁手」。 */
    private static final String KEY_GOMOKU_RULE = "gomoku.rule";
    /** 比赛开局模式名（OpeningMode.name()）。默认无禁手。 */
    private static final String KEY_OPENING_MODE = "gomoku.opening_mode";
    private static final String KEY_OPENING_STATE = "gomoku.opening_state";
    /** 象棋对局模式名（PlayMode.name()）。默认「规则对局」。 */
    private static final String KEY_XIANGQI_PLAY_MODE = "xiangqi.play_mode";
    /** 五子棋对局模式名（PlayMode.name()）。默认「规则对局」。 */
    private static final String KEY_GOMOKU_PLAY_MODE = "gomoku.play_mode";

    private final SharedPreferences prefs;

    public SearchSettingsStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    SearchSettingsStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    /** All fields sharing a game revision become visible with one apply(). */
    public BoardWrite boardWrite(String kind) {
        return new BoardWrite(prefs.edit().putString(KEY_BOARD, kind));
    }

    public static final class BoardWrite {
        private final SharedPreferences.Editor editor;

        private BoardWrite(SharedPreferences.Editor editor) { this.editor = editor; }

        public void saveXiangqiFen(String fen) { editor.putString(KEY_FEN, fen); }
        public void saveXiangqiPlayModeName(String mode) { editor.putString(KEY_XIANGQI_PLAY_MODE, mode); }
        public void saveGomokuCells(String cells) { editor.putString(KEY_GOMOKU, cells); }
        public void saveGomokuHistory(String history) { editor.putString(KEY_GOMOKU_HISTORY, history); }
        public void saveGomokuRuleName(String rule) { editor.putString(KEY_GOMOKU_RULE, rule); }
        public void saveGomokuPlayModeName(String mode) { editor.putString(KEY_GOMOKU_PLAY_MODE, mode); }
        public void saveOpeningModeName(String name) { editor.putString(KEY_OPENING_MODE, name); }
        public void saveOpeningState(String state) { editor.putString(KEY_OPENING_STATE, state); }
        public void apply() { editor.apply(); }
    }

    private String readString(String key, String fallback) {
        try {
            return prefs.getString(key, fallback);
        } catch (ClassCastException invalid) {
            return fallback;
        }
    }

    public SearchSettings load() {
        String modeName = readString(KEY_MODE, SearchSettings.DEFAULT_MODE.name());
        SearchSettings.Mode mode;
        try {
            mode = SearchSettings.Mode.valueOf(modeName);
        } catch (IllegalArgumentException e) {
            mode = SearchSettings.DEFAULT_MODE;
        }
        return new SearchSettings()
                .setMode(mode)
                .setMoveTimeMs(readInt(KEY_MOVETIME, SearchSettings.DEFAULT_MOVETIME_MS,
                        SearchSettings.MIN_MOVETIME_MS, SearchSettings.MAX_MOVETIME_MS))
                .setDepth(readInt(KEY_DEPTH, SearchSettings.DEFAULT_DEPTH,
                        SearchSettings.MIN_DEPTH, SearchSettings.MAX_DEPTH))
                .setThreads(readInt(KEY_THREADS, SearchSettings.DEFAULT_THREADS,
                        SearchSettings.MIN_THREADS, SearchSettings.MAX_THREADS))
                .setHashMb(readInt(KEY_HASH, SearchSettings.DEFAULT_HASH_MB,
                        SearchSettings.MIN_HASH_MB, SearchSettings.MAX_HASH_MB))
                .setMultiPv(readInt(KEY_MULTIPV, SearchSettings.DEFAULT_MULTI_PV,
                        SearchSettings.MIN_MULTI_PV, SearchSettings.MAX_MULTI_PV));
    }

    public void save(SearchSettings settings) {
        prefs.edit()
                .putString(KEY_MODE, settings.mode().name())
                .putInt(KEY_MOVETIME, settings.moveTimeMs())
                .putInt(KEY_DEPTH, settings.depth())
                .putInt(KEY_THREADS, settings.threads())
                .putInt(KEY_HASH, settings.hashMb())
                .putInt(KEY_MULTIPV, settings.multiPv())
                .apply();
    }

    // —— 界面状态：棋盘种类与两个棋盘的摆棋内容 ——

    public String boardKindName() {
        return readString(KEY_BOARD, null);
    }

    public void saveBoardKind(String name) {
        prefs.edit().putString(KEY_BOARD, name).apply();
    }

    public String xiangqiFen() {
        return readString(KEY_FEN, null);
    }

    public void saveXiangqiFen(String fen) {
        prefs.edit().putString(KEY_FEN, fen).apply();
    }

    public String gomokuCells() {
        return readString(KEY_GOMOKU, null);
    }

    public String gomokuHistory() {
        return readString(KEY_GOMOKU_HISTORY, "");
    }

    /** 缺少旧版未保存的字段属正常情况。错误类型则须暂停自动保存，避免静默覆盖。 */
    public boolean hasInvalidGomokuDataType() {
        try {
            for (String key : new String[]{KEY_GOMOKU, KEY_GOMOKU_HISTORY, KEY_OPENING_MODE,
                    KEY_OPENING_STATE, KEY_GOMOKU_RULE, KEY_GOMOKU_PLAY_MODE}) {
                prefs.getString(key, null);
            }
            return false;
        } catch (ClassCastException invalid) {
            return true;
        }
    }

    public void saveGomokuCells(String encoded) {
        prefs.edit().putString(KEY_GOMOKU, encoded).apply();
    }

    // —— 五子棋规则 ——

    /**
     * 读取保存的规则名。
     *
     * @return 保存的名称；从未保存过、或值被手工改坏成非字符串时返回 {@code null}
     *         （由调用方回落到默认规则 FREESTYLE）
     */
    public String gomokuRuleName() {
        return readString(KEY_GOMOKU_RULE, null);
    }

    /** 保存规则名；{@code null} 表示清除该项，下次读回即回落默认规则。 */
    public void saveGomokuRuleName(String name) {
        if (name == null) {
            prefs.edit().remove(KEY_GOMOKU_RULE).apply();
            return;
        }
        prefs.edit().putString(KEY_GOMOKU_RULE, name).apply();
    }

    // —— 对局模式 ——

    /** 保存的开局模式名；缺失或类型损坏时返回 {@code null}，由界面回落无禁手。 */
    public String openingModeName() {
        return readString(KEY_OPENING_MODE, null);
    }

    /** 保存开局模式名。 */
    public void saveOpeningModeName(String name) {
        if (name == null) {
            prefs.edit().remove(KEY_OPENING_MODE).apply();
            return;
        }
        prefs.edit().putString(KEY_OPENING_MODE, name).apply();
    }

    public String openingState() {
        return readString(KEY_OPENING_STATE, "");
    }

    public void saveOpeningState(String state) {
        prefs.edit().putString(KEY_OPENING_STATE, state == null ? "" : state).apply();
    }

    /**
     * 读取象棋对局模式名。
     *
     * @return 保存的名称；从未保存过或值被改坏时返回 {@code null}
     *         （由调用方回落到默认模式 RULE_BASED）
     */
    public String xiangqiPlayModeName() {
        return readString(KEY_XIANGQI_PLAY_MODE, null);
    }

    /** 保存象棋对局模式名。 */
    public void saveXiangqiPlayModeName(String name) {
        if (name == null) {
            prefs.edit().remove(KEY_XIANGQI_PLAY_MODE).apply();
            return;
        }
        prefs.edit().putString(KEY_XIANGQI_PLAY_MODE, name).apply();
    }

    /**
     * 读取五子棋对局模式名。
     *
     * @return 保存的名称；从未保存过或值被改坏时返回 {@code null}
     *         （由调用方回落到默认模式 RULE_BASED）
     */
    public String gomokuPlayModeName() {
        return readString(KEY_GOMOKU_PLAY_MODE, null);
    }

    /** 保存五子棋对局模式名。 */
    public void saveGomokuPlayModeName(String name) {
        if (name == null) {
            prefs.edit().remove(KEY_GOMOKU_PLAY_MODE).apply();
            return;
        }
        prefs.edit().putString(KEY_GOMOKU_PLAY_MODE, name).apply();
    }

    private int readInt(String key, int fallback, int min, int max) {
        int value;
        try {
            value = prefs.getInt(key, fallback);
        } catch (ClassCastException invalid) {
            return fallback;
        }
        if (value < min || value > max) {
            return fallback;
        }
        return value;
    }
}
