package com.qiyi.board.engine;

import com.qiyi.board.model.Board;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.GomokuRule;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;

import java.util.ArrayList;
import java.util.List;

/**
 * 送入原生引擎<b>之前</b>的局面自检。纯 Java，可单测。
 *
 * <p>目的：引擎对明显非法的局面往往不是报错而是崩溃或输出无意义结果，
 * 因此这里先拦住。校验范围刻意保守 —— 只查「会导致引擎行为不可预期」的结构性问题，
 * <b>不做</b>走子合法性搜索、也不裁决胜负。
 *
 * <h3>象棋检查项</h3>
 * <ol>
 *   <li>双方将/帅恰好各一个；</li>
 *   <li>将/帅必须在各自九宫内（黑行 0..2、列 3..5；红行 7..9、列 3..5）；</li>
 *   <li>将帅不得照面（同列且中间无子）；</li>
 *   <li>某一方不能同时被将军却又是对方行棋 ——
 *       即「轮到走棋的一方已经吃掉了对方的将」这类局面；</li>
 *   <li>非行棋方不能被将军（否则等于上一步走到了被将状态，局面在象棋里不成立）。</li>
 * </ol>
 * 其中「被将军」只做最基本的攻击判定（车/炮/马/兵/将，按中国象棋走法），
 * 不追求覆盖全部规则细节；<b>不确定时宁可放行</b>，以免误拦合法局面。
 *
 * <h3>五子棋检查项</h3>
 * <ol>
 *   <li>棋盘不能为空（空盘无可分析内容）；</li>
 *   <li>黑白子数量必须满足无禁手五子棋的黑先约束：{@code black == white} 或 {@code black == white + 1}；</li>
 *   <li>轮次与数量必须自洽：黑子多 1 时该白走，黑白相等时该黑走；</li>
 *   <li>盘面已存在连五时给出明确结果（该局面已是终局，继续搜索无意义）。</li>
 * </ol>
 */
public final class PositionValidator {

    /** 校验结果。{@code ok} 为 false 时 {@code message} 面向用户可读。 */
    public static final class Result {
        private final boolean ok;
        private final String message;

        private Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }

        public boolean ok() {
            return ok;
        }

        public String message() {
            return message;
        }

        static Result pass() {
            return new Result(true, null);
        }

