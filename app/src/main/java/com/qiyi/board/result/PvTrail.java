package com.qiyi.board.result;

import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.GameRules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 变例跟随：记住当前根的一选 PV，用户走出 PV 里的那一步就消费它并给出下一步。
 * 纯 Java，不依赖 Android。
 *
 * <ul>
 *   <li>{@link #record} 只保留<b>第一个坏 token 之前</b>的连续合法前缀（坏 token 之后不再采信，
 *       避免把后面的着法错当成对方的第二手）；第一个 token 就坏，则整条无效。</li>
 *   <li>{@link #advance} 只认队首，命中就消费并返回新队首；未命中、棋种变、已到头都清空。</li>
 *   <li>不保存深度、评分与已消费着法，{@link #record} 的列表就是全部依据。</li>
 * </ul>
 *
 * <p>坐标写法：五子棋 {@code 列,行}（0 起，0..14，拒绝尾逗号）；
 * 象棋 {@code 起点+终点} 四字符，列 {@code a}..{@code i}、行号 {@code 9-行}，拒收起终点相同。
 * {@code (none)}/`0000`、空白、格式不合法、越界都不是落点。
 */
public final class PvTrail {

    /** 变例棋种；{@code null} 表示没有变例。 */
    private BoardKind kind;

    /** 规范化后的着法队列（已消费前缀保留，{@link #cursor} 指向队首）。 */
    private List<String> moves = Collections.emptyList();

    private int cursor;

    /** 清空变例。 */
    public void clear() {
        kind = null;
        moves = Collections.emptyList();
        cursor = 0;
    }

    /**
     * 记下当前根的一选 PV，整体替换旧的。
     *
     * <p>只在拿到当前根真实一选 PV 时调用；裸 {@code bestmove} 不是变例，不要用它 record。
     * {@code null}、空表、或第一个 token 就不可用时等价于 {@link #clear()}。
     */
    public void record(BoardKind kind, List<String> pv) {
        if (kind == null || pv == null || pv.isEmpty()) {
            clear();
            return;
        }
        List<String> normalized = new ArrayList<>(pv.size());
        for (String raw : pv) {
            String move = normalize(kind, raw);
            if (move == null) {
                // 坏 token 截断：后面的着法不能顶上来当下一手
                break;
            }
            normalized.add(move);
        }
        if (normalized.isEmpty()) {
            clear();
            return;
        }
        this.kind = kind;
        this.moves = Collections.unmodifiableList(normalized);
        this.cursor = 0;
    }

    /**
     * 用户走了 {@code actualMove}：是队首就消费并返回新队首。
     *
     * @return 下一着；未命中、棋种变了、已到头或本来就空时 {@code null}
     */
    public String advance(BoardKind kind, String actualMove) {
        if (this.kind == null || cursor >= moves.size()) {
            clear();
            return null;
        }
        if (kind != this.kind) {
            clear();
            return null;
        }
        String actual = normalize(kind, actualMove);
        if (actual == null || !actual.equals(moves.get(cursor))) {
            clear();
            return null;
        }
        cursor++;
        return predictedMove();
    }

    /** 当前预测；没有变例或已到头时 {@code null}。 */
    public String predictedMove() {
        if (kind == null || cursor >= moves.size()) {
            return null;
        }
        return moves.get(cursor);
    }

    /**
     * 从队首（{@link #predictedMove()}）起的剩余着法，只读快照；没有变例或已到头时为空表。
     *
     * <p>给调用方判断「新 PV 是否只是当前尾巴的前缀」用：是前缀就保留这条更长的旧线，
     * 分歧才 {@link #record} 整体替换。
     */
    public List<String> remainingMoves() {
        if (kind == null || cursor >= moves.size()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(moves.subList(cursor, moves.size())));
    }

    // —— 坐标 ——

    /**
     * 界面合法步（行、列均 0 起）→ 协议字符串。五子棋只用落点，忽略 {@code from*}；
     * 象棋四个参数都要在盘内且不同格。只编码与查范围，不判棋规。
     *
     * @return 棋种为 {@code null}、越界或起终点相同时 {@code null}
     */
    public static String protocolMove(BoardKind kind, int fromRow, int fromCol, int toRow, int toCol) {
        if (kind == null) {
            return null;
        }
        if (kind == BoardKind.GOMOKU) {
            if (!onBoard(kind, toRow, toCol)) {
                return null;
            }
            return toCol + "," + toRow;
        }
        if (!onBoard(kind, fromRow, fromCol) || !onBoard(kind, toRow, toCol)) {
            return null;
        }
        if (fromRow == toRow && fromCol == toCol) {
            return null;
        }
        return square(kind, fromRow, fromCol) + square(kind, toRow, toCol);
    }

    /**
     * 引擎 token → 规范写法；不是落点时 {@code null}。
     *
     * <p>拒绝：空白、{@code (none)}/`0000`、格式不合法、越界、五子棋尾逗号、象棋起终点相同。
     */
    public static String normalize(BoardKind kind, String raw) {
        if (kind == null || raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || SearchPick.isNoLegalMoveToken(trimmed)) {
            return null;
        }
        return kind == BoardKind.GOMOKU ? normalizeGomoku(trimmed) : normalizeXiangqi(trimmed);
    }

    private static String normalizeGomoku(String move) {
        if (move.endsWith(",")) {
            // "9,6," 这类残缺输入：split 会吃掉尾空串，必须显式拒绝
            return null;
        }
        String[] parts = move.split(",");
        if (parts.length != 2) {
            return null;
        }
        int col;
        int row;
        try {
            col = Integer.parseInt(parts[0].trim());
            row = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (!onBoard(BoardKind.GOMOKU, row, col)) {
            return null;
        }
        return col + "," + row;
    }

    private static String normalizeXiangqi(String move) {
        String lowered = move.toLowerCase(Locale.ROOT);
        if (lowered.length() != 4) {
            return null;
        }
        if (!isSquare(lowered.charAt(0), lowered.charAt(1))
                || !isSquare(lowered.charAt(2), lowered.charAt(3))) {
            return null;
        }
        if (lowered.charAt(0) == lowered.charAt(2) && lowered.charAt(1) == lowered.charAt(3)) {
            // 起终点相同不是一个着法
            return null;
        }
        return lowered;
    }

    private static boolean isSquare(char col, char row) {
        return col >= 'a' && col - 'a' < GameRules.XIANGQI_COLS
                && row >= '0' && row - '0' < GameRules.XIANGQI_ROWS;
    }

    private static boolean onBoard(BoardKind kind, int row, int col) {
        if (row < 0 || col < 0) {
            return false;
        }
        if (kind == BoardKind.GOMOKU) {
            return row < GameRules.GOMOKU_SIZE && col < GameRules.GOMOKU_SIZE;
        }
        return row < GameRules.XIANGQI_ROWS && col < GameRules.XIANGQI_COLS;
    }

    private static String square(BoardKind kind, int row, int col) {
        if (kind == BoardKind.GOMOKU) {
            return col + "," + row;
        }
        return String.valueOf((char) ('a' + col)) + (GameRules.XIANGQI_ROWS - 1 - row);
    }
}