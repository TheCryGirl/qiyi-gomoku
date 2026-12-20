package com.qiyi.board;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.tabs.TabLayout;
import com.qiyi.board.engine.AbstractEngineBridge;
import com.qiyi.board.engine.EngineAssets;
import com.qiyi.board.engine.EngineBridge;
import com.qiyi.board.engine.EngineCallback;
import com.qiyi.board.engine.EngineInstaller;
import com.qiyi.board.engine.UnavailableEngine;
import com.qiyi.board.result.AnalysisFrames;
import com.qiyi.board.view.TableChrome;
import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.engine.PositionValidator;
import com.qiyi.board.model.ArrowSet;
import com.qiyi.board.model.Board;
import com.qiyi.board.model.BoardArrow;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.Fen;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.GomokuArchive;
import com.qiyi.board.model.GomokuPlacement;
import com.qiyi.board.model.GomokuRule;
import com.qiyi.board.model.OpeningFlow;
import com.qiyi.board.model.OpeningMode;
import com.qiyi.board.model.PlayMode;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;
import com.qiyi.board.model.XiangqiHint;
import com.qiyi.board.model.XiangqiInteraction;
import com.qiyi.board.result.FollowSession;
import com.qiyi.board.result.FollowText;
import com.qiyi.board.result.PickText;
import com.qiyi.board.result.PvTrail;
import com.qiyi.board.result.SearchPick;
import com.qiyi.board.settings.SearchSettings;
import com.qiyi.board.settings.SearchSettingsStore;
import com.qiyi.board.view.BoardFrame;
import com.qiyi.board.view.BoardView;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 唯一的 Activity。负责摆棋交互、棋种切换、搜索设置、FEN 导入导出与引擎分析编排。
 *
 * <p>所有棋类逻辑都在 {@code model} 包（纯 Java，可单测），引擎调用都在 {@code engine} 包，
 * 本类只做界面编排：不判断走子合法性、不计算分值、不生成任何引擎结果。
 * 引擎没给出的数字一律显示为「—」。
 */
public class MainActivity extends AppCompatActivity implements BoardView.OnBoardTouchListener {

    /** 摆棋工具：放置 / 擦除。 */
    private enum Tool { PLACE, ERASE }

    private GomokuBoard gomoku = new GomokuBoard();
    /** 比赛开局模式（无禁手 / 有禁手 / Swap2 / 三手交换五手两打）。 */
    private OpeningMode openingMode = OpeningMode.FREESTYLE;
    /** 开局状态机；盘面为空时从该模式开局初始阶段开始。 */
    private OpeningFlow openingFlow = new OpeningFlow(gomoku, OpeningMode.FREESTYLE);
    private final XiangqiBoard xiangqi = new XiangqiBoard();
    private final ArrowSet arrows = new ArrowSet();

    /** 两步操作的状态机：选中/预选都在这里，视图只按它高亮。 */
    private GomokuPlacement gomokuPlacement = new GomokuPlacement(gomoku);
    private final XiangqiInteraction xiangqiInteraction = new XiangqiInteraction(xiangqi);

    private BoardView boardView;
    private TextView statusText;
    private TextView engineText;
    private TextView resultTitle;
    private TextView resultText;
    private TextView summary, preview;
    private android.widget.ProgressBar winRate;
    private boolean dark;
    private boolean protectArchive;
    private Button analyzeXiangqiButton;
    private Button analyzeGomokuButton;
    private Button stopXiangqiButton;
    private Button stopGomokuButton;
    private LinearLayout palette;
    private RadioGroup kindGroup;
    private RadioGroup paletteGroup;
    private Button paletteToggleButton;
    private TextView titleText;
    private AlertDialog dialog;

    /** 素材栏是否展开。默认收起，符合「传统棋桌」主界面。 */
    private boolean paletteExpanded;

    /** 面板按钮列表（含「移动」与「擦除」），用于刷新选中态。 */
    private final List<Button> paletteButtons = new ArrayList<>();

    /** 「移动」按钮的标记，用来区分它是模式而不是某种棋子素材。 */
    private static final String PALETTE_MODE_TAG = "mode:move";

    private SearchSettingsStore store;
    private SearchSettings settings;

    /** 本应用只提供一种棋盘：不读取存档里的棋种，也不提供切换。 */
    private static final BoardKind SUPPORTED_KIND = BoardKind.GOMOKU;
    private BoardKind currentKind = SUPPORTED_KIND;
    private Tool tool = Tool.PLACE;

