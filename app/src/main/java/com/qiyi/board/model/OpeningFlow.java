package com.qiyi.board.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 五子棋比赛开局流程状态机：Swap2、RIF 三手交换五手两打、塔拉山口-10、索索夫-8。
 *
 * <p>纯 Java，不依赖 Android，可直接在 JVM 单元测试中验证。
 *
 * <h2>职责边界</h2>
 * <ul>
 *   <li>只在 {@link #isOpening()} 为 {@code true} 时接管落子；此时 {@link #tap(int, int)}
 *       返回 {@code handled = true}，界面不要再去问 {@link GomokuPlacement}；</li>
 *   <li>{@link #isOpening()} 为 {@code false} 时 {@link #tap(int, int)} 返回
 *       {@code handled = false}，落子交回 {@link GomokuPlacement}，本类行为不变；</li>
 *   <li>本类只改盘面棋子与行棋方（{@link GomokuBoard#set}、{@link GomokuBoard#setSideToMove}），
 *       不修改 {@link GomokuBoard#rule()}：正式阶段黑棋禁手仍由界面选择的
 *       {@link GomokuRule#RENJU} 交给 {@link GomokuPlacement} 判定；</li>
 *   <li>开局摆子（前 4 手）不判禁手；黑方的第 5 手与多打点候选点用 {@link RenjuReferee}
 *       判定并拒绝禁手点（连珠规则下黑方不得走出禁手）。</li>
 * </ul>
 *
 * <h2>Swap2 流程</h2>
 * <ol>
 *   <li>{@link Phase#PLACE_THREE}：先手依次放黑、白、黑，位置不限；</li>
 *   <li>{@link Phase#CHOOSE}：后手三选一 —— {@link #chooseBlack()}、{@link #chooseWhite()}、
 *       {@link #chooseAddTwo()}（→ {@link Phase#ADD_TWO} 放白、黑）；</li>
 *   <li>{@link Phase#ADD_TWO} 完成后进入 {@link Phase#FIRST_CHOOSE}，先手选黑/白；
 *       选色只记录（{@link #secondChoiceColor()}、{@link #firstChoiceColor()}），不改盘面与轮次；</li>
 *   <li>开局结束进入 {@link Phase#NORMAL}，轮到白方（盘上 5 子之后的第 6 手）。</li>
 * </ol>
 *
 * <h2>RIF 流程</h2>
 * <ol>
 *   <li>{@link Phase#OPENING}：黑 1 天元（7,7）、白 2 在 3×3（行 6..8 列 6..8）、黑 3 在
 *       5×5（行 5..9 列 5..9），三子均由开局方按黑白交替摆下，放完轮到白方；</li>
 *   <li>{@link Phase#SWAP3}：白方 {@link #swap()} 或 {@link #declineSwap()}，只记录不改盘面轮次；</li>
 *   <li>{@link Phase#NORMAL}：白 4 任意落子（交给 {@link GomokuPlacement}）；</li>
 *   <li>{@link Phase#FIFTH_PLACE}：黑方连放两个不同空点作为第 5 手候选（不换手、禁手点拒绝、
 *       两点不能互为棋盘对称），两个候选合成一次撤销；</li>
 *   <li>{@link Phase#FIFTH_REMOVE}：白方 {@link #removeFifth(int, int)} 删去其中一个，
 *       剩下的黑子保留，随后轮到白方（第 6 手）进入 {@link Phase#NORMAL}。</li>
 * </ol>
 *
 * <h2>塔拉山口-10 流程</h2>
 * <ol>
 *   <li>{@link Phase#T_OPEN1}：黑 1 必须点天元（7,7）→ {@link Phase#T_SWAP1}（白方可交换）；</li>
 *   <li>{@link Phase#T_OPEN2}（白 2 在 3×3）→ {@link Phase#T_SWAP2} →
 *       {@link Phase#T_OPEN3}（黑 3 在 5×5）→ {@link Phase#T_SWAP3} →
 *       {@link Phase#T_OPEN4}（白 4 在 7×7）→ {@link Phase#T_CHOOSE_FIFTH}；</li>
 *   <li>单打：{@link #chooseSingleFifth()} → {@link Phase#T_SWAP4} →
 *       {@link Phase#T_FIFTH_ONE}（黑 5 在 9×9）→ {@link Phase#T_SWAP5} → {@link Phase#NORMAL}；</li>
 *   <li>十打：{@link #chooseTenFifth()} → {@link Phase#T_TEN_PLACE}（黑连放 10 个不同空点，
 *       不换手）→ {@link Phase#T_TEN_CHOOSE}（白方 {@link #tap(int, int)} 点选保留 1 个，
 *       其余 9 个移除）→ {@link Phase#NORMAL}，轮到白方第 6 手。</li>
 * </ol>
 *
 * <h2>索索夫-8 流程</h2>
 * <ol>
 *   <li>{@link Phase#SO_OPEN}：26 开局（黑 1 天元、白 2 在 3×3、黑 3 在 5×5）→
 *       {@link Phase#SO_SWAP1}（白方可交换）；</li>
 *   <li>{@link Phase#SO_FOURTH}：白 4 任意 → {@link Phase#SO_DECLARE}：
 *       {@link #declareFifthCount(int)} 声明 1..8 个打点 → {@link Phase#SO_SWAP2}（可再交换）；</li>
 *   <li>{@link Phase#SO_OFFERS}：黑方连放 N 个不同空点（不换手）→ {@link Phase#SO_CHOOSE}：
 *       白方 {@link #tap(int, int)} 点选保留 1 个，其余 N−1 个移除 → {@link Phase#NORMAL}，
 *       轮到白方第 6 手。</li>
 * </ol>
 *
 * <h2>公共约定</h2>
 * <ul>
 *   <li>交换阶段统一用 {@link #swap()} / {@link #declineSwap()}，只记录、不改盘面与轮次，
 *       可以连续经历多个交换阶段；{@link #swapDecided()} / {@link #swapAccepted()} 报告
 *       「最近一个」交换阶段的选择（进入下一个交换阶段时清空重记）；</li>
 *   <li>多打点阶段不换手，候选点全部为黑子；任意两个候选点不能互为棋盘的 8 种对称
 *       （恒等、旋转 90/180/270、水平/垂直镜像、两条对角线镜像），否则拒绝——比赛开局里
 *       对称的打点等价，等于是白送一颗子；</li>
 *   <li>选保留点时删除其余打点，随后把行棋方设为白方进入 {@link Phase#NORMAL}（第 6 手白走），
 *       保留的那一颗仍是黑子；</li>
 *   <li>RIF 白 4 由正式落子路径完成，本类在每次对外调用前用盘面棋子数同步一次状态
 *       （4 子到位即进入 {@link Phase#FIFTH_PLACE}），因此界面按「先问 {@code isOpening()}
 *       再决定是否调 {@code tap}」的顺序使用即可。</li>
 * </ul>
 *
 * <h2>开局撤销</h2>
 * <p>每次成功改变状态（落子、选色、交换、声明打点数、放打点、选保留点）之前都压入一份完整快照，
 * {@link #undo()} 弹栈并整体恢复（盘面逐点 {@code set} 回来后清空棋盘自身的撤销栈，开局撤销由快照负责）。
 * 进入 {@link Phase#NORMAL} 时**不清空**快照栈，「选保留点」「删 RIF 打点」这些收尾动作也能回退到选择前。
 * 等白方第 6 手真正落下后，界面调用 {@link #discardOpeningHistory()} 把开局历史交还给棋盘；
 * 之前可用 {@link #hasOpeningUndo()} 判断撤销该走哪条路。
 */
public final class OpeningFlow {

    /** 开局阶段。{@link Phase#NORMAL} 表示交给 {@link GomokuPlacement} 正常落子。 */
    public enum Phase {
        /** 正式对局阶段（含 RIF 白 4 这一手）。 */
        NORMAL,
        /** Swap2：先手依次放黑、白、黑三子。 */
        PLACE_THREE,
        /** Swap2：后手选择执黑、执白或追加两子。 */
        CHOOSE,
        /** Swap2：后手追加白、黑两子。 */
        ADD_TWO,
        /** Swap2：先手选择执黑或执白。 */
        FIRST_CHOOSE,
        /** RIF：黑 1 / 白 2 / 黑 3 按天元、3×3、5×5 依次摆放。 */
        OPENING,
        /** RIF：白方选择三手交换或不交换。 */
        SWAP3,
        /** RIF：黑方连放两个第 5 手候选点。 */
        FIFTH_PLACE,
        /** RIF：白方删去两个候选点中的一个。 */
        FIFTH_REMOVE,

        /** 塔拉山口：黑 1 待落天元。 */
        T_OPEN1,
        /** 塔拉山口：黑 1 已落天元，白方可交换。 */
        T_SWAP1,
        /** 塔拉山口：白 2 落在 3×3 内。 */
        T_OPEN2,
        /** 塔拉山口：黑方在三手后可交换。 */
        T_SWAP2,
        /** 塔拉山口：黑 3 落在 5×5 内。 */
        T_OPEN3,
        /** 塔拉山口：白方在四手后可交换。 */
        T_SWAP3,
        /** 塔拉山口：白 4 落在 7×7 内。 */
        T_OPEN4,
        /** 塔拉山口：黑方选择单打或十打。 */
        T_CHOOSE_FIFTH,
        /** 塔拉山口单打：放第 5 手前的交换。 */
        T_SWAP4,
        /** 塔拉山口单打：黑 5 落在 9×9 内。 */
        T_FIFTH_ONE,
        /** 塔拉山口单打：第 5 手后的交换。 */
        T_SWAP5,
        /** 塔拉山口十打：黑方连放 10 个打点。 */
        T_TEN_PLACE,
        /** 塔拉山口十打：白方点选保留 1 个打点。 */
        T_TEN_CHOOSE,

        /** 索索夫-8：26 开局（黑 1 天元、白 2 3×3、黑 3 5×5）。 */
        SO_OPEN,
        /** 索索夫-8：白方在三手后可交换。 */
        SO_SWAP1,
        /** 索索夫-8：白 4 任意落子。 */
        SO_FOURTH,
        /** 索索夫-8：白方声明打点数（1..8）。 */
        SO_DECLARE,
        /** 索索夫-8：声明后再一次交换。 */
        SO_SWAP2,
        /** 索索夫-8：黑方连放 N 个打点。 */
        SO_OFFERS,
        /** 索索夫-8：白方点选保留 1 个打点。 */
        SO_CHOOSE
    }

    /** 一次开局操作的结果。 */
    public static final class Result {

        private final boolean handled;
        private final boolean ok;
        private final String reason;
        private final boolean boardChanged;

        private Result(boolean handled, boolean ok, String reason, boolean boardChanged) {
            this.handled = handled;
            this.ok = ok;
            this.reason = reason;
            this.boardChanged = boardChanged;
        }

        /** 不归本类处理，交回正式落子路径（仅 {@link Phase#NORMAL}）。 */
        public static Result notHandled() {
            return new Result(false, false, null, false);
        }

        /** 开局内已处理、但被规则拒绝；{@code reason} 说明原因。 */
        public static Result rejected(String reason) {
            return new Result(true, false, reason, false);
        }

        /** 开局内处理成功，盘面有变化（需要重画）。 */
        public static Result changed() {
            return new Result(true, true, null, true);
        }

        /** 开局内处理成功，但不改盘面（选色、选交换、声明数量等只记录）。 */
        public static Result recorded() {
            return new Result(true, true, null, false);
        }

        /** 本类是否接管了这次操作。 */
        public boolean handled() {
            return handled;
        }

        /** 开局内操作是否成功。 */
        public boolean ok() {
            return ok;
        }

        /** 被拒绝的原因（中文），成功时为 {@code null}。 */
        public String reason() {
            return reason;
        }

        /** 盘面棋子是否变化。 */
        public boolean boardChanged() {
            return boardChanged;
        }
    }

    /** 一份完整的开局状态快照，供 {@link #undo()} 整体回退。 */
    private static final class Snapshot {
        final Piece[] cells;
        final Piece.Kind side;
        final Phase phase;
        final int placed;
        final Piece.Kind secondChoice;
        final Piece.Kind firstChoice;
        final boolean swapAccepted;
        final boolean swapDecided;
        final boolean awaitingFourth;
        final boolean openingFinished;
        final boolean resumed;
        final int cand1Row;
        final int cand1Col;
        final int cand2Row;
        final int cand2Col;
        final int[] offers;
        final int declaredOffers;

        Snapshot(Piece[] cells, Piece.Kind side, Phase phase, int placed, Piece.Kind secondChoice,
                Piece.Kind firstChoice, boolean swapAccepted, boolean swapDecided,
                boolean awaitingFourth, boolean openingFinished, boolean resumed,
                int cand1Row, int cand1Col, int cand2Row, int cand2Col,
                int[] offers, int declaredOffers) {
            this.cells = cells;
            this.side = side;
            this.phase = phase;
            this.placed = placed;
            this.secondChoice = secondChoice;
            this.firstChoice = firstChoice;
            this.swapAccepted = swapAccepted;
            this.swapDecided = swapDecided;
            this.awaitingFourth = awaitingFourth;
            this.openingFinished = openingFinished;
            this.resumed = resumed;
            this.cand1Row = cand1Row;
            this.cand1Col = cand1Col;
            this.cand2Row = cand2Row;
            this.cand2Col = cand2Col;
            this.offers = offers;
            this.declaredOffers = declaredOffers;
        }
    }

    /** 天元（15×15 盘面正中心，0 基）。 */
    private static final int CENTER = 7;

    /** 塔拉山口十打的打点数。 */
    private static final int TARAGUCHI_OFFERS = 10;

    /** 索索夫-8 可声明的打点数下限/上限。 */
    private static final int SOOSORV_MIN_OFFERS = 1;
    private static final int SOOSORV_MAX_OFFERS = 8;

    /** 两个打点互为棋盘对称时的拒绝原因。 */
    private static final String SYMMETRIC_REASON = "两个打点不能对称（旋转或镜像后重合）";

    private final GomokuBoard board;
    private final OpeningMode mode;

    private Phase phase;
    /** 当前阶段内已放子数（PLACE_THREE/OPENING/SO_OPEN 记 0..3，ADD_TWO/FIFTH_PLACE 记 0..2）。 */
    private int placed;
    /** Swap2：后手选定的颜色。 */
    private Piece.Kind secondChoice;
    /** Swap2：先手选定的颜色。 */
    private Piece.Kind firstChoice;
    /** 最近一个交换阶段：白方是否选择交换。 */
    private boolean swapAccepted;
    /** 最近一个交换阶段：是否已做出选择。 */
    private boolean swapDecided;
    /** RIF：三手交换已结束，正等白 4 由正式路径落子。 */
    private boolean awaitingFourth;
    /** 是否已完成开局（用于 {@link #statusText()} 的措辞）。 */
    private boolean openingFinished;
    /** 是否是载入已有局面（未经过开局流程），用于 {@link #statusText()} 的措辞。 */
    private boolean resumed;
    /** RIF 第五手的两个候选点。 */
    private int cand1Row = -1;
    private int cand1Col = -1;
    private int cand2Row = -1;
    private int cand2Col = -1;
    /** 塔拉山口十打 / 索索夫-8 的候选打点，用 {@code row * cols + col} 编码。 */
    private final List<Integer> offers = new ArrayList<>();
    /** 索索夫-8 声明的打点数（0 表示尚未声明）。 */
    private int declaredOffers;
    /** 开局撤销栈。 */
    private final List<Snapshot> snapshots = new ArrayList<>();

    /**
     * 绑定盘面与开局模式。
     *
     * <p>盘面为空时进入该模式的开局初始阶段；盘面已有棋子视为「载入已有局面」，
     * 直接按 {@link #resumeAsNormal()} 处理，不碰盘面、不判开局。
     */
    public OpeningFlow(GomokuBoard board, OpeningMode mode) {
        if (board == null) {
            throw new IllegalArgumentException("board 不能为 null");
        }
        if (mode == null) {
            throw new IllegalArgumentException("mode 不能为 null");
        }
        this.board = board;
        this.mode = mode;
        if (!mode.hasOpening() || hasStones()) {
            resumeAsNormal();
        } else {
            enterInitialPhase();
            board.clearHistory();
        }
    }

    // ---------------------------------------------------------------- 阶段查询

    /** 是否仍处于比赛开局阶段；{@code false} 时落子交回 {@link GomokuPlacement}。 */
    public boolean isOpening() {
        sync();
        return phase != Phase.NORMAL;
    }

    /** 当前阶段。 */
    public Phase phase() {
        sync();
        return phase;
    }

    /** 开局模式。 */
    public OpeningMode mode() {
        return mode;
    }

    /** 当前模式是否支持（重新）开始比赛开局流程；界面据此决定“重新开局”按钮是否可用。 */
    public boolean canStartOpening() {
        return mode.hasOpening();
    }

    /** RIF 第五手已放下的候选点个数：{@link Phase#FIFTH_PLACE} 下为 0/1/2，删子阶段为 2，其他为 0。 */
    public int pendingFifthCount() {
        sync();
        if (phase == Phase.FIFTH_PLACE) {
            return placed;
        }
        if (phase == Phase.FIFTH_REMOVE) {
            return 2;
        }
        return 0;
    }

    /**
     * 多打点阶段的目标打点数：塔拉山口十打为 10，索索夫-8 为声明的 N，其余阶段为 0。
     */
    public int offerTarget() {
        sync();
        switch (phase) {
            case T_TEN_PLACE:
            case T_TEN_CHOOSE:
                return TARAGUCHI_OFFERS;
            case SO_OFFERS:
            case SO_CHOOSE:
                return declaredOffers;
            default:
                return 0;
        }
    }

    /** 多打点阶段已放下的打点数；不在多打点阶段时为 0。 */
    public int offersPlaced() {
        sync();
        switch (phase) {
            case T_TEN_PLACE:
            case T_TEN_CHOOSE:
            case SO_OFFERS:
            case SO_CHOOSE:
                return offers.size();
            default:
                return 0;
        }
    }

    /** Swap2：后手选定的颜色；未选为 {@code null}。 */
    public Piece.Kind secondChoiceColor() {
        return secondChoice;
    }

    /** Swap2：先手选定的颜色；未选为 {@code null}。 */
    public Piece.Kind firstChoiceColor() {
        return firstChoice;
    }

    /** 最近一个交换阶段是否已做出选择（进入下一个交换阶段时清空重记）。 */
    public boolean swapDecided() {
        return swapDecided;
    }

    /** 最近一个交换阶段是否选择了交换（{@code false} 表示不交换或尚未选择）。 */
    public boolean swapAccepted() {
        return swapAccepted;
    }

    /** 索索夫-8 声明的打点数；未声明为 0。 */
    public int declaredFifthCount() {
        return declaredOffers;
    }

    /** 当前该谁下、该做什么的中文提示，供状态栏显示。 */
    public String statusText() {
        sync();
        switch (phase) {
            case PLACE_THREE:
                return "Swap2 开局：请先手依次摆放黑、白、黑三子（已放 " + placed + "/3），"
                        + "请点任意空点放" + sideName(board.sideToMove());
            case CHOOSE:
                return "Swap2 开局：轮到后手（白方），请选择执黑、执白，或追加两子";
            case ADD_TWO:
                return "Swap2 开局：后手追加两子（先白后黑，已放 " + placed + "/2），"
                        + "请点任意空点放" + sideName(board.sideToMove());
            case FIRST_CHOOSE:
                return "Swap2 开局：轮到先手，请选择执黑或执白（选色只记录，之后由白方下第 6 手）";
            case OPENING:
                if (placed == 0) {
                    return "RIF 开局：轮到黑方第 1 手，请点天元（第 7 行第 7 列）";
                }
                if (placed == 1) {
                    return "RIF 开局：轮到白方第 2 手，请点天元周围 3×3 内（行 6..8、列 6..8）";
                }
                return "RIF 开局：轮到黑方第 3 手，请点天元周围 5×5 内（行 5..9、列 5..9）";
            case SWAP3:
                return "RIF 三手交换：轮到白方，请选择交换或继续（不交换，接手自己的白 4）";
            case FIFTH_PLACE:
                return placed == 0
                        ? "RIF 五手两打：轮到黑方，请放第 1 个打点（连放两个不同空点，中途不换手）"
                        : "RIF 五手两打：轮到黑方，请放第 2 个打点（不能与第 1 个打点重合或对称）";
            case FIFTH_REMOVE:
                return "RIF 五手两打：轮到白方，请点选要删去的打点（另一个黑子保留在盘上）";

            case T_OPEN1:
                return "塔拉山口开局：轮到黑方第 1 手，请点天元落黑1（第 7 行第 7 列）";
            case T_SWAP1:
                return "塔拉山口开局：黑 1 已落天元，请白方选择交换或继续（之后白 2 在 3×3 内）";
            case T_OPEN2:
                return "塔拉山口开局：轮到白方第 2 手，请点天元周围 3×3 内（行 6..8、列 6..8）";
            case T_SWAP2:
                return "塔拉山口开局：三子已摆好，请选择交换或继续（之后黑 3 在 5×5 内）";
            case T_OPEN3:
                return "塔拉山口开局：轮到黑方第 3 手，请点天元周围 5×5 内（行 5..9、列 5..9）";
            case T_SWAP3:
                return "塔拉山口开局：四子已摆好，请选择交换或继续（之后白 4 在 7×7 内）";
            case T_OPEN4:
                return "塔拉山口开局：轮到白方第 4 手，请点天元周围 7×7 内（行 4..10、列 4..10）";
            case T_CHOOSE_FIFTH:
                return "塔拉山口：轮到黑方，请选择单打/十打（单打＝放一个第 5 手；十打＝放十个候选，白方留一个）";
            case T_SWAP4:
                return "塔拉山口单打：请选择交换或继续（随后黑 5 在 9×9 内）";
            case T_FIFTH_ONE:
                return "塔拉山口单打：轮到黑方第 5 手，请点天元周围 9×9 内（行 3..11、列 3..11）";
            case T_SWAP5:
                return "塔拉山口单打：第 5 手已落，请选择交换或继续（之后进入正式对局）";
            case T_TEN_PLACE:
                return "塔拉山口十打：轮到黑方，请放第 " + (offers.size() + 1) + "/" + TARAGUCHI_OFFERS
                        + " 个打点（不同空点且互不对称，中途不换手）";
            case T_TEN_CHOOSE:
                return "塔拉山口十打：轮到白方，请点选要保留的打点（其余 9 个移除，保留的仍是黑子）";

            case SO_OPEN:
                if (placed == 0) {
                    return "索索夫-8 开局：轮到黑方第 1 手，请点天元（第 7 行第 7 列）";
                }
                if (placed == 1) {
                    return "索索夫-8 开局：轮到白方第 2 手，请点天元周围 3×3 内（行 6..8、列 6..8）";
                }
                return "索索夫-8 开局：轮到黑方第 3 手，请点天元周围 5×5 内（行 5..9、列 5..9）";
            case SO_SWAP1:
                return "索索夫-8 开局：三子已摆好，请选择交换或继续（之后白 4 任意落子）";
            case SO_FOURTH:
                return "索索夫-8 开局：轮到白方第 4 手，请任意落子";
            case SO_DECLARE:
                return "索索夫-8：请声明打点数（1..8），随后黑方连放这些打点";
            case SO_SWAP2:
                return "索索夫-8：已声明 " + declaredOffers + " 个打点，请选择交换或继续（随后黑方放打点）";
            case SO_OFFERS:
                return "索索夫-8：轮到黑方，请放第 " + (offers.size() + 1) + "/" + declaredOffers
                        + " 个打点（不同空点且互不对称，中途不换手）";
            case SO_CHOOSE:
                return "索索夫-8：轮到白方，请点选要保留的打点（其余 " + (offers.size() - 1)
                        + " 个移除，保留的仍是黑子）";

            case NORMAL:
            default:
                if (awaitingFourth) {
                    return "RIF 开局：轮到白方第 4 手，请任意落子（下完进入黑 5 五手两打）";
                }
                if (mode.hasOpening() && openingFinished && !resumed) {
                    return "开局结束，轮到" + sideName(board.sideToMove()) + "落子";
                }
                return mode.label() + "：轮到" + sideName(board.sideToMove()) + "落子";
        }
    }

    // ---------------------------------------------------------------- 开局重置

    /** 回到该模式的开局初始状态并清盘（正式对局模式下等同于清盘）。 */
    public void reset() {
        board.reset();
        board.clearHistory();
        enterInitialPhase();
    }

    /** 重置棋盘并回到该模式开局初始状态，供设置切换模式与“重新开局”使用。 */
    public void restartOpening() {
        reset();
    }

    /**
     * 强制进入正式对局阶段：用于从已存档的非空盘面恢复，跳过开局流程。
     *
     * <p>不碰盘面棋子，也不改行棋方；只把阶段切到 {@link Phase#NORMAL} 并清掉开局中间状态。
     */
    public void resumeAsNormal() {
        phase = Phase.NORMAL;
        awaitingFourth = false;
        openingFinished = true;
        resumed = true;
        placed = 0;
        cand1Row = -1;
        cand1Col = -1;
        cand2Row = -1;
        cand2Col = -1;
        offers.clear();
        snapshots.clear();
    }

    /**
     * 回退一次开局操作。
     *
     * <p>弹出一份开局快照并整体恢复（盘面、行棋方、阶段与全部开局中间状态），
     * 盘面用逐点 {@code set} 还原后清空棋盘自身的撤销栈（开局撤销由本类负责）。
     *
     * @return 是否真的回退了一步；开局已结束（阶段为 {@link Phase#NORMAL}）或已在开局起点时为
     *         {@code false}
     */
    public boolean undo() {
        if (snapshots.isEmpty()) {
            return false;
        }
        restore(snapshots.remove(snapshots.size() - 1));
        return true;
    }

    /** 是否还有可回退的开局操作；界面据此决定撤销是走开局流程还是交给棋盘。 */
    public boolean hasOpeningUndo() {
        return !snapshots.isEmpty();
    }

    /**
     * 丢弃全部开局撤销历史。
     *
     * <p>开局已结束、白方第 6 手真正落下之后调用，之后 {@link #undo()} 返回 {@code false}，
     * 撤销交回棋盘自身（{@link GomokuBoard#undo()}）。
     */
    public void discardOpeningHistory() {
        snapshots.clear();
    }

    // ---------------------------------------------------------------- 落子入口

    /**
     * 开局阶段的落子入口。
     *
     * <p>{@link Phase#NORMAL} 返回 {@link Result#notHandled()}；{@link Phase#FIFTH_REMOVE}
     * 下的点击等同 {@link #removeFifth(int, int)}；{@link Phase#T_TEN_CHOOSE} 与
     * {@link Phase#SO_CHOOSE} 下的点击表示「保留这个打点」；按钮类阶段
     * （{@link Phase#CHOOSE}、{@link Phase#FIRST_CHOOSE}、各交换阶段、
     * {@link Phase#T_CHOOSE_FIFTH}、{@link Phase#SO_DECLARE}）返回带提示的拒绝。
     */
    public Result tap(int row, int col) {
        sync();
        Snapshot before = snapshot();
        return record(before, dispatchTap(row, col));
    }

    /** Swap2：后手选择执黑。只记录颜色，不改盘面与轮次。 */
    public Result chooseBlack() {
        return chooseSecond(Piece.Kind.BLACK);
    }

    /** Swap2：后手选择执白。只记录颜色，不改盘面与轮次。 */
    public Result chooseWhite() {
        return chooseSecond(Piece.Kind.WHITE);
    }

    /** Swap2：后手选择追加两子，进入 {@link Phase#ADD_TWO}（先白后黑）。 */
    public Result chooseAddTwo() {
        sync();
        Snapshot before = snapshot();
        if (phase != Phase.CHOOSE) {
            return Result.rejected("当前不是后手选色阶段");
        }
        enterPhase(Phase.ADD_TWO);
        placed = 0;
        return record(before, Result.recorded());
    }

    /** Swap2：先手选择执黑。只记录颜色，不改盘面与轮次。 */
    public Result chooseFirstBlack() {
        return chooseFirst(Piece.Kind.BLACK);
    }

    /** Swap2：先手选择执白。只记录颜色，不改盘面与轮次。 */
    public Result chooseFirstWhite() {
        return chooseFirst(Piece.Kind.WHITE);
    }

    /** 塔拉山口：黑方选择单打，随后有一个交换机会，再放 9×9 内的第 5 手。 */
    public Result chooseSingleFifth() {
        sync();
        Snapshot before = snapshot();
        if (phase != Phase.T_CHOOSE_FIFTH) {
            return Result.rejected("当前不是选择单打/十打的阶段");
        }
        enterPhase(Phase.T_SWAP4);
        placed = 0;
        return record(before, Result.recorded());
    }

    /** 塔拉山口：黑方选择十打，进入连放 10 个打点的阶段。 */
    public Result chooseTenFifth() {
        sync();
        Snapshot before = snapshot();
        if (phase != Phase.T_CHOOSE_FIFTH) {
            return Result.rejected("当前不是选择单打/十打的阶段");
        }
        enterPhase(Phase.T_TEN_PLACE);
        placed = 0;
        offers.clear();
        return record(before, Result.recorded());
    }

    /** 索索夫-8：白方声明打点数，取值 1..8。只记录，不改盘面与轮次。 */
    public Result declareFifthCount(int n) {
        sync();
        Snapshot before = snapshot();
        if (phase != Phase.SO_DECLARE) {
            return Result.rejected("当前不是声明打点数的阶段");
        }
        if (n < SOOSORV_MIN_OFFERS || n > SOOSORV_MAX_OFFERS) {
            return Result.rejected("打点数必须在 1..8 之间");
        }
        declaredOffers = n;
        enterPhase(Phase.SO_SWAP2);
        placed = 0;
        return record(before, Result.recorded());
    }

    /** 交换阶段：选择交换。只记录，不改盘面与轮次。 */
    public Result swap() {
        return decideSwap(true);
    }

    /** 交换阶段：选择不交换。只记录，不改盘面与轮次。 */
    public Result declineSwap() {
        return decideSwap(false);
    }

    /** RIF：白方删去两个第 5 手候选点中的一个，剩下的黑子保留。 */
    public Result removeFifth(int row, int col) {
        sync();
        Snapshot before = snapshot();
        return record(before, removeFifthBody(row, col));
    }

    private Result removeFifthBody(int row, int col) {
        if (phase != Phase.FIFTH_REMOVE) {
            return Result.rejected("当前不是五手两打的删子阶段");
        }
        boolean isFirst = row == cand1Row && col == cand1Col;
        boolean isSecond = row == cand2Row && col == cand2Col;
        if (!isFirst && !isSecond) {
            return Result.rejected("请点选要删去的打点（只能是第五手的两个候选点之一）");
        }
        if (board.isEmpty(row, col)) {
            return Result.rejected("该打点已经没有棋子");
        }
        // 删子与换手合成一条撤销记录（本来就轮到白方时没有换手记录，只合并删子本身）
        boolean sideChanged = board.sideToMove() != Piece.Kind.WHITE;
        board.set(row, col, null);
        board.setSideToMove(Piece.Kind.WHITE);
        board.mergeLastChanges(sideChanged ? 2 : 1);
        enterPhase(Phase.NORMAL);
        openingFinished = true;
        placed = 0;
        cand1Row = -1;
        cand1Col = -1;
        cand2Row = -1;
        cand2Col = -1;
        return Result.changed();
    }

    /**
     * 塔拉山口十打 / 索索夫-8：白方点选保留的打点。
     *
     * <p>其余打点全部移除，保留的那一颗仍是黑子；随后把行棋方设为白方并进入
     * {@link Phase#NORMAL}（第 6 手白走）。删除与换手合成一次撤销。
     */
    public Result keepOffer(int row, int col) {
        sync();
        Snapshot before = snapshot();
        return record(before, keepOfferBody(row, col));
    }

    private Result keepOfferBody(int row, int col) {
        if (phase != Phase.T_TEN_CHOOSE && phase != Phase.SO_CHOOSE) {
            return Result.rejected("当前不是选择保留打点的阶段");
        }
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        int keep = row * board.cols() + col;
        if (!offers.contains(keep)) {
            return Result.rejected("请点选要保留的打点（只能是刚放下的打点之一）");
        }
        int changes = 0;
        for (int i = 0; i < offers.size(); i++) {
            int cell = offers.get(i);
            if (cell == keep) {
                continue;
            }
            board.set(cell / board.cols(), cell % board.cols(), null);
            changes++;
        }
        if (board.sideToMove() != Piece.Kind.WHITE) {
            changes++;
        }
        board.setSideToMove(Piece.Kind.WHITE);
        if (changes >= 2) {
            board.mergeLastChanges(changes);
        }
        offers.clear();
        enterPhase(Phase.NORMAL);
        openingFinished = true;
        placed = 0;
        return Result.changed();
    }

    // ---------------------------------------------------------------- 内部实现

    private Result dispatchTap(int row, int col) {
        switch (phase) {
            case NORMAL:
                return Result.notHandled();
            case PLACE_THREE:
            case ADD_TWO:
                return placeSwap2Stone(row, col);
            case OPENING:
                return placeRifOpeningStone(row, col);
            case FIFTH_PLACE:
                return placeFifthCandidate(row, col);
            case FIFTH_REMOVE:
                return removeFifthAt(row, col);

            case T_OPEN1:
                return placeTaraguchiFirst(row, col);
            case T_OPEN2:
            case T_OPEN3:
            case T_OPEN4:
                return placeTaraguchiStone(row, col);
            case T_FIFTH_ONE:
                return placeTaraguchiFifth(row, col);
            case T_TEN_PLACE:
            case SO_OFFERS:
                return placeOffer(row, col);
            case T_TEN_CHOOSE:
            case SO_CHOOSE:
                return keepOfferAt(row, col);
            case SO_OPEN:
                return placeSoosorvStone(row, col);
            case SO_FOURTH:
                return placeSoosorvFourth(row, col);

            case T_SWAP1:
            case T_SWAP2:
            case T_SWAP3:
            case T_SWAP4:
            case T_SWAP5:
            case SO_SWAP1:
            case SO_SWAP2:
                return Result.rejected("请先选择交换或继续");
            case T_CHOOSE_FIFTH:
                return Result.rejected("请先选择单打或十打");
            case SO_DECLARE:
                return Result.rejected("请先声明打点数（1..8）");
            case CHOOSE:
                return Result.rejected("请先选择执黑、执白或追加两子");
            case FIRST_CHOOSE:
                return Result.rejected("请先选择执黑或执白");
            case SWAP3:
                return Result.rejected("请先选择交换或不交换");
            default:
                return Result.notHandled();
        }
    }

    private Result placeSwap2Stone(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        Piece.Kind side = board.sideToMove();
        board.set(row, col, pieceOf(side));
        board.setSideToMove(opposite(side));
        board.mergeLastChanges(2);
        placed++;
        if (phase == Phase.PLACE_THREE && placed >= 3) {
            enterPhase(Phase.CHOOSE);
            placed = 0;
        } else if (phase == Phase.ADD_TWO && placed >= 2) {
            enterPhase(Phase.FIRST_CHOOSE);
            placed = 0;
        }
        return Result.changed();
    }

    /**
     * 落一颗开局子：{@code radius} 是天元周围允许的半边长（0 表示必须天元），
     * {@code hint} 是越界时给用户看的原因。落子与换手合成一次撤销。不判禁手。
     */
    private Result placeOpeningStone(int row, int col, int radius, String hint) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        if (Math.abs(row - CENTER) > radius || Math.abs(col - CENTER) > radius) {
            return Result.rejected(hint);
        }
        Piece.Kind side = board.sideToMove();
        board.set(row, col, pieceOf(side));
        board.setSideToMove(opposite(side));
        board.mergeLastChanges(2);
        return Result.changed();
    }

    private Result placeRifOpeningStone(int row, int col) {
        int radius = placed == 0 ? 0 : (placed == 1 ? 1 : 2);
        String hint = placed == 0
                ? "黑 1 必须落在天元（第 7 行第 7 列）"
                : placed == 1
                        ? "白 2 必须落在天元周围 3×3 内（行 6..8、列 6..8）"
                        : "黑 3 必须落在天元周围 5×5 内（行 5..9、列 5..9）";
        Result r = placeOpeningStone(row, col, radius, hint);
        if (!r.ok()) {
            return r;
        }
        placed++;
        if (placed >= 3) {
            enterPhase(Phase.SWAP3);
            placed = 0;
        }
        return r;
    }

    private Result placeSoosorvStone(int row, int col) {
        int radius = placed;
        String hint = placed == 0
                ? "黑 1 必须落在天元（第 7 行第 7 列）"
                : placed == 1
                        ? "白 2 必须落在天元周围 3×3 内（行 6..8、列 6..8）"
                        : "黑 3 必须落在天元周围 5×5 内（行 5..9、列 5..9）";
        Result r = placeOpeningStone(row, col, radius, hint);
        if (!r.ok()) {
            return r;
        }
        placed++;
        if (placed >= 3) {
            enterPhase(Phase.SO_SWAP1);
            placed = 0;
        }
        return r;
    }

    private Result placeSoosorvFourth(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        Piece.Kind side = board.sideToMove();
        board.set(row, col, pieceOf(side));
        board.setSideToMove(opposite(side));
        board.mergeLastChanges(2);
        enterPhase(Phase.SO_DECLARE);
        placed = 0;
        return Result.changed();
    }

    /** 塔拉山口：黑 1 必须手动落在天元。 */
    private Result placeTaraguchiFirst(int row, int col) {
        Result r = placeOpeningStone(row, col, 0, "黑 1 必须落在天元（第 7 行第 7 列）");
        if (!r.ok()) {
            return r;
        }
        enterPhase(Phase.T_SWAP1);
        placed = 0;
        return r;
    }

    private Result placeTaraguchiStone(int row, int col) {
        int radius;
        String hint;
        Phase next;
        if (phase == Phase.T_OPEN2) {
            radius = 1;
            hint = "白 2 必须落在天元周围 3×3 内（行 6..8、列 6..8）";
            next = Phase.T_SWAP2;
        } else if (phase == Phase.T_OPEN3) {
            radius = 2;
            hint = "黑 3 必须落在天元周围 5×5 内（行 5..9、列 5..9）";
            next = Phase.T_SWAP3;
        } else {
            radius = 3;
            hint = "白 4 必须落在天元周围 7×7 内（行 4..10、列 4..10）";
            next = Phase.T_CHOOSE_FIFTH;
        }
        Result r = placeOpeningStone(row, col, radius, hint);
        if (!r.ok()) {
            return r;
        }
        enterPhase(next);
        placed = 0;
        return r;
    }

    private Result placeTaraguchiFifth(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        if (Math.abs(row - CENTER) > 4 || Math.abs(col - CENTER) > 4) {
            return Result.rejected("黑 5 必须落在天元周围 9×9 内（行 3..11、列 3..11）");
        }
        if (mode.isRenju()) {
            ForbiddenVerdict verdict = RenjuReferee.checkForbidden(board, row, col);
            if (verdict.isForbidden()) {
                return Result.rejected("黑禁手点不能作为第 5 手：" + verdict.reason());
            }
        }
        Piece.Kind side = board.sideToMove();
        board.set(row, col, pieceOf(side));
        board.setSideToMove(opposite(side));
        board.mergeLastChanges(2);
        enterPhase(Phase.T_SWAP5);
        placed = 0;
        return Result.changed();
    }

    /** 多打点：黑方连放候选点，不换手；禁手点与互为对称的重复点都拒绝。 */
    private Result placeOffer(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        int target = phase == Phase.T_TEN_PLACE ? TARAGUCHI_OFFERS : declaredOffers;
        if (target <= 0 || offers.size() >= target) {
            return Result.rejected("打点已经放满");
        }
        for (int i = 0; i < offers.size(); i++) {
            int cell = offers.get(i);
            if (isSymmetric(cell / board.cols(), cell % board.cols(), row, col)) {
                return Result.rejected(SYMMETRIC_REASON);
            }
        }
        if (mode.isRenju()) {
            ForbiddenVerdict verdict = RenjuReferee.checkForbidden(board, row, col);
            if (verdict.isForbidden()) {
                return Result.rejected("黑禁手点不能作为打点：" + verdict.reason());
            }
        }
        board.set(row, col, pieceOf(Piece.Kind.BLACK));
        offers.add(row * board.cols() + col);
        if (offers.size() >= target) {
            enterPhase(phase == Phase.T_TEN_PLACE ? Phase.T_TEN_CHOOSE : Phase.SO_CHOOSE);
            placed = 0;
        }
        return Result.changed();
    }

    private Result placeFifthCandidate(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        if (placed >= 2) {
            return Result.rejected("第五手的两个打点都已放下");
        }
        if (placed == 1 && isSymmetric(cand1Row, cand1Col, row, col)) {
            return Result.rejected(SYMMETRIC_REASON);
        }
        if (mode.isRenju()) {
            ForbiddenVerdict verdict = RenjuReferee.checkForbidden(board, row, col);
            if (verdict.isForbidden()) {
                return Result.rejected("黑禁手点不能作为第五手打点：" + verdict.reason());
            }
        }
        board.set(row, col, pieceOf(Piece.Kind.BLACK));
        placed++;
        if (placed == 1) {
            cand1Row = row;
            cand1Col = col;
            return Result.changed();
        }
        cand2Row = row;
        cand2Col = col;
        // 两个打点合成一次撤销（本阶段不换手，记录里没有行棋方变更）
        board.mergeLastChanges(2);
        enterPhase(Phase.FIFTH_REMOVE);
        return Result.changed();
    }

    /** {@link #tap(int, int)} 内部用的删子入口（跨阶段判定与实现共用一份逻辑）。 */
    private Result removeFifthAt(int row, int col) {
        return removeFifthBody(row, col);
    }

    /** {@link #tap(int, int)} 内部用的保留点入口。 */
    private Result keepOfferAt(int row, int col) {
        return keepOfferBody(row, col);
    }

    private Result chooseSecond(Piece.Kind color) {
        sync();
        Snapshot before = snapshot();
        if (phase != Phase.CHOOSE) {
            return Result.rejected("当前不是后手选色阶段");
        }
        secondChoice = color;
        enterPhase(Phase.NORMAL);
        openingFinished = true;
        placed = 0;
        return record(before, Result.recorded());
    }

    private Result chooseFirst(Piece.Kind color) {
        sync();
        Snapshot before = snapshot();
        if (phase != Phase.FIRST_CHOOSE) {
            return Result.rejected("当前不是先手选色阶段");
        }
        firstChoice = color;
        enterPhase(Phase.NORMAL);
        openingFinished = true;
        placed = 0;
        return record(before, Result.recorded());
    }

    private Result decideSwap(boolean accepted) {
        sync();
        Snapshot before = snapshot();
        Phase next = swapSuccessor();
        if (next == null) {
            return Result.rejected("当前不是交换阶段");
        }
        boolean rifFourthPending = phase == Phase.SWAP3;
        enterPhase(next);
        swapAccepted = accepted;
        swapDecided = true;
        placed = 0;
        if (rifFourthPending) {
            // 白 4 由正式落子路径完成，盘面到位后由 sync() 切到五手两打
            awaitingFourth = true;
        }
        if (next == Phase.NORMAL && !rifFourthPending) {
            openingFinished = true;
        }
        if (next == Phase.SO_OFFERS) {
            offers.clear();
        }
        return record(before, Result.recorded());
    }

    /** 当前交换阶段的下一阶段；不在交换阶段时返回 {@code null}。 */
    private Phase swapSuccessor() {
        switch (phase) {
            case SWAP3:
                return Phase.NORMAL;
            case T_SWAP1:
                return Phase.T_OPEN2;
            case T_SWAP2:
                return Phase.T_OPEN3;
            case T_SWAP3:
                return Phase.T_OPEN4;
            case T_SWAP4:
                return Phase.T_FIFTH_ONE;
            case T_SWAP5:
                return Phase.NORMAL;
            case SO_SWAP1:
                return Phase.SO_FOURTH;
            case SO_SWAP2:
                return Phase.SO_OFFERS;
            default:
                return null;
        }
    }

    private static boolean isSwapPhase(Phase p) {
        switch (p) {
            case SWAP3:
            case T_SWAP1:
            case T_SWAP2:
            case T_SWAP3:
            case T_SWAP4:
            case T_SWAP5:
            case SO_SWAP1:
            case SO_SWAP2:
                return true;
            default:
                return false;
        }
    }

    /** 切换阶段；进入新的交换阶段时清空上一个交换记录。 */
    private void enterPhase(Phase next) {
        if (isSwapPhase(next)) {
            swapDecided = false;
            swapAccepted = false;
        }
        phase = next;
    }

    private void enterInitialPhase() {
        placed = 0;
        secondChoice = null;
        firstChoice = null;
        swapAccepted = false;
        swapDecided = false;
        awaitingFourth = false;
        openingFinished = false;
        resumed = false;
        declaredOffers = 0;
        offers.clear();
        snapshots.clear();
        cand1Row = -1;
        cand1Col = -1;
        cand2Row = -1;
        cand2Col = -1;
        if (mode == OpeningMode.SWAP2) {
            phase = Phase.PLACE_THREE;
        } else if (mode == OpeningMode.RIF_THREE_SWAP_FIVE_TWO) {
            phase = Phase.OPENING;
        } else if (mode == OpeningMode.TARAGUCHI_10) {
            // 黑 1 由用户点天元落下（T_OPEN1），这里不预置棋子
            phase = Phase.T_OPEN1;
        } else if (mode == OpeningMode.SOOSORV_8) {
            phase = Phase.SO_OPEN;
        } else {
            phase = Phase.NORMAL;
            openingFinished = true;
        }
    }

    /** RIF 白 4 由正式落子路径完成：盘面凑够 4 子就把阶段推进到五手两打。 */
    private void sync() {
        if (awaitingFourth && countStones() >= 4) {
            awaitingFourth = false;
            placed = 0;
            enterPhase(Phase.FIFTH_PLACE);
        }
    }

    // ---------------------------------------------------------------- 撤销快照

    /** 记一份当前完整状态；只在操作确实成功时入栈。 */
    private Result record(Snapshot before, Result result) {
        if (!result.handled() || !result.ok()) {
            return result;
        }
        snapshots.add(before);
        return result;
    }

    private Snapshot snapshot() {
        int size = board.rows() * board.cols();
        Piece[] cells = new Piece[size];
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                cells[r * board.cols() + c] = board.get(r, c);
            }
        }
        int[] offerCopy = new int[offers.size()];
        for (int i = 0; i < offers.size(); i++) {
            offerCopy[i] = offers.get(i);
        }
        return new Snapshot(cells, board.sideToMove(), phase, placed, secondChoice, firstChoice,
                swapAccepted, swapDecided, awaitingFourth, openingFinished, resumed,
                cand1Row, cand1Col, cand2Row, cand2Col, offerCopy, declaredOffers);
    }

    private void restore(Snapshot s) {
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                Piece want = s.cells[r * board.cols() + c];
                Piece current = board.get(r, c);
                boolean same = current == null ? want == null : current.equals(want);
                if (!same) {
                    board.set(r, c, want);
                }
            }
        }
        if (board.sideToMove() != s.side) {
            board.setSideToMove(s.side);
        }
        board.clearHistory(); // 开局撤销由快照负责，棋盘不需要逐点历史
        phase = s.phase;
        placed = s.placed;
        secondChoice = s.secondChoice;
        firstChoice = s.firstChoice;
        swapAccepted = s.swapAccepted;
        swapDecided = s.swapDecided;
        awaitingFourth = s.awaitingFourth;
        openingFinished = s.openingFinished;
        resumed = s.resumed;
        cand1Row = s.cand1Row;
        cand1Col = s.cand1Col;
        cand2Row = s.cand2Row;
        cand2Col = s.cand2Col;
        declaredOffers = s.declaredOffers;
        offers.clear();
        for (int cell : s.offers) {
            offers.add(cell);
        }
    }

    // ---------------------------------------------------------------- 工具

    /**
     * 两个点是否在棋盘的 8 种对称下重合：恒等、旋转 90/180/270、水平镜像、垂直镜像、
     * 主对角线镜像、副对角线镜像（15×15 盘面中心为 7）。
     */
    private boolean isSymmetric(int row1, int col1, int row2, int col2) {
        int last = board.rows() - 1;
        int[][] images = {
            {row1, col1},
            {col1, last - row1},
            {last - row1, last - col1},
            {last - col1, row1},
            {last - row1, col1},
            {row1, last - col1},
            {col1, row1},
            {last - col1, last - row1}
        };
        for (int[] image : images) {
            if (image[0] == row2 && image[1] == col2) {
                return true;
            }
        }
        return false;
    }

    private boolean hasStones() {
        return countStones() > 0;
    }

    private int countStones() {
        int count = 0;
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                if (!board.isEmpty(r, c)) {
                    count++;
                }
            }
        }
        return count;
    }

    private boolean inside(int row, int col) {
        return row >= 0 && row < board.rows() && col >= 0 && col < board.cols();
    }

    private static String sideName(Piece.Kind side) {
        return side == Piece.Kind.BLACK ? "黑方" : "白方";
    }

    private static Piece pieceOf(Piece.Kind side) {
        return Piece.of(side, Piece.XiangqiType.NONE);
    }

    private static Piece.Kind opposite(Piece.Kind side) {
        return side == Piece.Kind.BLACK ? Piece.Kind.WHITE : Piece.Kind.BLACK;
    }
}