        static Result fail(String message) {
            return new Result(false, message);
        }
    }

    private PositionValidator() {
    }

    /** 按棋种分派校验。 */
    public static Result validate(Board board) {
        if (board == null) {
            return Result.fail("没有棋盘。");
        }
        if (board.kind() == BoardKind.XIANGQI) {
            return validateXiangqi((XiangqiBoard) board);
        }
        return validateGomoku(board);
    }

    // —— 象棋 ——

    /** 九宫范围：黑方 rows 0..2，红方 rows 7..9，cols 均为 3..5。 */
    private static final int PALACE_MIN_COL = 3;
    private static final int PALACE_MAX_COL = 5;
    private static final int BLACK_PALACE_MIN_ROW = 0;
    private static final int BLACK_PALACE_MAX_ROW = 2;
    private static final int RED_PALACE_MIN_ROW = 7;
    private static final int RED_PALACE_MAX_ROW = 9;

    /** 红兵过河判定：红方在下，过河后行号 &le; 4。 */
    private static final int RED_RIVER_CROSSED_MAX_ROW = 4;
    /** 黑卒过河判定：黑方在上，过河后行号 &ge; 5。 */
    private static final int BLACK_RIVER_CROSSED_MIN_ROW = 5;

    public static Result validateXiangqi(XiangqiBoard board) {
        int rows = board.rows();
        int cols = board.cols();

        List<int[]> redGenerals = new ArrayList<>();
        List<int[]> blackGenerals = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Piece p = board.get(r, c);
                if (p == null || p.type() != Piece.XiangqiType.GENERAL) {
                    continue;
                }
                if (p.kind() == Piece.Kind.BLACK) {
                    blackGenerals.add(new int[]{r, c});
                } else {
                    redGenerals.add(new int[]{r, c});
                }
            }
        }

        if (redGenerals.size() != 1 || blackGenerals.size() != 1) {
            return Result.fail("象棋局面需要双方各有一个将/帅（当前红方 " + redGenerals.size()
                    + " 个、黑方 " + blackGenerals.size() + " 个）。");
        }

        // 各类棋子的数量上限。摆棋界面不限制用户加子，但喂给原生引擎前必须拦住，
        // 否则 NNUE 特征会超出训练分布，引擎行为不可预期。
        String tooMany = checkPieceCounts(board);
        if (tooMany != null) {
            return Result.fail(tooMany);
        }

        int[] red = redGenerals.get(0);
        int[] black = blackGenerals.get(0);

        if (!inPalace(red[0], red[1], true)) {
            return Result.fail("红方帅不在九宫内（当前第 " + red[0] + " 行第 " + (red[1] + 1)
                    + " 列；帅只能在第 7~9 行、第 4~6 列）。");
        }
        if (!inPalace(black[0], black[1], false)) {
            return Result.fail("黑方将不在九宫内（当前第 " + black[0] + " 行第 " + (black[1] + 1)
                    + " 列；将只能在第 0~2 行、第 4~6 列）。");
        }

        // 将帅照面：同列且中间无子
        if (red[1] == black[1] && noPieceBetween(board, red[0], black[0], red[1])) {
            return Result.fail("红帅与黑将照面（同一列且中间无子），这在象棋里不成立。"
                    + "请把其中一个移开或在中间放一枚棋子。");
        }

        Piece.Kind side = board.sideToMove();
        if (side == null) {
            return Result.fail("没有设定轮到哪一方走棋。");
        }

        // 非行棋方不能被将军：否则等于上一步走进了被将状态
        Piece.Kind idle = side == Piece.Kind.RED ? Piece.Kind.BLACK : Piece.Kind.RED;
        int[] idleGeneral = idle == Piece.Kind.RED ? red : black;
        if (isAttacked(board, idleGeneral[0], idleGeneral[1], side)) {
            String idleName = idle == Piece.Kind.RED ? "红方" : "黑方";
            String sideName = side == Piece.Kind.RED ? "红方" : "黑方";
            return Result.fail("当前轮到" + sideName + "走棋，但" + idleName
                    + "正处于被将军状态，这个局面在象棋里不合法。");
        }

        // 行棋方的将若已被吃掉（盘上根本不存在）已在前面拦下；
        // 若行棋方自己被将，那是合法的「应将」局面，放行。
        return Result.pass();
    }

    /**
     * 检查各类棋子数量是否超过中国象棋的上限（每方：车2、马2、炮2、象2、士2、兵/卒5、将/帅1）。
     * 超过上限的局面在真实对局中不可能出现，且会让 NNUE 特征超出训练分布。
     *
     * @return 超出时的可读原因；未超出返回 {@code null}
     */
    private static String checkPieceCounts(XiangqiBoard board) {
        // 每方的类型上限；GENERAL 已在调用方单独校验
        int[][] limits = {
                {Piece.XiangqiType.CHARIOT.ordinal(), 2},
                {Piece.XiangqiType.HORSE.ordinal(), 2},
                {Piece.XiangqiType.CANNON.ordinal(), 2},
                {Piece.XiangqiType.ELEPHANT.ordinal(), 2},
                {Piece.XiangqiType.ADVISOR.ordinal(), 2},
                {Piece.XiangqiType.SOLDIER.ordinal(), 5},
        };
        int[][] counts = new int[2][Piece.XiangqiType.values().length];
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                Piece p = board.get(r, c);
                if (p == null) {
                    continue;
                }
                int side = p.kind() == Piece.Kind.BLACK ? 0 : 1;
                counts[side][p.type().ordinal()]++;
            }
        }
        for (int side = 0; side < 2; side++) {
            String sideName = side == 0 ? "黑方" : "红方";
            for (int[] limit : limits) {
                Piece.XiangqiType type = Piece.XiangqiType.values()[limit[0]];
                int count = counts[side][limit[0]];
                if (count > limit[1]) {
                    return sideName + typeName(type) + "有 " + count + " 个，超过中国象棋上限 "
                            + limit[1] + " 个。请删掉多余的棋子。";
                }
            }
        }
        return null;
    }

    private static String typeName(Piece.XiangqiType type) {
        switch (type) {
            case CHARIOT:
                return "车";
            case HORSE:
                return "马";
            case CANNON:
                return "炮";
            case ELEPHANT:
                return "象/相";
            case ADVISOR:
                return "士/仕";
            case SOLDIER:
                return "兵/卒";
            default:
                return "棋子";
        }
    }

    private static boolean inPalace(int row, int col, boolean red) {        if (col < PALACE_MIN_COL || col > PALACE_MAX_COL) {
            return false;
        }
        return red ? (row >= RED_PALACE_MIN_ROW && row <= RED_PALACE_MAX_ROW)
                : (row >= BLACK_PALACE_MIN_ROW && row <= BLACK_PALACE_MAX_ROW);
    }

    private static boolean noPieceBetween(Board board, int rowA, int rowB, int col) {
        int from = Math.min(rowA, rowB) + 1;
        int to = Math.max(rowA, rowB);
        for (int r = from; r < to; r++) {
            if (board.get(r, col) != null) {
                return false;
            }
        }
        return true;
    }

    /**
     * 目标点是否被 {@code attacker} 方攻击。按中国象棋的精确走法判断：
     * <ul>
     *   <li><b>车</b>：四方向直线，中间无子；</li>
     *   <li><b>炮</b>：四方向直线，中间恰好一个炮架；</li>
     *   <li><b>马</b>：日字，且<b>必须查蹩马腿</b>（马腿 = 从马出发沿长边方向的那一格有子则不可走）；</li>
     *   <li><b>将/帅</b>：<b>只有竖向</b>长程照面（同列中间无子）或九宫内一步直行；
     *       横向不算 —— 将帅不能横着吃子；</li>
     *   <li><b>兵/卒</b>：未过河只能向前一步；过河后还可横向一步，但不能后退。</li>
     * </ul>
     * 不计象/士（它们无法攻击到九宫之外的将帅，且判断它们需要额外规则；漏判只会让
     * 「非行棋方被将军」这一项更宽松，不会误拦合法局面）。
     */
    private static boolean isAttacked(Board board, int row, int col, Piece.Kind attacker) {
        return attackedByChariotOrCannon(board, row, col, attacker)
                || attackedByHorse(board, row, col, attacker)
                || attackedByGeneralOrSoldier(board, row, col, attacker);
    }

    /** 车与炮：四方向直线扫描。 */
    private static boolean attackedByChariotOrCannon(Board board, int row, int col,
                                                     Piece.Kind attacker) {
        int rows = board.rows();
        int cols = board.cols();
        int[][] orth = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] d : orth) {
            int r = row + d[0];
            int c = col + d[1];
            int blockers = 0;
            while (r >= 0 && r < rows && c >= 0 && c < cols) {
                Piece p = board.get(r, c);
                if (p != null) {
                    if (p.kind() == attacker) {
                        if (blockers == 0 && p.type() == Piece.XiangqiType.CHARIOT) {
                            return true;
                        }
                        if (blockers == 1 && p.type() == Piece.XiangqiType.CANNON) {
                            return true;
                        }
                    }
                    blockers++;
                    if (blockers > 1) {
                        break; // 车炮之间最多需要一个炮架
                    }
                }
                r += d[0];
                c += d[1];
            }
        }
        return false;
    }

    /**
     * 马：日字，并检查蹩马腿。
     *
     * <p>中国象棋的马走「日」字：先沿一个轴向走 2 格，再垂直走 1 格。
     * 若沿 2 格方向的<b>相邻格</b>（马腿）有子，则该方向的两个日字点都走不到。
     * 例：马在 (hr,hc)，目标在 (row,col)。
     * 若 |row - hr| == 2 且 |col - hc| == 1，则马腿在 (hr + (row - hr) / 2, hc)；
     * 若 |row - hr| == 1 且 |col - hc| == 2，则马腿在 (hr, hc + (col - hc) / 2)。
     */
    private static boolean attackedByHorse(Board board, int row, int col, Piece.Kind attacker) {
        int rows = board.rows();
        int cols = board.cols();
        // 马可能出现在相对目标的 8 个位置
        int[][] horseDeltas = {
                {-2, -1}, {-2, 1},
                {2, -1}, {2, 1},
                {-1, -2}, {1, -2},
                {-1, 2}, {1, 2}
        };
        for (int[] d : horseDeltas) {
            int hr = row + d[0];
            int hc = col + d[1];
            if (hr < 0 || hr >= rows || hc < 0 || hc >= cols) {
                continue;
            }
            Piece p = board.get(hr, hc);
            if (p == null || p.kind() != attacker || p.type() != Piece.XiangqiType.HORSE) {
                continue;
            }
            // 从马 (hr, hc) 走向目标 (row, col)
            int dr = row - hr;
            int dc = col - hc;
            int legRow = hr;
            int legCol = hc;
            if (Math.abs(dr) == 2 && Math.abs(dc) == 1) {
                legRow = hr + dr / 2;
            } else if (Math.abs(dr) == 1 && Math.abs(dc) == 2) {
                legCol = hc + dc / 2;
            } else {
                continue;
            }
            if (legRow < 0 || legRow >= rows || legCol < 0 || legCol >= cols) {
                continue;
            }
            if (board.get(legRow, legCol) == null) {
                return true; // 马腿无子，可攻击目标
            }
        }
        return false;
    }

    /** 将/帅与兵/卒的贴身攻击。 */
    private static boolean attackedByGeneralOrSoldier(Board board, int row, int col,
                                                      Piece.Kind attacker) {
        int rows = board.rows();
        int cols = board.cols();

        // 将帅照面：只在同列、竖向、中间无子时才算（横向不成立）
        for (int r = 0; r < rows; r++) {
            if (r == row) {
                continue;
            }
            Piece p = board.get(r, col);
            if (p == null) {
                continue;
            }
            if (p.kind() == attacker && p.type() == Piece.XiangqiType.GENERAL
                    && noPieceBetween(board, row, r, col)) {
                return true;
            }
            break; // 竖向上遇到第一个子就停
        }

        int[][] orth = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] d : orth) {
            int r = row + d[0];
            int c = col + d[1];
            if (r < 0 || r >= rows || c < 0 || c >= cols) {
                continue;
            }
            Piece p = board.get(r, c);
            if (p == null || p.kind() != attacker) {
                continue;
            }
            if (p.type() == Piece.XiangqiType.GENERAL) {
                // 将帅一步直行吃子。这里要求攻击者在九宫内或目标在九宫内是多余约束，
                // 因为将帅本身受九宫限制，而目标就是对方将帅（也在九宫内）。
                return true;
            }
            if (p.type() == Piece.XiangqiType.SOLDIER
                    && attacksAsSoldier(d, attacker, r)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 兵/卒是否能攻击到相邻目标点。
     *
     * <p>中国象棋规则：未过河时只能向前一步；<b>过河后</b>才能向左/右一步；永远不能后退。
     * 红方在下（行号大），向前 = 行号减小，过河 = 行号 &le; 4；
     * 黑方在上（行号小），向前 = 行号增大，过河 = 行号 &ge; 5。
     *
     * @param direction 从<b>目标点</b>指向<b>兵所在点</b>的方向
     * @param soldierRow 兵/卒所在行
     */
    private static boolean attacksAsSoldier(int[] direction, Piece.Kind attacker, int soldierRow) {
        int dr = direction[0];
        int dc = direction[1];
        boolean red = attacker == Piece.Kind.RED;
        if (dc != 0) {
            // 横向：只有过河后才行
            return red ? soldierRow <= RED_RIVER_CROSSED_MAX_ROW
                    : soldierRow >= BLACK_RIVER_CROSSED_MIN_ROW;
        }
        // 纵向：只能向前。红兵向上（dr > 0 表示兵在目标下方），黑卒向下（dr < 0）
        return red ? dr > 0 : dr < 0;
    }

    // —— 五子棋 ——

    public static Result validateGomoku(Board board) {
        int rows = board.rows();
        int cols = board.cols();
        int black = 0;
        int white = 0;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Piece p = board.get(r, c);
                if (p == null) {
                    continue;
                }
                if (p.kind() == Piece.Kind.BLACK) {
                    black++;
                } else {
                    white++;
                }
            }
        }

        if (black != white && black != white + 1) {
            return Result.fail("黑白子数量不合理（黑 " + black + "、白 " + white
                    + "）。无禁手五子棋黑先，黑子数应等于白子数，或比白子多 1。");
        }
        // 空盘是合法的五子棋开局（轮到黑走，引擎会给出首着），因此不拒绝。
        // 但轮次必须自洽：空盘只能是黑先。
        if (black == 0 && white == 0 && board.sideToMove() != Piece.Kind.BLACK) {
            return Result.fail("空盘时应轮到黑方走棋（无禁手五子棋黑先）。");
        }

        Piece.Kind side = board.sideToMove();
        if (side == null) {
            return Result.fail("没有设定轮到哪一方走棋。");
        }
        // 黑子多 1 → 轮到白走；黑白相等 → 轮到黑走
        boolean expectBlack = black == white;
        boolean isBlackTurn = side == Piece.Kind.BLACK;
        if (expectBlack != isBlackTurn) {
            String sideName = isBlackTurn ? "黑方" : "白方";
            String expectName = expectBlack ? "黑方" : "白方";
            return Result.fail("轮次与棋子数不匹配：黑 " + black + " 子、白 " + white
                    + " 子时应轮到" + expectName + "走棋，但当前设定是" + sideName + "。");
        }

        GomokuRule rule = GomokuRule.FREESTYLE;
        if (board instanceof GomokuBoard) {
            rule = ((GomokuBoard) board).rule();
        }

        if (rule == GomokuRule.RENJU) {
            // 黑方达成精确五连或白方达成五连及以上（含长连）均为终局（成五优先于长连禁手）
            if (hasExactFive(board, Piece.Kind.BLACK, rows, cols)
                    || hasFiveInARow(board, Piece.Kind.WHITE, rows, cols)) {
                return Result.fail("盘面上已经出现连成五子，该局面已是终局，继续分析没有意义。");
            }
            // 连珠规则：黑方若已出现长连禁手，属于非法局面
            if (hasOverline(board, Piece.Kind.BLACK, rows, cols)) {
                return Result.fail("盘面上黑方已出现长连禁手，该局面不合法，继续分析没有意义。");
            }
        } else {
            if (hasFiveInARow(board, Piece.Kind.BLACK, rows, cols)
                    || hasFiveInARow(board, Piece.Kind.WHITE, rows, cols)) {
                return Result.fail("盘面上已经出现连成五子，该局面已是终局，继续分析没有意义。");
            }
        }
        if (black + white == rows * cols) {
            return Result.fail("棋盘已满，没有可分析的落点。");
        }
        return Result.pass();
    }

    private static boolean hasExactFive(Board board, Piece.Kind kind, int rows, int cols) {
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Piece p = board.get(r, c);
                if (p == null || p.kind() != kind) {
                    continue;
                }
                for (int[] d : dirs) {
                    int pr = r - d[0];
                    int pc = c - d[1];
                    if (pr >= 0 && pr < rows && pc >= 0 && pc < cols
                            && kind == kindOf(board.get(pr, pc))) {
                        continue; // 只从连线起点计数
                    }
                    int count = 0;
                    int rr = r;
                    int cc = c;
                    while (rr >= 0 && rr < rows && cc >= 0 && cc < cols
                            && kind == kindOf(board.get(rr, cc))) {
                        count++;
                        rr += d[0];
                        cc += d[1];
                    }
                    if (count == 5) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasOverline(Board board, Piece.Kind kind, int rows, int cols) {
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Piece p = board.get(r, c);
                if (p == null || p.kind() != kind) {
                    continue;
                }
                for (int[] d : dirs) {
                    int pr = r - d[0];
                    int pc = c - d[1];
                    if (pr >= 0 && pr < rows && pc >= 0 && pc < cols
                            && kind == kindOf(board.get(pr, pc))) {
                        continue; // 只从连线起点计数
                    }
                    int count = 0;
                    int rr = r;
                    int cc = c;
                    while (rr >= 0 && rr < rows && cc >= 0 && cc < cols
                            && kind == kindOf(board.get(rr, cc))) {
                        count++;
                        rr += d[0];
                        cc += d[1];
                    }
                    if (count >= 6) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean hasFiveInARow(Board board, Piece.Kind kind, int rows, int cols) {
        int[][] dirs = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                Piece p = board.get(r, c);
                if (p == null || p.kind() != kind) {
                    continue;
                }
                for (int[] d : dirs) {
                    int pr = r - d[0];
                    int pc = c - d[1];
                    if (pr >= 0 && pr < rows && pc >= 0 && pc < cols
                            && kind == kindOf(board.get(pr, pc))) {
                        continue; // 只从连线起点计数
                    }
                    int count = 0;
                    int rr = r;
                    int cc = c;
                    while (rr >= 0 && rr < rows && cc >= 0 && cc < cols
                            && kind == kindOf(board.get(rr, cc))) {
                        count++;
                        rr += d[0];
                        cc += d[1];
                    }
                    if (count >= 5) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Piece.Kind kindOf(Piece p) {
        return p == null ? null : p.kind();
    }
}