    /** 当前选中的摆棋素材：五子棋为黑/白子，象棋为某个棋子。 */
    private Piece palettePiece = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);

    /**
     * 五子棋是否由用户手动挑过颜色。
     *
     * <p>默认 false：落子颜色按行棋方自动切换。用户明确点过黑/白子后为 true，
     * 但自动换色仍然是主路径（需求要求确认后按 sideToMove 自动换色）。
     */
    private boolean manualGomokuColor;

    /** 正在进行的搜索句柄。 */
    private com.qiyi.board.engine.StopToken runningSearch;
    private long requestToken;
    private TableChrome tableChrome;
    private AnalysisFrames analysisFrames;
    private EngineBridge engine = new UnavailableEngine(SUPPORTED_KIND);
    private boolean preparingEngine;
    private String engineFailure;

    /** 引擎数据安装用的单线程池（复制权重不该占用主线程，也不该并发）。 */
    private final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor();

    /**
     * 本次搜索的候选聚合与首选判定（纯 Java，逻辑在 {@link SearchPick}，可单测）。
     * 只保留「当前这一轮」的结果 —— 换局面即整体清空，避免把旧局面的候选显示到新局面。
     */
    private final SearchPick pick = new SearchPick();

    /** 用户点了「停止」：结果可能不完整，展示时要说明。 */
    private boolean searchStopped;
    /** 与当前搜索 token 同轮的界面提示；渲染时不再查询活跃的开局阶段。 */
    private boolean roundOpeningBalance;
    private boolean roundSwap2ColorChoice;

    /**
     * 连续分析（跟随）：用户手动开始一轮之后，规则对局里每走一步就自动续算新盘面。
     *
     * <p>状态与判定都在 {@link FollowSession}（纯 Java，可单测）：本类只负责在正确的时机
     * 把「手动开始 / 一选上报 / 真正落子 / 停止」交给它，并把它的结论画到界面上。
     */
    private final FollowSession follow = new FollowSession();

    /** 结果区标题行里的「停止跟随」入口；只在跟随生效时显示。 */
    private Button stopFollowButton;

    /** 「上轮预测」箭头的颜色：与一选的红、候选的灰都不同，一眼能分开。 */
    private static final int COLOR_PREDICTION = 0xFF6A1B9A;

    // —— 这一击可能落在盘上的那一步棋：点击前记下真实起终点/落点，落子后再核对 ——

    /** 起点（象棋）或 -1（五子棋/未形成一条从起点到终点的着法）。 */
    private int tapFromRow = -1;
    private int tapFromCol = -1;
    /** 终点（两种棋都是落点）。 */
    private int tapToRow = -1;
    private int tapToCol = -1;
    /** 点击前轮到谁走；落子后必须换手才算「真正的一步」。 */
    private Piece.Kind sideBeforeTap;
    /** 这一步的引擎协议串（{@link PvTrail#protocolMove}）；{@code null} 表示这一击不可能成着。 */
    private String tappedMove;

    /** 本轮搜索起算时刻（仅用于 logcat 记录首个一选花了多久）。 */
    private long roundStartElapsedMs;
    /** 本轮是否已经记录过首个真实一选。 */
    private boolean firstPickLogged;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        getWindow().setBackgroundDrawable(null);

        store = new SearchSettingsStore(this);
        settings = store.load();

        boardView = findViewById(R.id.board_view);
        tableChrome = new TableChrome(this);
        tableChrome.adapt(1f, this::sizeBoard);
        tableChrome.updateBudget(settings);
        analysisFrames = new AnalysisFrames(boardView::postOnAnimation, () -> {
            renderCandidates();
            updateArrows();
        });
        statusText = findViewById(R.id.text_status);
        engineText = findViewById(R.id.text_engine);
        summary = findViewById(R.id.text_summary);
        preview = findViewById(R.id.text_preview);
        winRate = findViewById(R.id.win_rate);
        dark = getPreferences(MODE_PRIVATE).getBoolean("dark", false);
        findViewById(R.id.btn_theme).setOnClickListener(v -> toggleTheme());
        findViewById(R.id.btn_history).setOnClickListener(v -> showHistory());
        findViewById(R.id.text_rule).setOnClickListener(v -> showOpeningPicker());
        resultTitle = findViewById(R.id.text_result_title);
        resultText = findViewById(R.id.text_result);
        palette = findViewById(R.id.palette);
        kindGroup = findViewById(R.id.group_kind);
        titleText = findViewById(R.id.text_title);
        analyzeXiangqiButton = findViewById(R.id.btn_analyze);
        analyzeGomokuButton = findViewById(R.id.btn_analyze_gomoku);
        stopXiangqiButton = findViewById(R.id.btn_stop);
        stopGomokuButton = findViewById(R.id.btn_stop_gomoku);

        boardView.setOnBoardTouchListener(this);
        boardView.setArrowSet(arrows);
        arrows.setListener(set -> boardView.invalidate());

        applyEdgeToEdgeInsets();
        findViewById(R.id.table_scroll).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) sizeBoard();
        });

        findViewById(R.id.btn_undo).setOnClickListener(v -> onUndo());
        statusText.setOnClickListener(v -> {
            if (isSwap2ColorChoice()) {
                maybeShowOpeningChoice();
            }
        });
        findViewById(R.id.btn_flip).setOnClickListener(v -> boardView.setFlipped(!boardView.isFlipped()));
        findViewById(R.id.btn_clear).setOnClickListener(v -> onClear());
        findViewById(R.id.btn_reset).setOnClickListener(v -> onReset());
        findViewById(R.id.btn_swap_side).setOnClickListener(v -> onSwapSide());
        findViewById(R.id.btn_settings).setOnClickListener(v -> showSettingsDialog());
        findViewById(R.id.btn_toggle_result).setOnClickListener(v -> toggleResultPanel());
        paletteToggleButton = findViewById(R.id.btn_palette_toggle);
        paletteToggleButton.setOnClickListener(v -> togglePalette());
        stopXiangqiButton.setOnClickListener(v -> onStopSearch());
        stopGomokuButton.setOnClickListener(v -> onStopSearch());
        // 桌面上「分析」是唯一入口：搜索中它变成「停止」，避免多一个常驻按钮
        analyzeXiangqiButton.setOnClickListener(v -> onPrimaryAction());
        analyzeGomokuButton.setOnClickListener(v -> onAnalyze());

        // 独立跟随入口常驻底栏。
        installStopFollowButton();

        kindGroup.setOnCheckedChangeListener((group, checkedId) -> {
            BoardKind kind = checkedId == R.id.radio_xiangqi ? BoardKind.XIANGQI : BoardKind.GOMOKU;
            switchKind(kind);
        });

        restoreState();
        applyKindUi();
        invalidateAll();
        applyTableTheme();
        if (!isRuleBased()) setPaletteExpanded(true);
        maybeShowOpeningChoice();

        // 引擎数据（权重/配置）与本棋种引擎的装配放到后台线程，绝不占用主线程解压大权重
        prepareEngines();
    }

    // 盘面高度不随每轮 PV 长度跳动；超长内容和放大字体由外层滚动承接。
    private void sizeBoard() {
        if (tableChrome.wide()) return;
        View viewport = findViewById(R.id.table_scroll);
        View frame = findViewById(R.id.board_frame);
        boolean review = findViewById(R.id.scroll_result).getVisibility() == View.VISIBLE;
        int width = viewport.getWidth();
        int available = viewport.getHeight() - dp(330 + (paletteExpanded ? 54 : 0));
        int daily = Math.min(width, Math.max(Math.min(width, dp(300)), available));
        int height = review ? Math.max(dp(180), Math.min(Math.round(daily * .84f), available - dp(84))) : daily;
        ViewGroup.LayoutParams params = frame.getLayoutParams();
        if (width > 0 && params.height != height) {
            params.height = height;
            frame.setLayoutParams(params);
        }
    }

    private void toggleTheme() {
        dark = !dark;
        getPreferences(MODE_PRIVATE).edit().putBoolean("dark", dark).apply();
        applyTableTheme();
    }

    private void applyTableTheme() {
        int ink = getColor(dark ? R.color.night_ink : R.color.day_ink);
        int accent = getColor(dark ? R.color.night_accent : R.color.day_accent);
        int table = getColor(dark ? R.color.night_table : R.color.day_table);
        findViewById(R.id.root_layout).setBackgroundColor(table);
        if (android.os.Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(table);
            getWindow().setNavigationBarColor(table);
        }
        androidx.core.view.WindowInsetsControllerCompat bars = androidx.core.view.WindowCompat
                .getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!dark);
        bars.setAppearanceLightNavigationBars(!dark);
        tableChrome.apply(dark, R.id.btn_history, R.id.text_rule, R.id.text_preview);
        for (int id : new int[]{R.id.text_title, R.id.text_status, R.id.text_result_title, R.id.text_result,
                R.id.btn_undo, R.id.btn_flip, R.id.btn_palette_toggle, R.id.btn_history}) {
            ((TextView) findViewById(id)).setTextColor(ink);
        }
        for (int id : new int[]{R.id.btn_theme, R.id.btn_toggle_result, R.id.text_summary, R.id.text_rule}) {
            ((TextView) findViewById(id)).setTextColor(accent);
        }
        ((Button) findViewById(R.id.btn_theme)).setText(dark ? R.string.day : R.string.night);
        ((android.widget.ImageButton) findViewById(R.id.btn_settings)).setColorFilter(ink);
        engineText.setTextColor(getColor(dark ? R.color.warn_text : R.color.btn_stop_fill));
        winRate.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        updateActionButtons(runningSearch != null);
    }

    private void showHistory() {
        List<Integer> cells = gomoku.playedCells();
        StringBuilder moves = new StringBuilder();
        int number = 0;
        for (int cell : cells) {
            int row = cell / gomoku.cols(), col = cell % gomoku.cols();
            Piece piece = gomoku.get(row, col);
            if (piece == null) continue;
            if (moves.length() > 0) moves.append('\n');
            moves.append(++number).append(".    ")
                    .append(piece.kind() == Piece.Kind.BLACK ? "●  黑方    " : "○  白方    ")
                    .append(BoardFrame.labelFor(row, col, gomoku));
        }
        new AlertDialog.Builder(this).setTitle("棋谱 · 已记录 " + number + " 手")
                .setMessage(number == 0 ? "暂无着法。摆棋和旧存档只保留盘面，接着下的棋会从第 1 手记起。" : moves.toString())
                .setPositiveButton("关闭", null).show();
    }

    // —— 引擎准备 ——

    /**
     * targetSdk 35 起系统强制 edge-to-edge：内容会画到状态栏/导航栏底下，
     * 顶部棋种选项与底部按钮都会被遮住。这里按系统上报的 insets 给根布局加内边距，
     * 只改本 App 的布局，不动系统字体或主题。
     */
    private void applyEdgeToEdgeInsets() {
        // 显式开启 edge-to-edge：Android 15 强制生效，这里同时兼容 14 及以下，
        // 保证「顶部棋种选项 / 底部按钮被状态栏与导航栏遮住」的问题在所有版本上一致修复。
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(
                findViewById(R.id.root_layout), (view, insets) -> {
                    androidx.core.graphics.Insets bars = insets.getInsets(
                            androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                    | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                    view.setPadding(bars.left + dp(8), bars.top + dp(8),
                            bars.right + dp(8), bars.bottom + dp(8));
                    return insets;
                });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * 核验并修复本应用的引擎数据，仅在当前界面仍有效时接管引擎。
     *
     * <p>失败时明确显示原因，不静默回退、也不假装引擎可用。
     * 注意：引擎二进制在 nativeLibraryDir（可执行），数据在 filesDir（只读数据），
     * <b>不会</b>从 filesDir 执行任何东西。
     */
    private void prepareEngines() {
        if (preparingEngine || isDestroyed() || isFinishing()) return;
        preparingEngine = true;
        engineFailure = null;
        showEngineNotice("正在准备引擎数据……");
        android.content.Context app = getApplicationContext();
        backgroundExecutor.execute(() -> {
            String error = new EngineAssets(app).install((name, index, total) -> runOnUiThread(() -> {
                if (!isDestroyed() && !isFinishing()) showEngineNotice("正在更新引擎资源  " + index + "/" + total);
            }));
            if (Thread.currentThread().isInterrupted()) return;
            EngineBridge ready = error == null ? EngineInstaller.create(app, SUPPORTED_KIND) : null;
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                preparingEngine = false;
                if (ready == null) {
                    engineFailure = "引擎数据准备失败：" + error;
                } else {
                    engine = ready;
                    engineFailure = ready.unavailableReason();
                }
                updateEngineText();
            });
        });
    }

    // —— 状态恢复与持久化 ——

    private void restoreState() {
        currentKind = SUPPORTED_KIND;
        String fen = store.xiangqiFen();
        if (!TextUtils.isEmpty(fen)) {
            try {
                Fen.decodeInto(fen, xiangqi);
                xiangqi.clearHistory();
            } catch (Fen.FenFormatException e) {
                xiangqi.setupInitialPosition();
                xiangqi.clearHistory();
            }
        } else {
            xiangqi.setupInitialPosition();
            xiangqi.clearHistory();
        }
        String cells = store.gomokuCells();
        if (cells != null && !GomokuArchive.restore(gomoku, cells)) {
            protectArchive = true;
        }
        gomoku.clearHistory();
        // 规则必须在任何渲染/分析之前恢复：分析请求会按 board.rule() 自动快照
        openingMode = openingModeFromName(store.openingModeName(), ruleFromName(store.gomokuRuleName()));
        gomoku.setRule(openingMode.isRenju() ? GomokuRule.RENJU : GomokuRule.FREESTYLE);
        openingFlow = new OpeningFlow(gomoku, openingMode);
        String archived = store.openingState();
        if (protectArchive) {
            new AlertDialog.Builder(this).setTitle("棋盘存档异常")
                    .setMessage("原档已保留，自动保存已暂停。可在设置中确认用当前棋盘替换。")
                    .setPositiveButton("知道了", null).show();
        } else if (!TextUtils.isEmpty(archived) && !openingFlow.importState(archived)) {
            if (openingFlow.recoverLegacyRif(archived)) {
                toast("旧版未保存打点坐标，已保留交换决定，请重新打点");
            } else {
                protectArchive = true;
                new AlertDialog.Builder(this).setTitle("开局存档异常")
                        .setMessage("已保留原档。当前仅按盘面查看，暂不自动保存。若要用当前局面替换原档，请在设置中确认。")
                        .setPositiveButton("知道了", null).show();
            }
        }
        String history = store.gomokuHistory();
        if (!protectArchive && store.hasInvalidGomokuDataType()) {
            protectArchive = true;
            new AlertDialog.Builder(this).setTitle("棋局存档格式异常")
                    .setMessage("已保留原档，自动保存已暂停。请核对当前局面后再到设置中决定是否替换。")
                    .setPositiveButton("知道了", null).show();
        } else if (!protectArchive && !TextUtils.isEmpty(history)) {
            OpeningFlow replay = GomokuArchive.replayHistory(history, openingMode, cells, archived);
            if (replay != null) {
                openingFlow = replay;
                gomoku = replay.board();
                gomokuPlacement = new GomokuPlacement(gomoku);
            } else {
                protectArchive = true;
                new AlertDialog.Builder(this).setTitle("棋谱与存档不一致")
                        .setMessage("已保留原档，当前只恢复盘面和开局阶段。自动保存已暂停，核对后可在设置中用当前局面替换原档。")
                        .setPositiveButton("知道了", null).show();
            }
        }
        // 对局模式恢复
        xiangqi.setPlayMode(playModeFromName(store.xiangqiPlayModeName()));
        gomoku.setPlayMode(openingFlow.openingInProgress() ? PlayMode.RULE_BASED
                : playModeFromName(store.gomokuPlayModeName()));
        kindGroup.check(currentKind == BoardKind.XIANGQI ? R.id.radio_xiangqi : R.id.radio_gomoku);
    }

    /** 持久化的规则名 → 规则对象；未知/缺失值一律回落到默认（无禁手）。 */
    private GomokuRule ruleFromName(String name) {
        if (name == null) {
            return GomokuRule.FREESTYLE;
        }
        try {
            return GomokuRule.valueOf(name);
        } catch (IllegalArgumentException e) {
            return GomokuRule.FREESTYLE;
        }
    }

    /** 持久化的开局模式名；缺失时按旧版规则名回落。 */
    private OpeningMode openingModeFromName(String modeName, GomokuRule fallbackRule) {
        if (modeName != null) {
            try {
                return OpeningMode.valueOf(modeName);
            } catch (IllegalArgumentException ignored) {
                // 落到旧规则名
            }
        }
        return fallbackRule == GomokuRule.RENJU ? OpeningMode.RENJU : OpeningMode.FREESTYLE;
    }

    /** 持久化的对局模式名 → 对局模式对象；未知/缺失值回落到默认（规则对局）。 */
    private PlayMode playModeFromName(String name) {
        if (name == null) {
            return PlayMode.RULE_BASED;
        }
        try {
            return PlayMode.valueOf(name);
        } catch (IllegalArgumentException e) {
            return PlayMode.RULE_BASED;
        }
    }

    private void persistBoard() {
        if (protectArchive) return;
        SearchSettingsStore.BoardWrite snapshot = store.boardWrite(currentKind.name());
        snapshot.saveOpeningModeName(openingMode.name());
        snapshot.saveGomokuRuleName(gomoku.rule().name());
        snapshot.saveGomokuCells(GomokuArchive.encode(gomoku));
        snapshot.saveOpeningState(openingFlow.exportState());
        snapshot.saveGomokuHistory(openingFlow.exportHistory());
        snapshot.saveGomokuPlayModeName(gomoku.playMode().name());
        snapshot.apply();
    }

    /**
     * 切换五子棋规则。
     *
     * <p>规则影响走子合法性与引擎配置，因此：停掉在跑的搜索、清掉预选与旧箭头、
     * 清掉分析结果，但**不动盘面**（用户摆好的局面要保留）。同时持久化规则名并刷新标题。
     */
    /** 各开局模式的规则说明，显示在设置里。 */
    private String openingHint(OpeningMode mode) {
        switch (mode) {
            case FREESTYLE:
                return "无禁手：任意落子，五连及以上均算胜。";
            case RENJU:
                return "有禁手：黑方禁三三、四四、长连；白方无禁手且长连算胜。";
            case SWAP2:
                return "Swap2：先手先摆黑、白、黑三子；后手可执黑、执白，或再摆白、黑两子后由先手选色。";
            case RIF_THREE_SWAP_FIVE_TWO:
                return "三手交换五手两打：黑1天元、白2在3×3、黑3在5×5；白方可交换；白4任意；"
                        + "黑5放两个不同打点，白方删去一个后继续（黑方有禁手）。";
            case TARAGUCHI_10:
                return "塔拉山口-10：黑1天元、白2在3×3、黑3在5×5、白4在7×7，每步可交换；"
                        + "白4后黑方选择单打（9×9，可再交换）或十打（放10个打点，白留1个）。";
            case SOOSORV_8:
                return "索索夫-8：黑1天元、白2在3×3、黑3在5×5，可交换；白4任意并声明1~8个打点，"
                        + "可再交换；黑方放这些打点，白方保留1个、移除其余。";
            default:
                return "";
        }
    }

    /**
     * 切换五子棋开局模式。需要开局流程的模式会清盘并从开局第一步重新开始；
     * 无禁手/有禁手只改规则、保留盘面（与旧行为一致）。
     */
    private void applyOpeningMode(final OpeningMode mode) {
        if (openingMode == mode) {
            return;
        }
        if (mode.hasOpening() && hasStones()) {
            new AlertDialog.Builder(this)
                    .setTitle("切换开局模式")
                    .setMessage("切换为「" + mode.label() + "」会清空当前盘面，并从该模式的第一步重新开始。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("清空并开始", (d, w) -> applyOpeningModeNow(mode))
                    .show();
            return;
        }
        applyOpeningModeNow(mode);
    }

    private boolean hasStones() {
        for (int r = 0; r < gomoku.rows(); r++) {
            for (int c = 0; c < gomoku.cols(); c++) {
                if (!gomoku.isEmpty(r, c)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyOpeningModeNow(OpeningMode mode) {
        stopRunningSearch();
        follow.abort();
        gomokuPlacement.clearPending();
        arrows.clear();
        openingMode = mode;
        gomoku.setRule(mode.isRenju() ? GomokuRule.RENJU : GomokuRule.FREESTYLE);
        // 规则变了，引擎的配置（禁手/规则）也随之变化：放掉常驻会话，下一轮按新规则冷启动
        shutdownEngine(BoardKind.GOMOKU);
        if (mode.hasOpening()) {
            gomoku.setPlayMode(PlayMode.RULE_BASED);
            setPaletteExpanded(false);
            openingFlow = new OpeningFlow(gomoku, mode);
            openingFlow.restartOpening();
        } else {
            openingFlow = new OpeningFlow(gomoku, mode);
        }
        clearBoardSelection();
        updateTitle();
        syncPositionHighlights();
        renderCandidates();
        updateFollowControls();
        persistBoard();
        toast("已切换开局：" + mode.label());
        maybeShowOpeningChoice();
    }

    /**
     * 开局阶段接管一次点击：由 {@link OpeningFlow} 判位置约束、换手和两打候选。
     * 成功落子后走统一的盘面收尾，再按需要弹出交换/选色对话框。
     */
    private void handleOpeningTap(int row, int col) {
        OpeningFlow.Result result = openingFlow.tap(row, col);
        if (!result.handled()) {
            return;
        }
        if (!result.ok()) {
            toast(result.reason() == null ? "这一步不符合开局规则" : result.reason());
            syncHighlights();
            return;
        }
        // 开局候选即使未写入盘面，也改变了开局上下文；它不是用于连续分析的一步棋。
        onBoardChanged(null);
        maybeShowOpeningChoice();
    }

    private boolean isSwap2ColorChoice() {
        if (currentKind != BoardKind.GOMOKU) return false;
        OpeningFlow.Phase phase = openingFlow.phase();
        return phase == OpeningFlow.Phase.CHOOSE || phase == OpeningFlow.Phase.FIRST_CHOOSE;
    }

    /** Swap2 选色、RIF/塔拉/索索夫交换、十打/八打选择等按钮阶段：弹出当前可用选择。 */
    private void maybeShowOpeningChoice() {
        if (!openingFlow.isOpening()) {
            return;
        }
        OpeningFlow.Phase phase = openingFlow.phase();
        switch (phase) {
            case CHOOSE:
            case FIRST_CHOOSE:
                showSwap2ColorChoice(phase == OpeningFlow.Phase.FIRST_CHOOSE);
                break;
            case SWAP3:
            case T_SWAP1:
            case T_SWAP2:
            case T_SWAP3:
            case T_SWAP4:
            case T_SWAP5:
            case SO_SWAP1:
            case SO_SWAP2:
                forcedOpeningDialog("交换")
                        .setMessage("对方是否与当前执色方交换棋色？交换只记录执色，不改盘面与轮次。")
                        .setPositiveButton("交换", (d, w) -> afterOpeningChoice(openingFlow.swap()))
                        .setNegativeButton("不交换", (d, w) ->
                                afterOpeningChoice(openingFlow.declineSwap()))
                        .show();
                break;
            case T_CHOOSE_FIFTH:
                forcedOpeningDialog("塔拉山口-10：第 5 手")
                        .setMessage("单打：黑方在 9×9 内放一个第 5 手，之后还可交换一次。\n"
                                + "十打：黑方连放 10 个候选打点，白方保留 1 个，其余移除。")
                        .setPositiveButton("单打（9×9）", (d, w) ->
                                afterOpeningChoice(openingFlow.chooseSingleFifth()))
                        .setNegativeButton("十打（10 个打点）", (d, w) ->
                                afterOpeningChoice(openingFlow.chooseTenFifth()))
                        .show();
                break;
            case SO_DECLARE:
                forcedOpeningDialog("索索夫-8：声明打点数")
                        .setItems(new String[]{"1", "2", "3", "4", "5", "6", "7", "8"},
                                (d, which) ->
                                        afterOpeningChoice(openingFlow.declareFifthCount(which + 1)))
                        .show();
                break;
            case FIFTH_REMOVE:
                toast("请点选要删去的打点，另一个黑子保留在盘上");
                break;
            case T_TEN_CHOOSE:
            case SO_CHOOSE:
                toast("请点选要保留的打点，其余候选会自动移除");
                break;
            default:
                break;
        }
    }

    /**
     * 强制决定弹窗（交换、选色、声明、单打/十打）的统一入口。
     *
     * <p>这些阶段必须做选择才能继续，所以弹窗始终不可取消：没有开局撤销栈时（例如从存档恢复
     * 到交换阶段）不能靠返回键或空白处点掉弹窗逃过必选，否则界面停在按钮阶段、落子又全被拒绝。
     * 有撤销栈时额外给一条「继续撤销」，回退一步开局后按上一阶段重新显示棋盘或选择弹窗。
     * Swap2 选色另由 {@link #showSwap2ColorChoice(boolean)} 保留「返回棋盘分析」这条可重新
     * 打开的出口，它只用于先分析、不能落子。
     */
    private AlertDialog.Builder forcedOpeningDialog(String title) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(title).setCancelable(false);
        if (openingFlow.hasOpeningUndo()) {
            builder.setNeutralButton("继续撤销", (d, w) -> onUndo());
        }
        return builder;
    }

    private void showSwap2ColorChoice(boolean firstPlayer) {
        String[] options = firstPlayer ? new String[]{"执黑", "执白"}
                : new String[]{"执黑", "执白", "追加两子"};
        AlertDialog.Builder builder = forcedOpeningDialog(
                firstPlayer ? "Swap2：先手选择" : "Swap2：后手选择");
        builder.setItems(options, (d, which) -> {
            if (which == 0) {
                afterOpeningChoice(firstPlayer ? openingFlow.chooseFirstBlack()
                        : openingFlow.chooseBlack());
            } else if (which == 1) {
                afterOpeningChoice(firstPlayer ? openingFlow.chooseFirstWhite()
                        : openingFlow.chooseWhite());
            } else {
                afterOpeningChoice(openingFlow.chooseAddTwo());
            }
        });
        // 选色阶段可以先回棋盘分析：状态行「点此选择执色」随时能把弹窗重新打开，走子仍会被
        // 开局流程拒绝，所以这条退出路径不会越过必选；无撤销栈时只隐藏「继续撤销」。
        builder.setNegativeButton("返回棋盘分析", null);
        builder.show();
    }

    private void afterOpeningChoice(OpeningFlow.Result result) {
        if (!result.ok()) {
            toast(result.reason() == null ? "当前不能这样选择" : result.reason());
        } else {
            // 即使只交换执色、棋盘和轮次没变，也作废上一阶段的搜索；选择不是一步棋。
            onBoardChanged(null);
        }
        maybeShowOpeningChoice();
    }

    /** 切换当前棋盘的对局模式（自由摆棋 / 规则对局）。 */
    private void applyPlayMode(PlayMode mode) {
        if (currentKind == BoardKind.XIANGQI) {
            if (xiangqi.playMode() == mode) {
                return;
            }
            stopRunningSearch();
            follow.abort();
            xiangqiInteraction.clearSelection();
            arrows.clear();
            xiangqi.setPlayMode(mode);
            store.saveXiangqiPlayModeName(mode.name());
            toast("象棋已切换模式：" + mode.label());
        } else {
            if (gomoku.playMode() == mode) {
                return;
            }
            stopRunningSearch();
            follow.abort();
            gomokuPlacement.clearPending();
            arrows.clear();
            gomoku.setPlayMode(mode);
            if (!protectArchive) store.saveGomokuPlayModeName(mode.name());
            toast("五子棋已切换模式：" + mode.label());
        }
        if (mode == PlayMode.RULE_BASED) setPaletteExpanded(false);
        syncPositionHighlights();
        renderCandidates();
        updateFollowControls();
    }

    /** 顶部标题：棋种 + 五子棋规则标注。 */
    private void updateTitle() {
        if (titleText == null) {
            return;
        }
        if (currentKind == BoardKind.XIANGQI) {
            titleText.setText(getString(R.string.table_title_format,
                    getString(R.string.kind_short_xiangqi)));
        } else {
            titleText.setText(R.string.table_title);
            titleText.setContentDescription(getString(R.string.table_title_rule_format,
                    getString(R.string.kind_short_gomoku), openingMode.label()));
            ((TextView) findViewById(R.id.text_rule)).setText(getString(R.string.opening_label, openingMode.label()));
        }
    }

    // —— 棋种切换 ——

    private void switchKind(BoardKind kind) {
        if (kind != SUPPORTED_KIND || kind == currentKind) {
            return;
        }
        persistBoard();
        // 换棋种就放掉旧棋种的常驻引擎：两个引擎各带一份 ~128MB 权重，没有理由同时挂在内存里
        shutdownEngine(currentKind);
        currentKind = kind;
        stopRunningSearch();
        // 棋种变了：上一局的连续分析不该跟到另一副棋盘上
        follow.abort();
        arrows.clear();
        tool = Tool.PLACE;
        clearBoardSelection();
        if (kind == BoardKind.GOMOKU) {
            palettePiece = Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE);
        } else {
            palettePiece = Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
            // 象棋进入时默认是「移动已有棋子」模式：点棋子选中、再点目标落子
            xiangqiInteraction.clearPalette();
        }
        applyKindUi();
        invalidateAll();
    }

    /** 切换棋种时刷新面板、按钮与引擎状态提示。 */
    private void applyKindUi() {
        boardView.setBoard(currentBoard());
        boolean xiangqiKind = currentKind == BoardKind.XIANGQI;
        // btn_analyze 是桌面唯一主入口，必须始终可见；隐藏的只是旧的第二组按钮
        analyzeXiangqiButton.setVisibility(View.VISIBLE);
        analyzeGomokuButton.setVisibility(View.GONE);
        findViewById(R.id.panel_gomoku_actions).setVisibility(View.GONE);
        updateTitle();
        if (paletteToggleButton != null) {
            paletteToggleButton.setText(paletteExpanded
                    ? R.string.action_setup_hide : R.string.action_setup);
        }
        buildPalette();
        updateEngineText();
        updateStatus();
        renderCandidates();
        // 主按钮文字/样式随棋种与搜索状态刷新
        updateActionButtons(runningSearch != null);
    }

    private void showOpeningPicker() {
        final OpeningMode[] modes = OpeningMode.values();
        String[] labels = new String[modes.length];
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            labels[i] = modes[i].label();
            if (modes[i] == openingMode) {
                checked = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("开局")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    applyOpeningMode(modes[which]);
                    d.dismiss();
                    dismissDialog();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 「摆子」：展开素材栏并进入自由摆棋；再点收起，回到规则对局。 */
    private void togglePalette() {
        if (openingFlow.openingInProgress()) {
            toast("请先完成开局，再进入摆棋");
            return;
        }
        if (paletteExpanded) {
            setPaletteExpanded(false);
            applyPlayMode(PlayMode.RULE_BASED);
        } else {
            applyPlayMode(PlayMode.FREE_SETUP);
            setPaletteExpanded(true);
        }
    }

    /**
     * 展开/收起素材栏。
     *
     * <p>收起时要清掉选中与预选并回到「移动已有棋子」模式：素材栏看不见了，
     * 若还留着某种素材，下一步点击会默默覆盖目标格、用户无法察觉。
     */
    private void setPaletteExpanded(boolean expanded) {
        paletteExpanded = expanded;
        sizeBoard();
        View scroll = findViewById(R.id.scroll_palette);
        if (scroll != null) {
            scroll.setVisibility(expanded ? View.VISIBLE : View.GONE);
        }
        if (!expanded) {
            clearBoardSelection();
            tool = Tool.PLACE;
            xiangqiInteraction.clearPalette();
            if (currentKind == BoardKind.XIANGQI) {
                palettePiece = Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER);
            }
        }
        if (paletteToggleButton != null) {
            paletteToggleButton.setText(expanded
                    ? R.string.action_setup_hide : R.string.action_setup);
            paletteToggleButton.setSelected(expanded);
        }
        refreshPaletteSelection();
        syncHighlights();
    }

    private Board currentBoard() {
        return currentKind == BoardKind.XIANGQI ? xiangqi : gomoku;
    }

    /** 按棋种重建摆棋素材面板。 */
    private void buildPalette() {
        palette.removeAllViews();
        paletteGroup = new RadioGroup(this);
        paletteGroup.setOrientation(RadioGroup.HORIZONTAL);
        palette.addView(paletteGroup, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paletteButtons.clear();

        if (currentKind == BoardKind.GOMOKU) {
            // 五子棋落子颜色由轮次自动决定，面板只显示「下一手颜色」，不提供手动选色
            palette.addView(paletteHint());
        } else {
            // 象棋默认是「移动已有棋子」，第一项必须能明确回到移动模式
            addModeOption();
            addPaletteOption("帅", Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
            addPaletteOption("仕", Piece.of(Piece.Kind.RED, Piece.XiangqiType.ADVISOR));
            addPaletteOption("相", Piece.of(Piece.Kind.RED, Piece.XiangqiType.ELEPHANT));
            addPaletteOption("马", Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
            addPaletteOption("车", Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
            addPaletteOption("炮", Piece.of(Piece.Kind.RED, Piece.XiangqiType.CANNON));
            addPaletteOption("兵", Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER));
            addPaletteOption("将", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
            addPaletteOption("士", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.ADVISOR));
            addPaletteOption("象", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.ELEPHANT));
            addPaletteOption("马", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE));
            addPaletteOption("车", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT));
            addPaletteOption("炮", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CANNON));
            addPaletteOption("卒", Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER));
        }
        Button erase = new Button(this);
        erase.setText("擦除");
        stylePaletteButton(erase);
        erase.setOnClickListener(v -> {
            if (!allowBoardEditing()) return;
            tool = Tool.ERASE;
            // 换工具即清选择，避免上一件工具留下的预选/选中被误确认
            clearBoardSelection();
            refreshPaletteSelection();
            syncHighlights();
        });
        paletteButtons.add(erase);
        palette.addView(erase);
        refreshPaletteSelection();
    }

    /** 五子棋面板提示：说明颜色随轮次自动切换。 */
    private android.widget.TextView paletteHint() {
        android.widget.TextView tv = new android.widget.TextView(this);
        tv.setText("自动按轮次落子");
        tv.setTextColor(getResources().getColor(R.color.text_primary, getTheme()));
        tv.setTextSize(14f);
        tv.setGravity(Gravity.CENTER);
        tv.setBackgroundResource(R.drawable.bg_button);
        int pad = dp(12);
        tv.setPadding(pad, dp(8), pad, dp(8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        tv.setLayoutParams(params);
        return tv;
    }

    /** 象棋的「移动」入口：清掉摆棋素材，回到点棋子选中、再点目标落子。 */
    private void addModeOption() {
        Button move = new Button(this);
        move.setText("移动");
        stylePaletteButton(move);
        move.setTag(PALETTE_MODE_TAG);
        move.setOnClickListener(v -> {
            tool = Tool.PLACE;
            xiangqiInteraction.clearPalette();
            clearBoardSelection();
            refreshPaletteSelection();
            syncHighlights();
        });
        paletteButtons.add(move);
        palette.addView(move);
    }

    /** 面板按钮统一外观：不透明底 + 描边，与布局按钮保持一致。 */
    private void stylePaletteButton(Button button) {
        // 程序化创建的 Button 会继承主题 backgroundTint，把 shape 底盖成主题色；显式清空
        button.setBackgroundTintList(null);
        button.setBackgroundResource(R.drawable.bg_button);
        button.setTextColor(getResources().getColor(R.color.btn_text, getTheme()));
        button.setMinWidth(dp(64));
        button.setMinHeight(dp(44));
        int pad = dp(10);
        button.setPadding(pad, dp(6), pad, dp(6));
        button.setTextSize(14f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        button.setLayoutParams(params);
    }

    private void addPaletteOption(String label, final Piece piece) {
        Button button = new Button(this);
        button.setText(label);
        stylePaletteButton(button);
        button.setTag(piece);
        button.setOnClickListener(v -> {
            if (!allowBoardEditing()) return;
            palettePiece = piece;
            tool = Tool.PLACE;
            if (currentKind == BoardKind.XIANGQI) {
                xiangqiInteraction.setPalette(piece);
            } else {
                // 五子棋仍以自动换色为主：这里只记下手动偏好，落子时若与轮次冲突以自动为准
                manualGomokuColor = true;
                gomokuPlacement.clearPending();
            }
            refreshPaletteSelection();
            syncHighlights();
        });
        paletteButtons.add(button);
        palette.addView(button);
    }

    /**
     * 刷新面板选中态：当前素材/工具用 bg_button_selected 高亮。
     *
     * <p>纯视觉状态，只依赖 {@code tool} 与当前素材，不碰盘面，可重复调用。
     */
    private void refreshPaletteSelection() {
        for (Button button : paletteButtons) {
            Object tag = button.getTag();
            boolean active;
            if (PALETTE_MODE_TAG.equals(tag)) {
                active = tool == Tool.PLACE && currentKind == BoardKind.XIANGQI
                        && !xiangqiInteraction.hasPalette();
            } else if (tag instanceof Piece) {
                active = tool == Tool.PLACE && tag.equals(xiangqiInteraction.palette());
            } else {
                active = tool == Tool.ERASE;
            }
            button.setSelected(active);
            button.setBackgroundResource(active
                    ? R.drawable.bg_button_selected : R.drawable.bg_button);
            button.setBackgroundTintList(null);
            // 底色跟着选中态变，文字色必须一起变：深棕选中底配白字、米色底配近黑字，
            // 否则会出现「深底 + 近黑字」这类低对比组合。
            button.setTextColor(getResources().getColor(
                    active ? R.color.btn_primary_text : R.color.btn_text, getTheme()));
        }
    }

    // —— 摆棋交互 ——

    @Override
    public void onPointTapped(int row, int col) {
        // 每一击都重新记：上一击留下的「可能的一步」绝不能带到这一击上
        clearTapCandidate();
        // 开局状态机优先接管，切换开局前的擦除工具也不能绕过选色阶段。
        if (currentKind == BoardKind.GOMOKU && openingFlow.isOpening()) {
            handleOpeningTap(row, col);
            return;
        }
        if (tool == Tool.ERASE) {
            if (currentKind == BoardKind.GOMOKU) {
                if (gomokuPlacement.eraseTap(row, col).boardChanged()) {
                    onBoardChanged(null);
                } else {
                    syncHighlights();
                }
            } else {
                if (xiangqiInteraction.eraseTap(row, col).boardChanged()) {
                    onBoardChanged(null);
                } else {
                    syncHighlights();
                }
            }
            return;
        }
        if (currentKind == BoardKind.GOMOKU) {
            // 两步落子：第一下只预选，第二下同一点才落子并换手。
            // 颜色不传固定值，交给状态机按 sideToMove 自动取色，保证「确认后自动换色」。
            // 落点与点击前轮次先记下来：真落了子再核对「盘中确实多了一枚行棋方的子且已换手」。
            sideBeforeTap = gomoku.sideToMove();
            tapToRow = row;
            tapToCol = col;
            tappedMove = PvTrail.protocolMove(BoardKind.GOMOKU, -1, -1, row, col);
            Piece manual = manualGomokuPiece();
            GomokuPlacement.Result result = gomokuPlacement.tap(row, col, manual);
            if (result.kind() == GomokuPlacement.Result.Kind.FORBIDDEN) {
                // 禁手：盘面没变、也没换手，只提示原因并把高亮同步回去
                clearTapCandidate();
                String reason = result.forbiddenReason();
                toast(reason == null || reason.isEmpty()
                        ? getString(R.string.rule_forbidden_generic) : reason);
                syncHighlights();
                return;
            }
            if (result.boardChanged()) {
                onBoardChanged(tappedMove);
            } else {
                syncHighlights();
            }
            return;
        }
        if (xiangqiInteraction.hasPalette() || tool == Tool.ERASE) {
            XiangqiInteraction.Result result = tool == Tool.ERASE
                    ? xiangqiInteraction.eraseTap(row, col)
                    : xiangqiInteraction.tap(row, col);
            // 检查规则对局模式下的非法移动
            if (result.isInvalidMove()) {
                String reason = result.invalidReason();
                toast(reason == null || reason.isEmpty() ? "不符合象棋规则" : reason);
                syncHighlights();
                return;
            }
            if (result.boardChanged()) {
                onBoardChanged(null);
            } else {
                syncHighlights();
            }
            return;
        }
        // 走子模式：点击前选中点就是起点、被点的格就是终点，先记下真实起终点
        captureXiangqiMoveCandidate(row, col);
        XiangqiInteraction.Result result = xiangqiInteraction.tap(row, col);
        // 检查规则对局模式下的非法移动
        if (result.isInvalidMove()) {
            clearTapCandidate();
            String reason = result.invalidReason();
            toast(reason == null || reason.isEmpty() ? "不符合象棋规则" : reason);
            syncHighlights();
            return;
        }
        if (result.boardChanged()) {
            onBoardChanged(tappedMove);
        } else {
            syncHighlights();
        }
    }

    /**
     * 记下这一击可能形成的象棋着法：起点是点击前的选中点（盘上有子才算），终点是点击的格。
     *
     * <p>只记坐标，不做判断 —— 是否真的成着，由落子后的 {@link #consumeAppliedMove} 按盘面核对。
     */
    private void captureXiangqiMoveCandidate(int toRow, int toCol) {
        sideBeforeTap = xiangqi.sideToMove();
        if (!xiangqiInteraction.hasSelection()) {
            return;
        }
        int fromRow = xiangqiInteraction.selectedRow();
        int fromCol = xiangqiInteraction.selectedCol();
        if (xiangqi.get(fromRow, fromCol) == null) {
            return;
        }
        tapFromRow = fromRow;
        tapFromCol = fromCol;
        tapToRow = toRow;
        tapToCol = toCol;
        tappedMove = PvTrail.protocolMove(BoardKind.XIANGQI, fromRow, fromCol, toRow, toCol);
    }

    /** 丢掉「这一击可能的一步棋」，避免撤销/换边之后再被当成一步着法。 */
    private void clearTapCandidate() {
        tapFromRow = -1;
        tapFromCol = -1;
        tapToRow = -1;
        tapToCol = -1;
        sideBeforeTap = null;
        tappedMove = null;
    }

    /**
     * 核对这一击是否真的在盘上落下了一步合法着法。
     *
     * <p>只认事实：盘面确实按记录的起终点/落点变了、落点是行棋方的子、并且已经换手。
     * 三条缺一条就返回 {@code null} —— 宁可这一次不推进预测，也不把编辑动作当成一步棋。
     *
     * @param appliedMove 这一击记录的协议串；{@code null} 表示这一击不该成着
     * @return 真正发生的着法协议串；不是一步棋时返回 {@code null}
     */
    private String consumeAppliedMove(@Nullable String appliedMove) {
        int fromRow = tapFromRow;
        int fromCol = tapFromCol;
        int toRow = tapToRow;
        int toCol = tapToCol;
        Piece.Kind side = sideBeforeTap;
        clearTapCandidate();
        if (appliedMove == null || side == null) {
            return null;
        }
        if (toRow < 0 || toCol < 0) {
            // 只有真的记下了落点才可能成着：坐标缺失一律按「不是一步棋」处理（防御性检查）
            return null;
        }
        Board board = currentBoard();
        if (board.sideToMove() == side) {
            // 没换手：不是一步棋（撤除、摆子、擦除都可能不换手）
            return null;
        }
        if (currentKind == BoardKind.GOMOKU) {
            Piece placed = board.get(toRow, toCol);
            return placed != null && placed.kind() == side ? appliedMove : null;
        }
        if (fromRow < 0 || fromCol < 0) {
            return null;
        }
        if (board.get(fromRow, fromCol) != null) {
            // 起点还占着：棋子没有真的移走
            return null;
        }
        Piece moved = board.get(toRow, toCol);
        return moved != null && moved.kind() == side ? appliedMove : null;
    }

    /**
     * 五子棋落子颜色：默认按行棋方自动决定（{@code null} 表示让状态机取自 sideToMove）。
     *
     * <p>只有用户明确在面板上挑过黑/白子时才尊重手动选择；手动色与当前轮次不同时，
     * 仍然以状态机的自动取色为准，避免盘面颜色与轮次脱节。
     *
     * <p>规则对局模式下，强制按 sideToMove 自动取色，禁用手动颜色选择。
     */
    private Piece manualGomokuPiece() {
        // 规则对局模式下禁用手动颜色选择，确保严格轮次交替
        if (gomoku.playMode() == PlayMode.RULE_BASED) {
            return null;
        }
        if (!manualGomokuColor) {
            return null;
        }
        return palettePiece;
    }

    /**
     * 把状态机的选中点 / 预选点同步给棋盘视图并刷新。
     *
     * <p>第一击只改高亮，不碰局面：不触发搜索作废、不写盘，避免「点一下选中」把
     * 分析结果与持久化状态一起打乱。
     */
    private void syncHighlights() {
        if (currentKind == BoardKind.GOMOKU) {
            boardView.setPending(gomokuPlacement.hasPending(),
                    gomokuPlacement.pendingRow(), gomokuPlacement.pendingCol());
            boardView.setSelection(false, -1, -1);
        } else {
            boardView.setSelection(xiangqiInteraction.hasSelection(),
                    xiangqiInteraction.selectedRow(), xiangqiInteraction.selectedCol());
            boardView.setPending(xiangqiInteraction.hasPending(),
                    xiangqiInteraction.pendingRow(), xiangqiInteraction.pendingCol());
        }
        refreshHints();
        refreshPaletteSelection();
        updateStatus();
        boardView.invalidate();
    }

    /** 局面、规则或开局阶段变化才重新判禁手；点选、翻转、搜索重绘复用已有快照。 */
    private void syncPositionHighlights() {
        List<Integer> moves = gomoku.playedCells();
        boardView.setOpeningOffers(openingFlow.pendingOffers(), moves.isEmpty() ? -1 : moves.get(moves.size() - 1));
        boardView.setForbiddenPoints(currentKind == BoardKind.GOMOKU ? openingFlow.forbiddenPoints() : null);
        boardView.setWinningPoints(currentKind == BoardKind.GOMOKU ? gomoku.winningPoints() : null);
        syncHighlights();
    }

    /** 清掉两侧的选择 / 预选状态（切换棋种、清空、导入、换边等场合）。 */
    private void clearBoardSelection() {
        gomokuPlacement.clearPending();
        xiangqiInteraction.onExternalBoardChange();
    }

    /**
     * 棋盘被用户改动后的统一收尾：作废进行中的搜索、清除旧的箭头标注、
     * 持久化盘面并刷新界面。
     *
     * <p>箭头必须在这里清掉 —— 引擎给的是<b>旧局面</b>的推荐着法，
     * 局面一变它就不再有效，继续显示会误导。
     */
    private void onBoardEdited() {
        onBoardChanged(null);
    }

    /**
     * 盘面变化的唯一收尾入口。
     *
     * <p>分两条路：
     * <ul>
     *   <li>跟随生效 + 这一击确实在盘上落下了一步合法着法（{@code appliedMove} 核对通过）：
     *       消费这一步推进预测、立刻把下一手画出来，并对<b>实际新盘面</b>自动续算一轮；</li>
     *   <li>其它任何变化（撤销、清空、标准开局、换边、摆子、擦除、非法点击）：局面被编辑，
     *       跟随到此结束 —— 编辑出来的是「我想看的局面」，不是对局里走出的一步。</li>
     * </ul>
     *
     * @param appliedMove 这一击记录的协议着法；{@code null} 表示这次变化不是一步棋
     */
    private void onBoardChanged(@Nullable String appliedMove) {
        String legalMove = consumeAppliedMove(appliedMove);
        stopRunningSearch();
        arrows.clear();
        syncPositionHighlights();
        persistBoard();
        // 正常收局直接结束跟随，不把胜着当成自动分析失败。
        if (gameEnded() || !follow.active()) {
            follow.abort(); // 盘面已变，同盘重搜的历史提示不再适用。
            updateFollowControls();
            boardView.invalidate();
            return;
        }
        if (legalMove == null) {
            follow.abort();
            updateStatus();
            renderCandidates();
            updateArrows();
            updateFollowControls();
            boardView.invalidate();
            return;
        }
        follow.onLegalMove(currentKind, legalMove, positionTextFor(currentBoard()));
        // 走完一步立刻续算：预测已经在上面定好，onAnalyze 的 reset 不会把它抹掉
        startSearch(false);
        boardView.invalidate();
    }

    private void onUndo() {
        if (currentKind == BoardKind.GOMOKU
                && (openingFlow.openingInProgress() || openingFlow.hasOpeningUndo())) {
            if (!openingFlow.undo()) {
                toast("没有可撤销的开局操作");
                return;
            }
            stopRunningSearch();
            follow.abort();
            updateFollowControls();
            arrows.clear();
            if (openingFlow.openingInProgress() && !isRuleBased()) {
                gomoku.setPlayMode(PlayMode.RULE_BASED);
                setPaletteExpanded(false);
            }
            clearBoardSelection();
            syncPositionHighlights();
            persistBoard();
            updateStatus();
            boardView.invalidate();
            maybeShowOpeningChoice();
            return;
        }
        if (currentKind == BoardKind.XIANGQI) {
            // 一次撤销即还原源点、目标点与行棋方
            if (!xiangqiInteraction.undoTap()) {
                // 无可撤销内容时也要同步高亮：undoTap 已经清掉了选中态
                syncHighlights();
                toast("没有可撤销的操作");
                return;
            }
        } else {
            gomokuPlacement.clearPending();
            if (!gomoku.canUndo()) {
                syncHighlights();
                toast("没有可撤销的操作");
                return;
            }
            gomoku.undo();
        }
        onBoardEdited();
    }

    private void onClear() {
        new AlertDialog.Builder(this)
                .setTitle("清空棋盘")
                .setMessage(currentKind == BoardKind.XIANGQI
                        ? "将移除全部棋子（可撤销）。" : openingMode.hasOpening()
                        ? "将清空棋盘和开局历史，回到比赛开局第一手。此操作不可撤销。"
                        : "将移除全部落子（可撤销）。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    if (!allowBoardEditing()) return;
                    clearBoardSelection();
                    if (currentKind == BoardKind.XIANGQI) {
                        xiangqi.clearAll();
                    } else {
                        resetGomokuPosition();
                    }
                    onBoardEdited();
                })
                .show();
    }

    private void resetGomokuPosition() {
        if (openingMode.hasOpening()) {
            openingFlow.restartOpening();
            setPaletteExpanded(false);
        } else {
            // 普通摆棋保留工具栏和棋盘自身的整盘撤销记录。
            gomoku.reset();
            openingFlow = new OpeningFlow(gomoku, openingMode);
        }
    }

    private void confirmOpeningRestart(Runnable restart) {
        if (currentKind == BoardKind.GOMOKU && openingMode.hasOpening() && hasStones()) {
            new AlertDialog.Builder(this).setTitle("重新开局？")
                    .setMessage("将清空棋盘、棋谱和开局决定，回到第一手。此操作不可撤销。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("重新开局", (d, w) -> restart.run())
                    .show();
            return;
        }
        restart.run();
    }

    private void onReset() {
        confirmOpeningRestart(() -> {
            clearBoardSelection();
            if (currentKind == BoardKind.XIANGQI) {
                xiangqi.setupInitialPosition();
            } else {
                resetGomokuPosition();
            }
            onBoardEdited();
        });
    }

    private boolean allowBoardEditing() {
        if (currentKind == BoardKind.GOMOKU && openingFlow.openingInProgress()) {
            toast("开局阶段不能摆棋或擦除；请在设置里重新开局");
            return false;
        }
        PlayMode mode = currentKind == BoardKind.XIANGQI ? xiangqi.playMode() : gomoku.playMode();
        if (mode == PlayMode.FREE_SETUP) return true;
        toast("现在是对局。要摆子，点下面的「摆子」。");
        return false;
    }

    private void onSwapSide() {
        if (!allowBoardEditing()) return;
        Board board = currentBoard();
        clearBoardSelection();
        if (currentKind == BoardKind.XIANGQI) {
            board.setSideToMove(board.sideToMove() == Piece.Kind.RED
                    ? Piece.Kind.BLACK : Piece.Kind.RED);
        } else {
            board.setSideToMove(board.sideToMove() == Piece.Kind.BLACK
                    ? Piece.Kind.WHITE : Piece.Kind.BLACK);
        }
        // 轮次变了，旧一轮的分析结果与箭头都已失效（与 onBoardEdited 一致）
        stopRunningSearch();
        follow.abort();
        arrows.clear();
        persistBoard();
        // clearBoardSelection() 清的是模型层选择态，必须 syncHighlights 才能把
        // BoardView 里缓存的高亮一并清掉；换边只在自由摆棋可用，禁手提示始终为空。
        syncHighlights();
        renderCandidates();
        updateFollowControls();
    }

    /** 刷新象棋局势提示缓存并与当前盘面绑定；五子棋或无提示时清空，避免画到别棋种上。 */
    private void refreshHints() {
        if (currentKind == BoardKind.XIANGQI) {
            xiangqiInteraction.refreshHints();
            XiangqiHint hint = xiangqiInteraction.hints();
            boardView.setHints(hint.isEmpty() ? null : hint);
        } else {
            boardView.setHints(null);
        }
    }

    /**
     * 状态行：只放 1~2 行有效信息（轮到谁 + 当前模式/进度）。
     *
     * <p>棋种已由顶部标题表达，这里不再重复；工具文案按**真实模式**取：
     * 象棋无素材时是「移动棋子」而不是「落子：兵」；五子棋颜色跟行棋方自动变，
     * 不能读面板里可能过期的 palettePiece。
     */
    private void updateStatus() {
        boolean canChooseColor = isSwap2ColorChoice();
        statusText.setClickable(canChooseColor);
        statusText.setFocusable(canChooseColor);
        if (currentKind == BoardKind.GOMOKU && openingFlow.openingInProgress()) {
            statusText.setText(canChooseColor ? "点此选择执色，也可先分析棋盘" : openingFlow.statusText());
            return;
        }
        if (currentKind == BoardKind.GOMOKU && isRuleBased()) {
            switch (gomoku.outcome()) {
                case BLACK_WIN: statusText.setText(R.string.black_wins); return;
                case WHITE_WIN: statusText.setText(R.string.white_wins); return;
                case BOTH: statusText.setText(R.string.both_connected); return;
                case FULL: statusText.setText(R.string.board_full); return;
                case PLAYING: break;
            }
        }
        Board board = currentBoard();
        boolean red = currentKind == BoardKind.XIANGQI && board.sideToMove() == Piece.Kind.RED;
        boolean black = board.sideToMove() == Piece.Kind.BLACK;
        String side = currentKind == BoardKind.XIANGQI ? (red ? "红方" : "黑方") : (black ? "黑方" : "白方");
        StringBuilder sb = new StringBuilder(black ? "●  " : "○  ").append(side).append("落子");
        if (currentKind == BoardKind.GOMOKU) {
            int n = gomoku.playedCells().size();
            if (n > 0) sb.append("    已记录 ").append(n).append(" 手");
        }
        if (currentKind == BoardKind.XIANGQI) {
            XiangqiHint qHint = xiangqiInteraction.hints();
            if (qHint.inCheck()) {
                sb.append("，被将军");
            }
        }
        if (currentKind == BoardKind.GOMOKU && gomoku.hasFiveInARow()) {
            sb.append("，已经连成五子");
        }
        statusText.setText(sb.toString());
    }

    private boolean gameEnded() {
        return currentKind == BoardKind.GOMOKU && isRuleBased()
                && gomoku.outcome() != GomokuBoard.Outcome.PLAYING;
    }

    /** 当前工具模式短语，必须与真实状态一致。 */
    private String modeText() {
        if (tool == Tool.ERASE) {
            return "擦除";
        }
        if (currentKind == BoardKind.XIANGQI) {
            return xiangqiInteraction.hasPalette()
                    ? "摆「" + palettePiece.displayName() + "」" : "移动棋子";
        }
        Piece next = gomokuPlacement.nextPiece();
        return "落子 " + (next == null ? "—" : next.displayName());
    }

    /** 两步操作的当前进度短句；空闲时返回空串，不占显示行。 */
    private String stepHint() {
        if (currentKind == BoardKind.XIANGQI) {
            if (xiangqiInteraction.hasPending()) {
                return "已选 " + boardView.coordinateLabel(xiangqiInteraction.pendingRow(),
                        xiangqiInteraction.pendingCol(), xiangqi) + " · 再点确认";
            }
            if (xiangqiInteraction.hasSelection()) {
                return "已选 " + boardView.coordinateLabel(xiangqiInteraction.selectedRow(),
                        xiangqiInteraction.selectedCol(), xiangqi) + " · 点目标移动";
            }
            return "";
        }
        if (gomokuPlacement.hasPending()) {
            return "已选 " + (char) ('A' + gomokuPlacement.pendingCol())
                    + (gomokuPlacement.pendingRow() + 1) + " · 再点落子";
        }
        return "";
    }

    /**
     * 引擎提示的唯一显示出口：{@code text == null} 隐藏，非 null 显示。
     *
     * <p>传统棋桌主界面不常驻引擎握手信息，只有「准备中 / 未接入 / 出错」才需要占位提示。
     * 引擎的真实状态改由「分析」时的对话框说明。
     */
    private void showEngineNotice(String text) {
        if (engineText == null) {
            return;
        }
        if (text == null) {
            engineText.setText("");
            engineText.setVisibility(View.GONE);
            return;
        }
        engineText.setText(text);
        engineText.setVisibility(View.VISIBLE);
    }

    /**
     * 引擎状态刷新：无论可用与否都不在桌面上常驻引擎说明。
     *
     * <p>桌面底部原来会挂一行「引擎未接入：…」的长描述，视觉上是一条常驻小字。
     * 现在改为一律隐藏 —— 引擎的真实状态改为在需要时（点「分析」）用对话框说明。
     * 引擎本身与许可资源不受影响。
     */
    private void updateEngineText() {
        if (preparingEngine) return;
        if (engineFailure != null) showEngineNotice(engineFailure);
        else showEngineNotice(null);
    }

    private void invalidateAll() {
        boardView.setBoard(currentBoard());
        syncPositionHighlights();
        boardView.invalidate();
        updateStatus();
    }

    // —— 搜索 / 设置 ——

    private void onAnalyze() {
        startSearch(true);
    }

    /**
     * 起一轮搜索。
     *
     * @param manual {@code true} = 用户点「分析」；{@code false} = 连续分析在落子后自动续算。
     *               只有手动那一轮可能开启跟随，并且只在规则对局里开启；自动续算不会改变
     *               跟随状态，因此「没点分析」绝不会被自动算下去。
     */
    private void startSearch(boolean manual) {
        startSearch(manual, false);
    }

    private void startSearch(boolean manual, boolean continuous) {
        Board board = currentBoard();
        EngineBridge bridge = engine;

        // 1) 局面自检：非法局面绝不送进原生引擎
        PositionValidator.Result valid = PositionValidator.validate(board);
        if (!valid.ok()) {
            if (manual) {
                new AlertDialog.Builder(this)
                        .setTitle("这个局面无法分析")
                        .setMessage(valid.message())
                        .setPositiveButton("知道了", null)
                        .show();
            } else {
                // 自动续算失败不弹窗打断对局，但必须说清为什么停下，并丢掉旧的 PV/深度
                showFollowStopped("这个局面无法分析：" + valid.message());
            }
            return;
        }
        // 2) 引擎可用性：不可用就明确说清楚，不显示任何着法或分数
        if (preparingEngine) {
            if (manual) toast("引擎校验中，请稍后再试");
            else showFollowStopped("引擎尚未就绪");
            return;
        }
        if (engineFailure != null || !bridge.isAvailable()) {
            String reason = engineFailure != null ? engineFailure : bridge.unavailableReason();
            if (manual) {
                new AlertDialog.Builder(this)
                        .setTitle("引擎不可用")
                        .setMessage(reason
                                + "\n\n因此不会显示着法、分数或胜率。摆棋功能不受影响。"
                                + "\n\n当前搜索参数：" + settings.summary())
                        .setNegativeButton("关闭", null)
                        .setPositiveButton("重新校验", (d, w) -> {
                            stopRunningSearch();
                            follow.abort();
                            arrows.clear();
                            shutdownEngine(SUPPORTED_KIND);
                            prepareEngines();
                        })
                        .show();
            } else {
                showFollowStopped("引擎不可用：" + reason);
            }
            return;
        }

        // 3) 记录本轮根局面：同一局面重搜时保留上一轮的一选与已完成深度
        String position = positionTextFor(board);
        boolean openingBalance = currentKind == BoardKind.GOMOKU && openingFlow.opponentMaySwap();
        boolean swap2ColorChoice = isSwap2ColorChoice();
        if (manual) {
            follow.startManual(position, continuous && isRuleBased() && !swap2ColorChoice);
        } else {
            follow.beginAutoRound(position);
        }

        // 4) 起新一轮：token 自增让所有旧回调作废
        stopRunningSearch();
        requestToken++;
        final long token = requestToken;
        arrows.clear();
        pick.reset();
        searchStopped = false;
        roundOpeningBalance = openingBalance;
        roundSwap2ColorChoice = swap2ColorChoice;
        roundStartElapsedMs = SystemClock.elapsedRealtime();
        firstPickLogged = false;
        // 预测（上轮预测）与上一轮历史在下面 renderCandidates 里立刻补回来，不留在「分析中…」
        resultText.setText("");
        updateActionButtons(true);

        com.qiyi.board.engine.SearchRequest request = com.qiyi.board.engine.SearchRequest
                .builder(board, position, token)
                .byDepth(settings.mode() == SearchSettings.Mode.DEPTH)
                .depth(settings.depth())
                .moveTimeMillis(settings.moveTimeMs())
                .threads(settings.threads())
                .hashMb(settings.hashMb())
                .multiPv(settings.multiPv())
                .balance(openingBalance)
                .blockedMoves(openingBalance ? openingBlockedMoves() : java.util.Collections.emptyList())
                // 深度模式下用户不会主动点停止，给一个兜底墙钟期限：
                // 深度 N 至少 60 秒、每级再给 15 秒上限（深度 12 → 180 秒），避免引擎卡死后界面永远停在「分析中…」。
                // 期限不能给太紧：手机上深度 20+ 的正常搜索会跑很久，误杀比等更糟。
                // 按时间模式则是「用户设定时间 + 余量」。
                .watchdogMillis(settings.mode() == SearchSettings.Mode.DEPTH
                        ? Math.max(60_000L, settings.depth() * 15_000L)
                        : settings.moveTimeMs() + 10_000L)
                .build();

        com.qiyi.board.engine.StopToken launched = bridge.search(request, new EngineCallback() {
            @Override
            public void onProgress(EngineResult result) {
                if (result == null || isStale(result.requestToken(), token)) {
                    return;
                }
                runOnUiThread(() -> {
                    if (isStale(token, requestToken)) {
                        return;
                    }
                    pick.merge(result);
                    // 只有当前一选（序号 1）的上报能替换预测；候选 2 起交给 SearchPick 归位
                    follow.noteFirstPick(currentKind, pick.firstMove(), pick.firstDepth(),
                            pvOfFirstCandidate());
                    logFirstPickOnce();
                    analysisFrames.request();
                });
            }

            @Override
            public void onFinished(EngineResult result, boolean failed, String errorMessage) {
                if (result != null && isStale(result.requestToken(), token)) {
                    return;
                }
                runOnUiThread(() -> {
                    if (isStale(token, requestToken)) {
                        return;
                    }
                    analysisFrames.cancel();
                    requestToken++; // 封闭本轮，迟到的进度不能覆盖最终结果。
                    runningSearch = null;
                    updateActionButtons(false);
                    if (failed) {
                        // 失败就是没有可信结果：旧的首选箭头必须一起清掉，
                        // 否则棋盘上还留着上一轮的箭头，和「未得到结果」的说明互相矛盾。
                        // 这一轮的 PV 也一个 token 都不留：结束跟随，下次不能拿它当续着依据。
                        follow.abort();
                        arrows.clear();
                        pick.reset();
                        String reason = TextUtils.isEmpty(errorMessage) ? "引擎未返回可用结果" : errorMessage;
                        resetSummary("分析结束（未得到结果）", reason);
                        resultText.setText(getString(R.string.search_error, reason));
                        updateStatus();
                        updateFollowControls();
                        return;
                    }
                    if (result != null) {
                        pick.merge(result);
                    }
                    // 以结束行（bestmove / Rapfi 裸坐标）为准显示最终着法
                    pick.markFinished();
                    if (pick.finalWasNoLegalMove()) {
                        // 引擎说这个局面没有合法着法：这一局已经走不下去，跟随到此结束
                        follow.abort();
                    } else {
                        // 结束行确认的着法同样是「当前一选」：有 PV 就记进变例，裸坐标一致则保留旧变例
                        follow.noteFirstPick(currentKind,
                                pick.hasFinalMove() ? pick.finalMove() : pick.firstMove(),
                                pick.finalMatchesPvFirst() ? pick.finalDepth() : EngineResult.UNKNOWN,
                                pvOfFirstCandidate());
                    }
                    logFirstPickOnce();
                    renderCandidates();
                    updateArrows();
                    updateStatus();
                    updateFollowControls();
                });
            }
        });
        if (isStale(token, requestToken)) return; // 同步失败或已结束，不复活旧任务。
        runningSearch = launched;
        renderCandidates();
        updateArrows();
        updateFollowControls();
        if (manual && follow.active()) {
            toast("连续分析：已开启跟随（落子后自动分析新盘面）");
        }
    }

    /** 开局范围外的空点转成 Rapfi 使用的 x,y（列,行）坐标。 */
    private List<String> openingBlockedMoves() {
        BitSet blocked = openingFlow.blockedAnalysisPoints();
        List<String> moves = new ArrayList<>(blocked.cardinality());
        int cols = gomoku.cols();
        for (int point = blocked.nextSetBit(0); point >= 0; point = blocked.nextSetBit(point + 1)) {
            moves.add(point % cols + "," + point / cols);
        }
        return moves;
    }

    /** 当前是否规则对局（跟随只在这种模式下有意义：有轮次、有合法性）。 */
    private boolean isRuleBased() {
        PlayMode mode = currentKind == BoardKind.XIANGQI ? xiangqi.playMode() : gomoku.playMode();
        return mode == PlayMode.RULE_BASED;
    }

    /** 候选 1 的 PV（原始 token）；没有时为 {@code null}。候选 2 起永远不会被当变例。 */
    private List<String> pvOfFirstCandidate() {
        EngineResult first = pick.candidate(1);
        return first == null ? null : first.principalVariation();
    }

    /**
     * 只输出一行 logcat：首个真实一选的深度与从本轮起算的毫秒数。
     *
     * <p>用于手机实测冷/热路径，不进界面、不影响展示；不把上轮预测算进这个数。
     */
    private void logFirstPickOnce() {
        if (firstPickLogged || pick.firstMove() == null) {
            return;
        }
        firstPickLogged = true;
        long elapsed = SystemClock.elapsedRealtime() - roundStartElapsedMs;
        android.util.Log.i("MainActivity", "首个一选 depth=" + unknownAsDash(pick.firstDepth())
                + " selDepth=" + unknownAsDash(pick.firstSelDepth())
                + " 起算 " + elapsed + " ms");
    }

    /** 用户点「停止」：立即返回，实际回收在后台线程完成。 */
    private void onStopSearch() {
        analysisFrames.cancel();
        com.qiyi.board.engine.StopToken token = runningSearch;
        // 停止就是结束这一轮连续分析：之后的落子不再自动续算
        follow.stop();
        if (token == null) {
            renderCandidates();
            updateArrows();
            updateFollowControls();
            return;
        }
        // 先作废 token，保证任何在途回调都被丢弃
        requestToken++;
        token.stop();
        runningSearch = null;
        searchStopped = true;
        updateActionButtons(false);
        // 停止也是「有结果但不完整」：保留已经拿到的首选，并说明它不完整
        renderCandidates();
        updateArrows();
        updateFollowControls();
    }

    /**
     * 渲染结果面板。
     *
     * <p>文字与箭头都由 {@link PickText} 从同一份 {@link SearchPick} 生成：进度阶段只说
     * 候选 1 的首选（棋盘坐标 + 已搜深度），结束阶段只认结束行给的最终着法。
     */
    private void renderCandidates() {
        PickText.State state = resultState();
        if (roundSwap2ColorChoice) {
            resetSummary(PickText.swap2ColorEstimate(pick, state), "选色参考");
            resultText.setText("选色参考");
            return;
        }
        // 跟随中、有预测、或有上一轮历史时，面板本身就是「连续分析」的说明与停止入口，不能藏
        boolean followInfo = follow.active() || follow.prediction() != null
                || follow.previousFirstMove() != null;
        if (pick.isEmpty() && state == PickText.State.PROGRESS && !followInfo) {
            // 搜索还没给任何东西：不留一块空区域占着屏幕
            resultText.setText("（尚无结果）");
            resetAnalysisCard();
            return;
        }
        // 停止/结束即使一条结果都没有也要显示：「已停止（还没有首选）」「无最终着法」
        // 这类说明只有在这里才看得到，藏起面板等于什么也没说。
        BoardKind kind = currentKind;
        int rows = currentBoard().rows();
        int cols = currentBoard().cols();
        PickText.Labeler labels = coordinateLabels();
        String followTitle = FollowText.title(follow, pick, state, kind, rows, cols, labels);
        EngineResult first = pick.candidate(1);
        boolean trusted = first != null && pick.firstMove() != null && !pick.finalWasNoLegalMove()
                && (!pick.hasFinalMove() || pick.finalMatchesPvFirst()) && followTitle == null;
        boolean expanded = tableChrome.expanded();
        String quick = expanded ? PickText.reviewRows(pick, rows, cols, labels)
                : PickText.preview(pick, rows, cols, labels);
        if (!expanded) preview.setText(quick.isEmpty() ? "暂无候选变化" : quick);
        if (trusted && first.hasWinRate()) {
            String side = first.winRateSide() == null ? "行棋方" : first.winRateSide() == Piece.Kind.BLACK ? "黑方" : "白方";
            String move = PickText.shortMove(kind, PickText.primaryMove(pick, state), rows, cols, labels);
            String prefix = state == PickText.State.STOPPED ? "已停止 · " : roundOpeningBalance ? "平衡点 · " : "首选 · ";
            summary.setText(String.format(java.util.Locale.CHINA, "%s%s    %s胜率 %.1f%%", prefix, move, side, first.winRate() * 100));
            resultTitle.setText(getString(R.string.depth_header, unknownAsDash(first.depth())));
            winRate.setProgress((int) Math.round(first.winRate() * 1000));
            winRate.setVisibility(View.VISIBLE);
        } else {
            resultTitle.setText(R.string.engine_title);
            summary.setText(followTitle != null ? followTitle : PickText.title(pick, kind, rows, cols, state, labels));
            winRate.setVisibility(View.GONE);
        }
        if (!expanded) return;
        StringBuilder body = new StringBuilder(
                pick.isEmpty() ? "" : PickText.panel(pick, kind, rows, cols, state, labels));
        if (!pick.isEmpty() && roundOpeningBalance) {
            body.insert(0, "这一步尽量让双方接近。\n");
        }
        String notes = FollowText.notes(follow, kind, rows, cols, labels);
        if (!notes.isEmpty()) {
            if (body.length() > 0) {
                body.append("\n\n");
            }
            body.append(notes);
        }
        if (body.length() == 0) {
            // 既没有结果也没有连续分析说明：把正在用的参数写在正文里（原来写在标题上）
            body.append(searchStopped ? "已停止（尚无结果）" : "分析中…（" + settings.summary() + "）");
        }
        if (trusted && !first.principalVariation().isEmpty()) {
            body.append("\n首选完整变化：").append(String.join("  ", first.principalVariation()));
        }
        if (!quick.isEmpty()) body.insert(0, quick + "\n\n");
        resultText.setText(body.toString());
    }

    /** 面板状态：搜索中 / 用户停止 / 已结束。 */
    private PickText.State resultState() {
        if (runningSearch != null) {
            return PickText.State.PROGRESS;
        }
        if (searchStopped) {
            return PickText.State.STOPPED;
        }
        return pick.finished() ? PickText.State.FINISHED : PickText.State.PROGRESS;
    }

    /**
     * 坐标文字直接用棋盘自己的标注（{@link BoardFrame#labelFor}），
     * 保证面板上写的坐标与棋盘边上画的一字不差。
     */
    private PickText.Labeler coordinateLabels() {
        Board board = currentBoard();
        return (row, col) -> BoardFrame.labelFor(row, col, board);
    }

    /**
     * 把首选/最终着法与其余候选画成棋盘箭头：首选用红色，其余灰色，标签为候选序号。
     *
     * <p>箭头与面板文字出自同一份 {@link PickText#arrows}，红箭头指的就是文字里写的那一步；
     * 没有首选时一个红箭头都不画（候选 2 起只以灰箭头出现），坐标对不上棋盘的着法不画。
     */
    private void updateArrows() {
        if (roundSwap2ColorChoice) {
            arrows.clear();
            return;
        }
        List<BoardArrow> list = new ArrayList<>();
        BoardKind kind = currentKind;
        int rows = currentBoard().rows();
        int cols = currentBoard().cols();
        for (PickText.ArrowMove move : PickText.arrows(pick, resultState(), kind, rows, cols)) {
            int[] seg = PickText.parse(kind, move.move(), rows, cols);
            if (seg == null) {
                continue;
            }
            list.add(new BoardArrow(seg[0], seg[1], seg[2], seg[3],
                    String.valueOf(move.index()),
                    move.primary() ? 0xFF096759 : 0xFF9E9E9E));
        }
        addPredictionArrow(list, kind, rows, cols);
        arrows.set(list);
    }

    /**
     * 把「上轮预测」画成一条与一选明显不同的箭头：紫色 + 标签「上轮预测」。
     *
     * <p>没有预测（本轮一选已经到达、变例已偏离、或不在跟随）时一条都不画；
     * 与已有箭头落在同一处时也不重复画，避免把一选的红箭头压住。
     */
    private void addPredictionArrow(List<BoardArrow> list, BoardKind kind, int rows, int cols) {
        String predicted = follow.prediction();
        if (predicted == null) {
            return;
        }
        int[] seg = PickText.parse(kind, predicted, rows, cols);
        if (seg == null) {
            return;
        }
        for (java.util.Iterator<BoardArrow> it = list.iterator(); it.hasNext();) {
            BoardArrow arrow = it.next();
            boolean sameTarget = arrow.toRow() == seg[2] && arrow.toCol() == seg[3]
                    && (kind == BoardKind.GOMOKU
                    || (arrow.fromRow() == seg[0] && arrow.fromCol() == seg[1]));
            if (sameTarget) {
                // prediction() 只在当前一选尚未出现时非空；灰色候选不能遮住预测标记。
                it.remove();
            }
        }
        list.add(new BoardArrow(seg[0], seg[1], seg[2], seg[3],
                FollowText.PREDICTION_LABEL, COLOR_PREDICTION));
    }

    private void resetAnalysisCard() {
        if (gameEnded()) {
            String title = getString(gomoku.hasFiveInARow() ? R.string.winning_marks : R.string.board_full);
            String hint = getString(gomoku.canUndo() ? R.string.continue_after_undo : R.string.edit_position);
            resetSummary(title, hint);
            resultTitle.setText(R.string.position_note);
            resultText.setText(hint);
            return;
        }
        String message = runningSearch == null ? "等待分析" : "分析中…";
        resetSummary(message, "首选与胜率将在引擎返回后显示");
        resultText.setText(message);
    }

    private void resetSummary(String headline, String hint) {
        resultTitle.setText(R.string.engine_title);
        summary.setText(headline);
        preview.setText(hint);
        winRate.setVisibility(View.GONE);
    }

    /**
     * 折叠/展开结果内容。
     *
     * <p>只隐藏滚动区、保留标题行：否则「收起」按钮本身也在被隐藏的容器里，
     * 折起来之后就再也没有展开入口，用户会以为结果丢了。
     */
    private void toggleResultPanel() {
        View scroll = findViewById(R.id.scroll_result);
        boolean visible = scroll.getVisibility() == View.VISIBLE;
        scroll.setVisibility(visible ? View.GONE : View.VISIBLE);
        // Recompute from the current model, never from cached text from another round.
        // A failure has no pick; keep its explanation when opening the panel.
        if (!pick.isEmpty() || runningSearch != null || pick.finished() || searchStopped) {
            analysisFrames.cancel();
            renderCandidates();
            updateArrows();
        }
        preview.setVisibility(visible ? View.VISIBLE : View.GONE);
        sizeBoard();
        findViewById(R.id.table_scroll).scrollTo(0, 0);
        ((Button) findViewById(R.id.btn_toggle_result))
                .setText(visible ? R.string.expand : R.string.collapse);
    }

    /** 桌面唯一的主操作按钮：不搜索时「分析」，搜索中变成「停止」。 */
    private void onPrimaryAction() {
        if (runningSearch != null) {
            onStopSearch();
        } else {
            onAnalyze();
        }
        updateActionButtons(runningSearch != null);
    }

    /**
     * 搜索状态变化时刷新主按钮与（隐藏的）旧按钮。
     *
     * <p>桌面只有一个主按钮（btn_analyze），两种棋种共用它，所以它的文字/样式
     * 在两种棋种下都要按搜索状态刷新，且搜索中必须保持可点（要能停止）。
     */
    private void updateActionButtons(boolean searching) {
        tableChrome.searching(searching);
        boolean xiangqiKind = currentKind == BoardKind.XIANGQI;
        stopXiangqiButton.setEnabled(searching && xiangqiKind);
        stopGomokuButton.setEnabled(searching && !xiangqiKind);
        analyzeXiangqiButton.setEnabled(!searching);
        analyzeGomokuButton.setEnabled(!searching);
        applyPrimaryButtonState(searching);
        updateFollowControls();
    }

    private void installStopFollowButton() {
        stopFollowButton = findViewById(R.id.btn_follow);
        stopFollowButton.setOnClickListener(v -> {
            if (follow.active()) {
                onStopFollow();
            } else if (!isRuleBased() || openingFlow.openingInProgress()) {
                toast("连续分析仅用于正式对局，当前可单次分析");
            } else {
                startSearch(true, true);
            }
        });
    }

    private void updateFollowControls() {
        boolean active = follow.active();
        stopFollowButton.setText(active ? "停止跟随" : getString(R.string.follow));
        stopFollowButton.setBackgroundResource(active ? R.drawable.bg_button_stop : R.drawable.bg_button);
        stopFollowButton.setBackgroundTintList(dark && !active
                ? android.content.res.ColorStateList.valueOf(getColor(R.color.night_action)) : null);
        stopFollowButton.setTextColor(getColor(active ? R.color.btn_stop_text
                : dark ? R.color.night_accent : R.color.btn_text));
    }

    /**
     * 用户点「停止跟随」：结束连续分析，连带停掉正在跑的那一轮。
     *
     * <p>已经拿到的结果一个都不删（面板照旧显示），之后仍可以点「分析」再手动开始一轮。
     */
    private void onStopFollow() {
        if (!follow.active()) {
            return;
        }
        follow.stop();
        if (runningSearch != null) {
            // 走停止的既有路径：保留已拿到的首选并说明结果不完整
            onStopSearch();
        } else {
            renderCandidates();
            updateArrows();
        }
        updateFollowControls();
        updateStatus();
        toast("已停止连续分析");
    }

    /**
     * 自动续算没能开始（局面非法 / 引擎不可用 / 这一轮作废）：结束跟随，并在结果区说清原因。
     *
     * <p>不弹对话框打断对局，但绝不沿用旧的 PV 与深度继续显示下一步 —— 那一轮没有结果。
     */
    private void showFollowStopped(String reason) {
        follow.abort();
        arrows.clear();
        renderCandidates();
        updateArrows();
        updateFollowControls();
        updateStatus();
        resetSummary("连续分析已停止", reason);
        resultText.setText(getString(R.string.follow_error, reason));
        toast("连续分析已停止");
    }

    /**
     * 主按钮状态：空闲「分析」、搜索中「停止」。
     *
     * <p>搜索中仍然 enabled —— 否则用户没有任何停止入口。
     */
    private void applyPrimaryButtonState(boolean searching) {
        if (analyzeXiangqiButton == null) {
            return;
        }
        analyzeXiangqiButton.setText(searching ? R.string.action_stop : R.string.action_analyze);
        analyzeXiangqiButton.setBackgroundResource(searching
                ? R.drawable.bg_button_stop : R.drawable.bg_button_primary);
        if (searching) {
            analyzeXiangqiButton.setTextColor(
                    getResources().getColor(R.color.btn_stop_text, getTheme()));
        } else {
            analyzeXiangqiButton.setTextColor(getResources().getColorStateList(
                    R.color.btn_text_on_dark_selector, getTheme()));
        }
        analyzeXiangqiButton.setBackgroundTintList(dark && !searching
                ? android.content.res.ColorStateList.valueOf(getColor(R.color.night_accent)) : null);
        if (dark && !searching) analyzeXiangqiButton.setTextColor(getColor(R.color.night_felt));
        analyzeXiangqiButton.setEnabled(true);
    }

    /** 结果是否已经过期（token 不一致即视为过期，必须丢弃）。 */
    private boolean isStale(long resultToken, long expectedToken) {
        return resultToken != expectedToken;
    }

    /**
     * 把引擎真实上报的字段拼成一行说明。
     * 引擎没给的字段显示为「—」，不做任何推算或美化；分值写法由
     * {@link EngineResult#scoreText()} 按量纲决定（不把 Rapfi 的值当厘兵）。
     */
    private String describeProgress(EngineResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("深度 ").append(unknownAsDash(r.depth()));
        if (r.selDepth() != EngineResult.UNKNOWN) {
            sb.append("/").append(r.selDepth());
        }
        sb.append(" ｜ 分值 ").append(r.scoreText());
        if (r.nodes() != EngineResult.UNKNOWN) {
            sb.append(" ｜ 节点 ").append(r.nodes());
        }
        if (r.timeMillis() != EngineResult.UNKNOWN) {
            sb.append(" ｜ ").append(r.timeMillis()).append(" ms");
        }
        if (!r.principalVariation().isEmpty()) {
            sb.append(" ｜ PV ").append(String.join(" ", r.principalVariation()));
        }
        return sb.toString();
    }

    private String unknownAsDash(int value) {
        return value == EngineResult.UNKNOWN ? "—" : String.valueOf(value);
    }

    /** 象棋与五子棋各自的局面文本，供引擎适配器使用。 */
    private String positionTextFor(Board board) {
        if (board.kind() == BoardKind.XIANGQI) {
            return Fen.encode(xiangqi);
        }
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                Piece p = board.get(r, c);
                if (p == null) {
                    continue;
                }
                sb.append(p.kind() == Piece.Kind.BLACK ? 'b' : 'w')
                        .append(c).append(',').append(r).append(';');
            }
        }
        sb.append(board.sideToMove() == Piece.Kind.BLACK ? "turn=b" : "turn=w");
        return sb.toString();
    }

    private void stopRunningSearch() {
        analysisFrames.cancel();
        requestToken++;
        if (runningSearch != null) {
            runningSearch.stop();
        }
        runningSearch = null;
        pick.reset();
        searchStopped = false;
        roundOpeningBalance = false;
        roundSwap2ColorChoice = false;
        resultText.setText("");
        // 隐式停止（局面已变化）也要复位按钮与标题，否则界面停留在「分析中…」
        updateActionButtons(false);
        findViewById(R.id.table_scroll).scrollTo(0, 0);
        resetAnalysisCard();
    }

    /**
     * 右上「设置」：棋种切换、对局操作、搜索参数、FEN、引擎信息全部收在这里。
     *
     * <p>内容整体放进 ScrollView —— 字体放大或键盘弹出时依旧可以滚动到任意一项。
     * 每一项都复用原有 handler，不新增业务逻辑。
     *
     * <p><b>配色</b>：AppCompat 的 AlertDialog 标题条/按钮栏用的是系统 dialog 主题，
     * 不受本 App colorSurface 影响，深色 App 里会出现「白底 + 浅金标题」看不清。
     * 因此这里不依赖主题推断，而是把标题与按钮区自己接管：三个区域都显式用深木背景，
     * 并把标题/按钮文字设成可读色。动态 view 一律用对话框自己的 themed context 创建，
     * 避免 activity context 注入白面。
     */
    private void showSettingsDialog() {
        final SearchSettings draft = settings.copy();
        // 先用对话框自己的主题构造，再拿它的 context 建内容视图
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.settings_title)
                .setNegativeButton("关闭", (d, w) -> dialog = null)
                .setPositiveButton("保存参数", null);
        final AlertDialog alert = builder.create();
        Context dialogContext = alert.getContext();
        // 字段必须在建内容视图之前赋值：sectionLabel(String)/settingsButton(String)
        // 的无参重载经 dialogContext() 读这个字段，晚赋值会让它们退回 Activity context。
        dialog = alert;

        LinearLayout container = new LinearLayout(dialogContext);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, pad, pad, pad);
        // 显式深木底：所有动态视图的文字色都按这个底色选，不依赖系统对话框是深是浅
        container.setBackgroundColor(getResources().getColor(R.color.panel_bg, getTheme()));

        if (protectArchive) {
            Button replace = settingsButton("用当前局面替换异常存档");
            replace.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("确认替换异常存档？")
                    .setMessage("这将覆盖原来的棋盘、棋谱和开局记录，并恢复自动保存。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("替换", (d, w) -> {
                        protectArchive = false;
                        persistBoard();
                        dismissDialog();
                    }).show());
            container.addView(replace, fullWidth());
        }
        Button themeButton = settingsButton(dark ? "切换到日间" : "切换到夜间");
        themeButton.setOnClickListener(v -> {
            toggleTheme();
            themeButton.setText(dark ? "切换到日间" : "切换到夜间");
        });
        container.addView(themeButton, fullWidth());

        // —— 开局：一个列表，不再铺六颗按钮和长说明 ——
        container.addView(sectionLabel("开局 · " + openingMode.label()));
        Button openingBtn = settingsButton("更换开局");
        openingBtn.setOnClickListener(v -> showOpeningPicker());
        container.addView(openingBtn, fullWidth());
        if (openingMode.hasOpening()) {
            Button restartOpeningBtn = settingsButton("重新开局");
            restartOpeningBtn.setOnClickListener(v -> confirmOpeningRestart(() -> {
                stopRunningSearch();
                follow.abort();
                arrows.clear();
                clearBoardSelection();
                resetGomokuPosition();
                persistBoard();
                dismissDialog();
                syncPositionHighlights();
                updateStatus();
                renderCandidates();
                updateFollowControls();
                maybeShowOpeningChoice();
            }));
            container.addView(restartOpeningBtn, fullWidth());
        }

        // 摆棋由底栏「摆子」直接进入，设置里不再放模式说明。

        // —— 局面 ——
        container.addView(sectionLabel("局面"));
        LinearLayout flowRow = new LinearLayout(dialogContext);
        flowRow.setOrientation(LinearLayout.HORIZONTAL);
        Button swapBtn = settingsButton(getString(R.string.action_switch_side));
        swapBtn.setOnClickListener(v -> {
            onSwapSide();
            dismissDialog();
        });
        flowRow.addView(swapBtn, weighted());
        Button resetBtn = settingsButton("标准开局");
        resetBtn.setOnClickListener(v -> {
            onReset();
            dismissDialog();
        });
        flowRow.addView(resetBtn, weighted());
        container.addView(flowRow);
        // 竖排单项：必须用 MATCH_PARENT，不能复用横向行的 0dp+weight 参数，否则宽度为 0 看不见
        Button clearBtn = settingsButton("清空棋盘");
        clearBtn.setOnClickListener(v -> {
            dismissDialog();
            onClear();
        });
        container.addView(clearBtn, fullWidth());

        // 局面（FEN）的输入 / 导入 / 导出入口已整块移除：内部仍用 Fen 编码
        // （持久化、引擎局面文本、测试），只是不再暴露给用户操作。

        // —— 搜索参数 ——
        container.addView(sectionLabel("搜索参数"));
        final TextView modeValue = new TextView(dialogContext);
        modeValue.setTextColor(getResources().getColor(R.color.cream_text, getTheme()));
        final TabLayout modeTabs = new TabLayout(dialogContext);
        // TabLayout 自带浅色背景，深木底上会变成一条浅色带；必须显式给真实背景色
        modeTabs.setBackgroundColor(getResources().getColor(R.color.panel_bg, getTheme()));
        // TabLayout 默认文字色来自主题，深木底上可能不可见：显式指定选中/未选中色
        modeTabs.setSelectedTabIndicatorColor(
                getResources().getColor(R.color.gold_text, getTheme()));
        modeTabs.setTabTextColors(
                getResources().getColor(R.color.cream_text, getTheme()),
                getResources().getColor(R.color.gold_text, getTheme()));
        modeTabs.addTab(modeTabs.newTab().setText("按时间"));
        modeTabs.addTab(modeTabs.newTab().setText("按深度"));
        modeTabs.selectTab(modeTabs.getTabAt(
                draft.mode() == SearchSettings.Mode.DEPTH ? 1 : 0));
        modeTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                draft.setMode(tab.getPosition() == 1
                        ? SearchSettings.Mode.DEPTH : SearchSettings.Mode.TIME);
                modeValue.setText(draft.summary());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        modeValue.setText(draft.summary());

        final EditText depthInput = numberInput(dialogContext, String.valueOf(draft.depth()));
        final EditText timeInput = numberInput(dialogContext, String.valueOf(draft.moveTimeMs()));
        final EditText threadInput = numberInput(dialogContext, String.valueOf(draft.threads()));
        final EditText hashInput = numberInput(dialogContext, String.valueOf(draft.hashMb()));
        final EditText multiPvInput = numberInput(dialogContext, String.valueOf(draft.multiPv()));

        container.addView(sectionLabel("搜索模式"));
        container.addView(modeTabs, fullWidth());
        container.addView(modeValue, fullWidth());
        container.addView(sectionLabel("思考时间 ms（" + SearchSettings.MIN_MOVETIME_MS + "~"
                + SearchSettings.MAX_MOVETIME_MS + "）"));
        container.addView(timeInput, fullWidth());
        container.addView(sectionLabel("搜索深度（" + SearchSettings.MIN_DEPTH + "~"
                + SearchSettings.MAX_DEPTH + "）"));
        container.addView(depthInput, fullWidth());
        container.addView(sectionLabel("线程数（" + SearchSettings.MIN_THREADS + "~"
                + SearchSettings.MAX_THREADS + "）"));
        container.addView(threadInput, fullWidth());
        container.addView(sectionLabel("Hash MB（" + SearchSettings.MIN_HASH_MB + "~"
                + SearchSettings.MAX_HASH_MB + "）"));
        container.addView(hashInput, fullWidth());
        container.addView(sectionLabel("多候选条数（" + SearchSettings.MIN_MULTI_PV + "~"
                + SearchSettings.MAX_MULTI_PV + "）"));
        container.addView(multiPvInput, fullWidth());

        // 引擎信息块已按需求移除：设置页底部不再常驻引擎说明小字。
        // 引擎真实状态在点「分析」时用对话框给出（不可用时说明原因），许可资源不受影响。

        android.widget.ScrollView scroll = new android.widget.ScrollView(dialogContext);
        scroll.addView(container);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(getResources().getColor(R.color.panel_bg, getTheme()));

        alert.setView(scroll);
        alert.setButton(AlertDialog.BUTTON_NEGATIVE, "关闭", (d, w) -> dialog = null);
        alert.setButton(AlertDialog.BUTTON_POSITIVE, "保存参数", (d, w) -> {
            dialog = null;
            String error = SearchSettings.validate(
                    parseInt(depthInput, draft.depth()),
                    parseInt(timeInput, draft.moveTimeMs()),
                    parseInt(threadInput, draft.threads()),
                    parseInt(hashInput, draft.hashMb()),
                    parseInt(multiPvInput, draft.multiPv()));
            if (!error.isEmpty()) {
                toast("未保存：" + error + "请按提示范围填写");
                return;
            }
            draft.setDepth(parseInt(depthInput, draft.depth()))
                    .setMoveTimeMs(parseInt(timeInput, draft.moveTimeMs()))
                    .setThreads(parseInt(threadInput, draft.threads()))
                    .setHashMb(parseInt(hashInput, draft.hashMb()))
                    .setMultiPv(parseInt(multiPvInput, draft.multiPv()));
            // 已接入引擎时进一步收敛到引擎自报上限
            EngineBridge bridge = engine;
            if (bridge.isAvailable()) {
                draft.clampToEngineLimits(bridge.limits().maxThreads(),
                        bridge.limits().maxHashMb(), bridge.limits().maxDepth());
            }
            settings = draft;
            tableChrome.updateBudget(settings);
            store.save(settings);
            // 重新保存搜索参数后，作废旧请求及旧预算下的显示快照。
            stopRunningSearch();
            arrows.clear();
            follow.abort();
            updateEngineText();
            renderCandidates();
            updateFollowControls();
            toast("已保存：" + settings.summary());
        });
        alert.show();
        // 显示后再接管真实存在的标题/按钮视图：这三个区域用的是系统 dialog 主题，
        // 不受本 App colorSurface 影响，必须显式上色，否则就是白底浅金字。
        styleDialogChrome(alert);
    }

    /**
     * 给对话框真实存在的标题与按钮区上色。
     *
     * <p>不依赖 colorSurface 推断：直接拿到真实 View 设置背景与文字色，
     * 找不到的视图按名字兜底查找，缺失时忽略（不影响功能）。
     */
    private void styleDialogChrome(AlertDialog alert) {
        int panel = getResources().getColor(R.color.panel_bg, getTheme());
        int gold = getResources().getColor(R.color.gold_text, getTheme());
        int cream = getResources().getColor(R.color.cream_text, getTheme());

        TextView title = alert.findViewById(androidx.appcompat.R.id.alertTitle);
        if (title == null) {
            title = alert.findViewById(android.R.id.title);
        }
        if (title != null) {
            title.setTextColor(gold);
            if (title.getParent() instanceof View) {
                ((View) title.getParent()).setBackgroundColor(panel);
            }
        }
        for (int id : new int[]{android.R.id.button1, android.R.id.button2, android.R.id.button3}) {
            Button button = alert.findViewById(id);
            if (button != null) {
                button.setTextColor(cream);
                if (button.getParent() instanceof View) {
                    ((View) button.getParent()).setBackgroundColor(panel);
                }
            }
        }
        View content = alert.findViewById(android.R.id.content);
        if (content != null && content.getParent() instanceof View) {
            ((View) content.getParent()).setBackgroundColor(panel);
        }
    }

    private void dismissDialog() {
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
        dialog = null;
    }

    private Button settingsButton(String text) {
        // 设置里的按钮一律用对话框自己的 themed context，避免 activity context 注入白面
        return settingsButton(dialogContext(), text);
    }

    private Button settingsButton(Context context, String text) {
        Button button = new Button(context);
        button.setText(text);
        button.setBackgroundTintList(null);
        button.setBackgroundResource(R.drawable.bg_button);
        button.setTextColor(getResources().getColor(R.color.btn_text, getTheme()));
        button.setMinHeight(dp(48));
        button.setTextSize(14f);
        return button;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    /** 竖排容器里的整行控件：必须显式 MATCH_PARENT，不能用横向行的 0dp+weight。 */
    private LinearLayout.LayoutParams fullWidth() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    private EditText numberInput(Context context, String value) {
        EditText edit = new EditText(context);
        edit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        edit.setText(value);
        edit.setGravity(Gravity.START);
        // 深木底对话框里必须显式给字色，否则系统默认深字在深底上看不见
        edit.setTextColor(getResources().getColor(R.color.cream_text, getTheme()));
        return edit;
    }

    private TextView sectionLabel(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTextColor(getResources().getColor(R.color.gold_text, getTheme()));
        int pad = (int) (getResources().getDisplayMetrics().density * 6);
        tv.setPadding(0, pad, 0, 0);
        return tv;
    }

    /** 无参重载：默认走设置对话框自己的 themed context。 */
    private TextView sectionLabel(String text) {
        return sectionLabel(dialogContext(), text);
    }

    /** 当前设置对话框的 themed context；对话框未创建时退回 Activity。 */
    private Context dialogContext() {
        return dialog == null ? this : dialog.getContext();
    }

    private int parseInt(EditText edit, int fallback) {
        try {
            return Integer.parseInt(edit.getText().toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 切到后台就结束连续分析，并且真的要停掉在跑的那一轮：
        // 只清跟随状态而让搜索继续跑，会在用户看不见的时候白烧 CPU。
        // 当前搜索可能已经结束。此时也要移除复盘正文里的跟随提示。
        if (runningSearch != null || follow.active()) {
            onStopSearch();
        }
        persistBoard();
        store.save(settings);
    }

    /**
     * Activity 销毁时回收本 App 起的一切资源：进行中的搜索、两个引擎进程、后台线程池。
     * 引擎是原生进程，不回收会一直驻留并占着 CPU。
     */
    @Override
    protected void onDestroy() {
        super.onDestroy();
        follow.stop();
        stopRunningSearch();
        shutdownEngine(BoardKind.XIANGQI);
        shutdownEngine(BoardKind.GOMOKU);
        backgroundExecutor.shutdownNow();
    }

    /**
     * 退到后台（看不见之后）：停掉搜索，并释放两个常驻引擎进程。
     *
     * <p>{@link #onPause()} 里已经停过搜索；这里再把进程放掉 —— 每个引擎都带一份
     * ~128MB 的权重，留在后台纯占内存。{@code AbstractEngineBridge.shutdown()} 不阻塞、
     * 之后还能再次 {@code search}（按需冷启动），所以不需要额外的「重启」逻辑。
     */
    @Override
    protected void onStop() {
        super.onStop();
        follow.stop();
        if (runningSearch != null) {
            onStopSearch();
        }
        shutdownEngine(BoardKind.XIANGQI);
        shutdownEngine(BoardKind.GOMOKU);
    }

    /** 引擎适配器有 {@link AbstractEngineBridge#shutdown()} 就调用，其余（如占位实现）忽略。 */
    private void shutdownEngine(BoardKind kind) {
        if (kind != SUPPORTED_KIND) return;
        EngineBridge bridge = engine;
        if (bridge instanceof AbstractEngineBridge) {
            ((AbstractEngineBridge) bridge).shutdown();
        }
    }
}
