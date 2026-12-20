package com.qiyi.board.model;

import java.util.ArrayList;
import java.util.BitSet;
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
 *   <li>RIF 白 4 由正式落子路径完成，本类核验落子记录与底盘后同步状态
 *       （白 4 确认后进入 {@link Phase#FIFTH_PLACE}），因此界面按「先问 {@code isOpening()}
 *       再决定是否调 {@code tap}」的顺序使用即可；</li>
 *   <li>恢复存档时除阶段、计数与轮次外还校验开局可达性：固定手（黑 1 天元、白 2 3×3、
 *       黑 3 5×5，塔拉山口续到白 4 7×7、黑 5 9×9）必须落在对应范围内，否则拒绝导入并
 *       保留现场；Swap2、自由对局与已结束的普通局面不按开局范围校验。</li>
 * </ul>
 *
 * <h2>开局撤销</h2>
 * <p>每次成功改变状态（落子、选色、交换、声明打点数、放打点、选保留点）之前都压入一份完整快照，
 * {@link #undo()} 弹栈并整体恢复（盘面逐点 {@code set} 回来后清空棋盘自身的撤销栈，开局撤销由快照负责）。
 * 正式落子后由棋盘优先撤销，退回开局结束位置后再由快照接管；界面通过 {@link #hasOpeningUndo()} 判断。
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
        // 与撤销快照共用生命周期，撤销后改走不会带上旧分支。
        String action;
        boolean placedStone;
        String startState;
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
        final List<Integer> moves;
        final int[] offers;
        final int declaredOffers;

        Snapshot(Piece[] cells, Piece.Kind side, Phase phase, int placed, Piece.Kind secondChoice,
                Piece.Kind firstChoice, boolean swapAccepted, boolean swapDecided,
                boolean awaitingFourth, boolean openingFinished, boolean resumed,
                int[] offers, int declaredOffers, List<Integer> moves) {
            this.moves = moves;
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

    /** 比赛开局固定前几手的颜色与范围：{0=黑、1=白, 距天元半径}。黑 1 天元、白 2 3×3、黑 3 5×5。 */
    private static final int[][] RIF_SEQUENCE = {{0, 0}, {1, 1}, {0, 2}};

    /** 塔拉山口-10 继续固定白 4 落 7×7、黑 5 落 9×9。 */
    private static final int[][] TARAGUCHI_SEQUENCE = {{0, 0}, {1, 1}, {0, 2}, {1, 3}, {0, 4}};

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
    /** 塔拉山口十打 / 索索夫-8 的候选打点，用 {@code row * cols + col} 编码。 */
    private Snapshot beforeFourth;
    private Object openingBoundary;
    /** 索索夫-8 声明的打点数（0 表示尚未声明）。 */
    private int declaredOffers;
    /** 开局撤销栈。 */
    private final List<Snapshot> snapshots = new ArrayList<>();
    /** 十打/八打/五手两打的候选点：不写进正式盘面，选定后才落子。 */
    private final List<Integer> pendingOffers = new ArrayList<>();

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

    /** 当前阶段尚未选定的候选点（行、列交替）；正式盘面上没有这些子。 */
    public int[] pendingOffers() {
        int[] result = new int[pendingOffers.size() * 2];
        for (int i = 0; i < pendingOffers.size(); i++) {
            int cell = pendingOffers.get(i);
            result[i * 2] = cell / board.cols();
            result[i * 2 + 1] = cell % board.cols();
        }
        return result;
    }

    public String exportState() {
        sync();
        return encodeState();
    }

    private String encodeState() {
        StringBuilder sb = new StringBuilder();
        sb.append(phase.name()).append('|').append(placed).append('|').append(declaredOffers)
                .append('|').append(swapDecided ? 1 : 0).append('|').append(swapAccepted ? 1 : 0)
                .append('|').append(awaitingFourth ? 1 : 0).append('|')
                .append(openingFinished ? 1 : 0);
        sb.append('|');
        for (int i = 0; i < pendingOffers.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(pendingOffers.get(i));
        }
        return sb.toString();
    }

    /** 重放成功后，界面须绑定同一副棋盘和开局状态机。 */
    public GomokuBoard board() { return board; }

    /** 仅记录当前分支的真实操作。摆棋、换边截断手顺，重启后仍以该静态盘面为起点。 */
    public String exportHistory() {
        sync();
        BitSet renjuCells = new BitSet();
        List<Integer> moves = board.recordedMoves(renjuCells);
        List<String> actions = new ArrayList<>();
        String start = encodeState();
        int openingMoves = 0;
        if (!snapshots.isEmpty() && (!openingFinished || board.onlyMovesAfter(openingBoundary))) {
            start = snapshots.get(0).startState;
            for (Snapshot before : snapshots) {
                actions.add(before.action);
                if (before.placedStone) openingMoves++;
            }
        }
        for (int i = openingMoves; i < moves.size(); i++) {
            int cell = moves.get(i);
            boolean renju = renjuCells.get(cell);
            String rule = renju == mode.isRenju() ? "" : (renju ? "r" : "f");
            actions.add(rule + cell);
        }
        return GomokuArchive.encodeHistory(board, mode, start, actions, moves);
    }

    /** 完整校验后一次提交；失败不清空当前候选、选择或撤销记录。 */
    public boolean importState(String text) {
        if (text == null || text.length() > 128) return false;
        String[] parts = text.split("\\|", -1);
        if (parts.length != 8) return false;
        for (int i = 3; i <= 6; i++) {
            if (!"0".equals(parts[i]) && !"1".equals(parts[i])) return false;
        }
        try {
            Phase next = Phase.valueOf(parts[0]);
            int count = Integer.parseInt(parts[1]);
            int declared = Integer.parseInt(parts[2]);
            boolean decided = parts[3].equals("1"), accepted = parts[4].equals("1");
            boolean waiting = parts[5].equals("1"), finished = parts[6].equals("1");
            List<Integer> parsed = new ArrayList<>();
            if (!parts[7].isEmpty()) {
                for (String item : parts[7].split(",", -1)) {
                    int cell = Integer.parseInt(item);
                    if (cell < 0 || cell >= board.rows() * board.cols() || parsed.contains(cell)
                            || parsed.size() >= TARAGUCHI_OFFERS) return false;
                    int r = cell / board.cols(), c = cell % board.cols();
                    if (!board.isEmpty(r, c) || symmetricToExisting(r, c, parsed)
                            || (mode.isRenju() && RenjuReferee.checkForbidden(board, r, c).isForbidden())) return false;
                    parsed.add(cell);
                }
            }
            if (accepted && !decided || !validStage(next, count, declared, decided, waiting, finished, parsed.size())) return false;
            phase = next;
            placed = count;
            declaredOffers = declared;
            swapDecided = decided;
            swapAccepted = accepted;
            awaitingFourth = waiting;
            openingFinished = finished;
            resumed = finished;
            firstChoice = secondChoice = null;
            pendingOffers.clear();
            pendingOffers.addAll(parsed);
            snapshots.clear();
            beforeFourth = waiting ? snapshot() : null;
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** 1.7.1 只保存了 RIF 打点数，未存坐标。仅在四子底盘确实可达时允许重打。 */
    public boolean recoverLegacyRif(String text) {
        if (mode != OpeningMode.RIF_THREE_SWAP_FIVE_TWO || text == null
                || !text.matches("(FIFTH_PLACE[|]1|FIFTH_REMOVE[|]2)[|]0[|]1[|][01][|]0[|]0[|]")) return false;
        if (!pieceOf(Piece.Kind.BLACK).equals(board.get(CENTER, CENTER))) return false;
        boolean second = false, third = false;
        for (int r = CENTER - 2; r <= CENTER + 2; r++) {
            for (int c = CENTER - 2; c <= CENTER + 2; c++) {
                if (r == CENTER && c == CENTER) continue;
                Piece p = board.get(r, c);
                if (p == null) continue;
                if (p.kind() == Piece.Kind.WHITE && inOpeningArea(r, c, 1)) second = true;
                if (p.kind() == Piece.Kind.BLACK) third = true;
            }
        }
        return second && third && importState("FIFTH_PLACE|0" + text.substring(text.indexOf('|') + 2));
    }

    /** 包括由普通两击落子入口处理的 RIF 白四；isOpening 仅负责是否接管点击。 */
    public boolean openingInProgress() {
        sync();
        return !openingFinished;
    }

    private boolean validStage(Phase next, int count, int declared, boolean decided,
                               boolean waiting, boolean finished, int size) {
        if (count < 0 || count > 2 || declared < 0 || declared > SOOSORV_MAX_OFFERS) return false;
        if (waiting && (mode != OpeningMode.RIF_THREE_SWAP_FIVE_TWO || next != Phase.NORMAL)) return false;
        if (finished != (next == Phase.NORMAL && !waiting)) return false;
        boolean needsDeclaration = next == Phase.SO_SWAP2 || next == Phase.SO_OFFERS || next == Phase.SO_CHOOSE;
        if (declared != 0 && !(needsDeclaration || finished && mode == OpeningMode.SOOSORV_8)) return false;
        if (needsDeclaration && declared == 0) return false;
        if (finished) return count == 0 && size == 0 && (!decided || mode.isRenju() && mode.hasOpening());
        OpeningMode required = switch (next) {
            case PLACE_THREE, CHOOSE, ADD_TWO, FIRST_CHOOSE -> OpeningMode.SWAP2;
            case NORMAL, OPENING, SWAP3, FIFTH_PLACE, FIFTH_REMOVE -> OpeningMode.RIF_THREE_SWAP_FIVE_TWO;
            case SO_OPEN, SO_SWAP1, SO_FOURTH, SO_DECLARE, SO_SWAP2, SO_OFFERS, SO_CHOOSE -> OpeningMode.SOOSORV_8;
            default -> OpeningMode.TARAGUCHI_10;
        };
        if (mode != required) return false;
        boolean afterSwap = switch (next) {
            case NORMAL, FIFTH_PLACE, FIFTH_REMOVE, T_OPEN2, T_OPEN3, T_OPEN4, T_CHOOSE_FIFTH,
                    T_FIFTH_ONE, T_TEN_PLACE, T_TEN_CHOOSE, SO_FOURTH, SO_DECLARE, SO_OFFERS, SO_CHOOSE -> true;
            default -> false;
        };
        if (decided != afterSwap) return false;
        boolean validCounts = switch (next) {
            case PLACE_THREE, OPENING, SO_OPEN -> size == 0;
            case ADD_TWO -> size == 0 && count < 2;
            case FIFTH_PLACE -> count == size && size < 2;
            case FIFTH_REMOVE -> count == 2 && size == 2;
            case SO_OFFERS -> count == 0 && size < declared;
            case SO_CHOOSE -> count == 0 && size == declared;
            case T_TEN_PLACE -> count == 0 && size < TARAGUCHI_OFFERS;
            case T_TEN_CHOOSE -> count == 0 && size == TARAGUCHI_OFFERS;
            default -> count == 0 && size == 0;
        };
        int stones = switch (next) {
            case T_OPEN1 -> 0;
            case PLACE_THREE, OPENING, SO_OPEN -> count;
            case T_SWAP1, T_OPEN2 -> 1;
            case T_SWAP2, T_OPEN3 -> 2;
            case NORMAL, CHOOSE, SWAP3, SO_SWAP1, SO_FOURTH, T_SWAP3, T_OPEN4 -> 3;
            case ADD_TWO -> 3 + count;
            case FIRST_CHOOSE, T_SWAP5 -> 5;
            default -> 4;
        };
        if (!validCounts || countStones() != stones || board.sideToMove() != (stones % 2 == 0 ? Piece.Kind.BLACK : Piece.Kind.WHITE)) return false;
        int black = 0;
        for (int r = 0; r < board.rows(); r++) for (int c = 0; c < board.cols(); c++) {
            Piece piece = board.get(r, c);
            if (piece != null && piece.kind() == Piece.Kind.BLACK) black++;
        }
        return black == (stones + 1) / 2 && openingReachable(stones);
    }

    /**
     * 导入的开局状态是否与盘面棋子相容。
     *
     * <p>比赛开局的固定手有指定颜色与范围（黑 1 天元、白 2 3×3、黑 3 5×5，塔拉山口再往后是
     * 白 4 7×7、黑 5 9×9），而存档里只有棋子、没有摆子顺序。因此按「同色棋子能否被这些落点
     * 容纳」判断：范围是逐级放大的包含关系，第 i 个要求（由近到远）至少要有 i 颗该色子落在
     * 其中。多出来的自由手（如 RIF 白 4）不受约束。
     *
     * <p>只约束开局阶段本身：Swap2 摆子不限位置，自由对局没有约束，已结束的普通局面在
     * {@link #validStage} 里提前放行，历史存档因此仍能恢复。
     */
    private boolean openingReachable(int stones) {
        int[][] sequence = openingSequence();
        if (sequence == null || stones <= 0) {
            return true;
        }
        int required = Math.min(stones, sequence.length);
        int[] blackRadii = new int[required];
        int[] whiteRadii = new int[required];
        int blackSlots = 0;
        int whiteSlots = 0;
        for (int i = 0; i < required; i++) {
            if (sequence[i][0] == 0) {
                blackRadii[blackSlots++] = sequence[i][1];
            } else {
                whiteRadii[whiteSlots++] = sequence[i][1];
            }
        }
        return accommodates(Piece.Kind.BLACK, blackRadii, blackSlots)
                && accommodates(Piece.Kind.WHITE, whiteRadii, whiteSlots);
    }

    /** 同色棋子逐级满足范围要求：第 i 个要求至少要有 i+1 颗该色子落在范围内。 */
    private boolean accommodates(Piece.Kind color, int[] radii, int count) {
        for (int i = 0; i < count; i++) {
            if (stonesWithin(color, radii[i]) < i + 1) {
                return false;
            }
        }
        return true;
    }

    private int stonesWithin(Piece.Kind color, int radius) {
        int count = 0;
        for (int r = CENTER - radius; r <= CENTER + radius; r++) {
            for (int c = CENTER - radius; c <= CENTER + radius; c++) {
                if (!inside(r, c)) {
                    continue;
                }
                Piece piece = board.get(r, c);
                if (piece != null && piece.kind() == color) {
                    count++;
                }
            }
        }
        return count;
    }

    /** 该模式固定开局的落子顺序与范围；Swap2 与自由对局不限制位置。 */
    private int[][] openingSequence() {
        if (mode == OpeningMode.RIF_THREE_SWAP_FIVE_TWO || mode == OpeningMode.SOOSORV_8) {
            return RIF_SEQUENCE;
        }
        if (mode == OpeningMode.TARAGUCHI_10) {
            return TARAGUCHI_SEQUENCE;
        }
        return null;
    }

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

    private long forbiddenRevision = -1;
    private BitSet rawForbidden;

    private BitSet forbiddenSnapshot() {
        if (rawForbidden == null || forbiddenRevision != board.revision()) {
            rawForbidden = RenjuReferee.forbiddenPoints(board);
            forbiddenRevision = board.revision();
        }
        return (BitSet) rawForbidden.clone();
    }

    /** 当前局面的禁手提示快照，点号为 row * cols + col。 */
    public BitSet forbiddenPoints() {
        Phase current = phase();
        if (board.playMode() != PlayMode.RULE_BASED || board.sideToMove() != Piece.Kind.BLACK
                || board.rule() != GomokuRule.RENJU || board.hasFiveInARow()) {
            return new BitSet();
        }
        switch (current) {
            case NORMAL:
                return forbiddenSnapshot();
            case T_FIFTH_ONE:
            case FIFTH_PLACE:
            case T_TEN_PLACE:
            case SO_OFFERS:
                break;
            default:
                return new BitSet(); // 摆前四手、交换、声明、选留点都不判禁手。
        }
        if (!mode.isRenju()) return new BitSet();
        BitSet points = forbiddenSnapshot();
        for (int i = points.nextSetBit(0); i >= 0; i = points.nextSetBit(i + 1)) {
            int row = i / board.cols();
            int col = i % board.cols();
            if (current == Phase.T_FIFTH_ONE ? !inOpeningArea(row, col, openingRadius())
                    : pendingOffers.contains(i) || symmetricToExisting(row, col, pendingOffers)) {
                points.clear(i); // 开局规则先于禁手拒绝的点不是禁手提示。
            }
        }
        return points;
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
                return pendingOffers.size();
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

    /** 当前是否正摆一颗棋，且之后对方仍有交换或选色的机会；只在这种情况下找平衡点。 */
    public boolean opponentMaySwap() {
        switch (phase()) {
            case PLACE_THREE:
            case ADD_TWO:
            case OPENING:
            case T_OPEN1:
            case T_OPEN2:
            case T_OPEN3:
            case T_OPEN4:
            case T_FIFTH_ONE:
            case SO_OPEN:
            case SO_FOURTH:
                return true;
            default:
                return false; // 选色、交换等决策没有下一颗开局摆子；分析的是眼前局面。
        }
    }

    /** 平衡搜索需排除的区域外空点；点号为 row * cols + col，无摆子范围限制时返回空集。 */
    public BitSet blockedAnalysisPoints() {
        BitSet blocked = new BitSet();
        int radius = openingRadius();
        if (radius < 0) {
            return blocked;
        }
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                if (board.isEmpty(r, c) && !inOpeningArea(r, c, radius)) {
                    blocked.set(r * board.cols() + c);
                }
            }
        }
        return blocked;
    }

    /** 天元周围摆子范围；-1 表示不按中心方框限制。 */
    private int openingRadius() {
        switch (phase()) {
            case T_OPEN1:
                return 0;
            case T_OPEN2:
                return 1;
            case T_OPEN3:
                return 2;
            case T_OPEN4:
                return 3;
            case T_FIFTH_ONE:
                return 4;
            case OPENING:
            case SO_OPEN:
                return placed; // 已摆 0/1/2 子时，下一子分别在 1×1、3×3、5×5 内。
            default:
                return -1;
        }
    }

    private static boolean inOpeningArea(int row, int col, int radius) {
        return Math.abs(row - CENTER) <= radius && Math.abs(col - CENTER) <= radius;
    }

    /** 当前该谁下、该做什么的中文提示，供状态栏显示。 */
    public String statusText() {
        sync();
        switch (phase) {
            case PLACE_THREE:
                return "摆第 " + (placed + 1) + "/3 子";
            case CHOOSE:
                return "请选择执黑、执白，或追加两子";
            case ADD_TWO:
                return "再摆 " + (placed + 1) + "/2 子";
            case FIRST_CHOOSE:
                return "请选择执黑或执白";
            case OPENING:
                if (placed == 0) {
                    return "请点天元";
                }
                return placed == 1 ? "白方，下在 3×3 里" : "黑方，下在 5×5 里";
            case SWAP3:
                return "请选择交换或继续";
            case FIFTH_PLACE:
                return "放第 " + (placed + 1) + " 个打点";
            case FIFTH_REMOVE:
                return "请点选要删去的打点";
            case T_OPEN1:
                return "请点天元落黑1";
            case T_SWAP1:
            case T_SWAP2:
            case T_SWAP3:
            case T_SWAP4:
            case T_SWAP5:
            case SO_SWAP1:
            case SO_SWAP2:
                return "请选择交换或继续";
            case T_OPEN2:
                return "白方，下在 3×3 里";
            case T_OPEN3:
                return "黑方，下在 5×5 里";
            case T_OPEN4:
                return "白方，下在 7×7 里";
            case T_CHOOSE_FIFTH:
                return "请选择单打/十打";
            case T_FIFTH_ONE:
                return "黑方，下在 9×9 里";
            case T_TEN_PLACE:
                return "放第 " + (pendingOffers.size() + 1) + "/" + TARAGUCHI_OFFERS + " 个打点";
            case T_TEN_CHOOSE:
                return "请点选要保留的打点";
            case SO_OPEN:
                if (placed == 0) {
                    return "请点天元";
                }
                return placed == 1 ? "白方，下在 3×3 里" : "黑方，下在 5×5 里";
            case SO_FOURTH:
                return "白方任意下一子";
            case SO_DECLARE:
                return "请声明打点数（1..8）";
            case SO_OFFERS:
                return "放第 " + (pendingOffers.size() + 1) + "/" + declaredOffers + " 个打点";
            case SO_CHOOSE:
                return "请点选要保留的打点";
            case NORMAL:
            default:
                if (awaitingFourth) {
                    return "白方任意下一子";
                }
                return "轮到" + sideName(board.sideToMove());
        }
    }

    // ---------------------------------------------------------------- 开局重置

    /** 回到该模式的开局初始状态并清盘（正式对局模式下等同于清盘）。 */
    public void reset() {
        if (mode.hasOpening()) board.setPlayMode(PlayMode.RULE_BASED);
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
        pendingOffers.clear();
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
        if (!hasOpeningUndo()) {
            return false;
        }
        restore(snapshots.remove(snapshots.size() - 1));
        return true;
    }

    /** 是否还有可回退的开局操作；界面据此决定撤销是走开局流程还是交给棋盘。 */
    public boolean hasOpeningUndo() {
        return !snapshots.isEmpty() && (!openingFinished || board.historyTop() == openingBoundary);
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
        return record(before, dispatchTap(row, col), Integer.toString(row * board.cols() + col));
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
        return record(before, Result.recorded(), "add");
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
        return record(before, Result.recorded(), "single");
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
        return record(before, Result.recorded(), "ten");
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
        return record(before, Result.recorded(), "d" + n);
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
        return record(before, removeFifthBody(row, col), Integer.toString(row * board.cols() + col));
    }

    private Result removeFifthBody(int row, int col) {
        if (phase != Phase.FIFTH_REMOVE) {
            return Result.rejected("当前不是五手两打的删子阶段");
        }
        if (!inside(row, col) || pendingOffers.size() != 2) return Result.rejected("候选点无效");
        boolean isFirst = row * board.cols() + col == pendingOffers.get(0);
        boolean isSecond = row * board.cols() + col == pendingOffers.get(1);
        if (!isFirst && !isSecond) {
            return Result.rejected("请点选要删去的打点（只能是第五手的两个候选点之一）");
        }
        int keep = pendingOffers.get(isFirst ? 1 : 0);
        int keepRow = keep / board.cols(), keepCol = keep % board.cols();
        board.set(keepRow, keepCol, pieceOf(Piece.Kind.BLACK));
        board.setSideToMove(Piece.Kind.WHITE);
        board.mergeLastChanges(2);
        board.markPlayed(keepRow, keepCol);
        pendingOffers.clear();
        enterPhase(Phase.NORMAL);
        openingFinished = true;
        placed = 0;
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
        return record(before, keepOfferBody(row, col), Integer.toString(row * board.cols() + col));
    }

    private Result keepOfferBody(int row, int col) {
        if (phase != Phase.T_TEN_CHOOSE && phase != Phase.SO_CHOOSE) {
            return Result.rejected("当前不是选择保留打点的阶段");
        }
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        int keep = row * board.cols() + col;
        if (!pendingOffers.contains(keep)) {
            return Result.rejected("请点选要保留的打点（只能是刚放下的打点之一）");
        }
        board.set(row, col, pieceOf(Piece.Kind.BLACK));
        board.setSideToMove(Piece.Kind.WHITE);
        board.mergeLastChanges(2);
        board.markPlayed(row, col);
        pendingOffers.clear();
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
        board.markPlayed(row, col);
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

    /** 落一颗受范围限制的开局子；{@code hint} 是越界提示。落子与换手合成一次撤销。不判禁手。 */
    private Result placeOpeningStone(int row, int col, String hint) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col)) {
            return Result.rejected("该点已有棋子");
        }
        if (!inOpeningArea(row, col, openingRadius())) {
            return Result.rejected(hint);
        }
        Piece.Kind side = board.sideToMove();
        board.set(row, col, pieceOf(side));
        board.setSideToMove(opposite(side));
        board.mergeLastChanges(2);
        board.markPlayed(row, col);
        return Result.changed();
    }

    private Result placeRifOpeningStone(int row, int col) {
        String hint = placed == 0
                ? "黑 1 必须落在天元（第 7 行第 7 列）"
                : placed == 1
                        ? "白 2 必须落在天元周围 3×3 内（行 6..8、列 6..8）"
                        : "黑 3 必须落在天元周围 5×5 内（行 5..9、列 5..9）";
        Result r = placeOpeningStone(row, col, hint);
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
        String hint = placed == 0
                ? "黑 1 必须落在天元（第 7 行第 7 列）"
                : placed == 1
                        ? "白 2 必须落在天元周围 3×3 内（行 6..8、列 6..8）"
                        : "黑 3 必须落在天元周围 5×5 内（行 5..9、列 5..9）";
        Result r = placeOpeningStone(row, col, hint);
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
        board.markPlayed(row, col);
        enterPhase(Phase.SO_DECLARE);
        placed = 0;
        return Result.changed();
    }

    /** 塔拉山口：黑 1 必须手动落在天元。 */
    private Result placeTaraguchiFirst(int row, int col) {
        Result r = placeOpeningStone(row, col, "黑 1 必须落在天元（第 7 行第 7 列）");
        if (!r.ok()) {
            return r;
        }
        enterPhase(Phase.T_SWAP1);
        placed = 0;
        return r;
    }

    private Result placeTaraguchiStone(int row, int col) {
        String hint;
        Phase next;
        if (phase == Phase.T_OPEN2) {
            hint = "白 2 必须落在天元周围 3×3 内（行 6..8、列 6..8）";
            next = Phase.T_SWAP2;
        } else if (phase == Phase.T_OPEN3) {
            hint = "黑 3 必须落在天元周围 5×5 内（行 5..9、列 5..9）";
            next = Phase.T_SWAP3;
        } else {
            hint = "白 4 必须落在天元周围 7×7 内（行 4..10、列 4..10）";
            next = Phase.T_CHOOSE_FIFTH;
        }
        Result r = placeOpeningStone(row, col, hint);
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
        if (!inOpeningArea(row, col, openingRadius())) {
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
        board.markPlayed(row, col);
        enterPhase(Phase.T_SWAP5);
        placed = 0;
        return Result.changed();
    }

    /** 多打点：候选点只记在开局里，不写正式盘面；禁手与对称都相对共同底盘判断。 */
    private Result placeOffer(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col) || pendingOffers.contains(row * board.cols() + col)) {
            return Result.rejected("该点已有棋子");
        }
        int target = phase == Phase.T_TEN_PLACE ? TARAGUCHI_OFFERS : declaredOffers;
        if (target <= 0 || pendingOffers.size() >= target) {
            return Result.rejected("打点已经放满");
        }
        if (symmetricToExisting(row, col, pendingOffers)) {
            return Result.rejected(SYMMETRIC_REASON);
        }
        if (mode.isRenju()) {
            ForbiddenVerdict verdict = RenjuReferee.checkForbidden(board, row, col);
            if (verdict.isForbidden()) {
                return Result.rejected("黑禁手点不能作为打点：" + verdict.reason());
            }
        }
        pendingOffers.add(row * board.cols() + col);
        if (pendingOffers.size() >= target) {
            enterPhase(phase == Phase.T_TEN_PLACE ? Phase.T_TEN_CHOOSE : Phase.SO_CHOOSE);
            placed = 0;
        }
        return Result.recorded();
    }

    private Result placeFifthCandidate(int row, int col) {
        if (!inside(row, col)) {
            return Result.rejected("坐标越界");
        }
        if (!board.isEmpty(row, col) || pendingOffers.contains(row * board.cols() + col)) {
            return Result.rejected("该点已有棋子");
        }
        if (pendingOffers.size() >= 2) {
            return Result.rejected("第五手的两个打点都已放下");
        }
        if (symmetricToExisting(row, col, pendingOffers)) {
            return Result.rejected(SYMMETRIC_REASON);
        }
        if (mode.isRenju()) {
            ForbiddenVerdict verdict = RenjuReferee.checkForbidden(board, row, col);
            if (verdict.isForbidden()) {
                return Result.rejected("黑禁手点不能作为第五手打点：" + verdict.reason());
            }
        }
        pendingOffers.add(row * board.cols() + col);
        placed = pendingOffers.size();
        if (placed == 1) {
            return Result.recorded();
        }
        enterPhase(Phase.FIFTH_REMOVE);
        return Result.recorded();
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
        return record(before, Result.recorded(), color == Piece.Kind.BLACK ? "black" : "white");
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
        return record(before, Result.recorded(), color == Piece.Kind.BLACK ? "black" : "white");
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
            beforeFourth = snapshot();
        }
        if (next == Phase.NORMAL && !rifFourthPending) {
            openingFinished = true;
        }

        return record(before, Result.recorded(), accepted ? "swap" : "decline");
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
        pendingOffers.clear();
        snapshots.clear();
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

    /** 只接收已确认的白四；摆子、换边、预选或其它盘面替换都不能代替落子。 */
    private void sync() {
        if (!awaitingFourth || beforeFourth == null || board.playMode() != PlayMode.RULE_BASED
                || board.sideToMove() != Piece.Kind.BLACK || beforeFourth.side != Piece.Kind.WHITE) return;
        int cell = board.lastConfirmedCell();
        if (cell < 0 || beforeFourth.cells[cell] != null || countStones() != 4) return;
        for (int i = 0; i < beforeFourth.cells.length; i++) {
            Piece expected = i == cell ? pieceOf(Piece.Kind.WHITE) : beforeFourth.cells[i];
            if (!java.util.Objects.equals(expected, board.get(i / board.cols(), i % board.cols()))) return;
        }
        record(beforeFourth, Result.changed(), Integer.toString(cell));
        beforeFourth = null;
        awaitingFourth = false;
        placed = 0;
        enterPhase(Phase.FIFTH_PLACE);
    }

    // ---------------------------------------------------------------- 撤销快照

    /** 记一份当前完整状态；只在操作确实成功时入栈。 */
    private Result record(Snapshot before, Result result, String action) {
        if (!result.handled() || !result.ok()) {
            return result;
        }
        before.action = action;
        before.placedStone = result.boardChanged();
        snapshots.add(before);
        if (openingFinished) openingBoundary = board.historyTop();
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
        int[] offerCopy = new int[pendingOffers.size()];
        for (int i = 0; i < pendingOffers.size(); i++) {
            offerCopy[i] = pendingOffers.get(i);
        }
        Snapshot current = new Snapshot(cells, board.sideToMove(), phase, placed, secondChoice, firstChoice,
                swapAccepted, swapDecided, awaitingFourth, openingFinished, resumed,
                offerCopy, declaredOffers, board.playedCells());
        if (snapshots.isEmpty()) current.startState = encodeState();
        return current;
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
        board.restoreOpeningPrefix(s.moves, mode.isRenju());
        phase = s.phase;
        placed = s.placed;
        secondChoice = s.secondChoice;
        firstChoice = s.firstChoice;
        swapAccepted = s.swapAccepted;
        swapDecided = s.swapDecided;
        awaitingFourth = s.awaitingFourth;
        beforeFourth = awaitingFourth ? s : null;
        openingFinished = s.openingFinished;
        resumed = s.resumed;
        declaredOffers = s.declaredOffers;
        pendingOffers.clear();
        for (int cell : s.offers) {
            pendingOffers.add(cell);
        }
    }

    // ---------------------------------------------------------------- 工具

    /** 新候选与已有候选对称即拒绝；底盘本身对称时才按保持棋形的变换判断。 */
    private boolean symmetricToExisting(int row, int col, List<Integer> existing) {
        for (int cell : existing) {
            int er = cell / board.cols();
            int ec = cell % board.cols();
            if (!isSymmetric(er, ec, row, col)) {
                continue;
            }
            if (symmetryPreservesBoard(er, ec, row, col)) {
                return true;
            }
            // 底盘不对称时，坐标对称的两点对白方仍是不同方案，但比赛规则要求候选互不相同，
            // 直接拒绝比放行更接近「不能对称」的习惯。
            return true;
        }
        return false;
    }

    private boolean symmetryPreservesBoard(int row1, int col1, int row2, int col2) {
        int last = board.rows() - 1;
        int dr = 0;
        int dc = 0;
        boolean found = false;
        int[][] maps = {
            {row1, col1, 0, 0},
            {col1, last - row1, 1, 0},
            {last - row1, last - col1, 2, 0},
            {last - col1, row1, 3, 0},
            {last - row1, col1, 4, 0},
            {row1, last - col1, 5, 0},
            {col1, row1, 6, 0},
            {last - col1, last - row1, 7, 0}
        };
        for (int[] map : maps) {
            if (map[0] == row2 && map[1] == col2) {
                dr = map[2];
                found = true;
                break;
            }
        }
        if (!found || dr == 0) {
            return true;
        }
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                int[] image = imageOf(r, c, dr, last);
                Piece here = board.get(r, c);
                Piece there = board.get(image[0], image[1]);
                if (here == null ? there != null : there == null || here.kind() != there.kind()) {
                    return false;
                }
            }
        }
        return true;
    }

    private int[] imageOf(int row, int col, int kind, int last) {
        switch (kind) {
            case 1: return new int[]{col, last - row};
            case 2: return new int[]{last - row, last - col};
            case 3: return new int[]{last - col, row};
            case 4: return new int[]{last - row, col};
            case 5: return new int[]{row, last - col};
            case 6: return new int[]{col, row};
            case 7: return new int[]{last - col, last - row};
            default: return new int[]{row, col};
        }
    }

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
