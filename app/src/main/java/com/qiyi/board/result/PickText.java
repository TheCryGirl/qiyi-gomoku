package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.Piece;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 把 {@link SearchPick} 渲染成给人看的文字，并把同一份结论变成棋盘箭头。纯 Java，可直接单测。
 *
 * <h2>只显示引擎真实上报的东西</h2>
 * 着法一律换成棋盘上画着的坐标（五子棋 {@code A1..O15}、象棋 {@code (行,列)}，列 1 起、行 0 起），
 * 同时把引擎原文放在括号里便于核对；深度显示引擎上报的「已搜深度」，没报就写「—」，
 * 不推算、不四舍五入、不补默认值。
 *
 * <h2>三种状态各说各的话</h2>
 * <ul>
 *   <li>{@link State#PROGRESS}：只有候选 1 的着法算首选；候选 1 还没到就写「暂无首选」，
 *       绝不拿候选 2 起的结果顶替。</li>
 *   <li>{@link State#FINISHED}：以结束行（Pikafish {@code bestmove} / Rapfi 裸坐标）为准；
 *       最终着法与候选 1 的 PV 首着不一致时，明确说明上一次 PV 的深度/评分不适用于它。</li>
 *   <li>{@link State#STOPPED}：说明结果可能不完整，并把停止前看到的首选原样列出。</li>
 * </ul>
 *
 * <p>箭头与文字由同一份数据生成（{@link #arrows} 与 {@link #panel} 共用
 * {@link #primaryMove}），所以红箭头指向的永远是文字里写的那一步。
 */
public final class PickText {

    /** 结果面板所处的状态。 */
    public enum State {
        /** 搜索进行中。 */
        PROGRESS,
        /** 已收到结束行。 */
        FINISHED,
        /** 用户点了停止，没有结束行。 */
        STOPPED
    }

    /** 棋盘坐标文字提供者：默认实现与 {@code BoardView} 的坐标标注一致。 */
    public interface Labeler {
        String label(int row, int col);
    }

    /** 与 {@code BoardView.coordinateLabel} 一致的坐标文字（按棋种绑定）。 */
    public static Labeler boardLabels(BoardKind kind) {
        return (row, col) -> boardLabel(kind, row, col);
    }

    /** 一条箭头：{@code primary} 为真表示它就是文字里的首选/最终着法。 */
    public static final class ArrowMove {
        private final int index;
        private final String move;
        private final boolean primary;

        ArrowMove(int index, String move, boolean primary) {
            this.index = index;
            this.move = move;
            this.primary = primary;
        }

        /** 候选序号（1 起）。 */
        public int index() {
            return index;
        }

        /** 引擎原始着法文本。 */
        public String move() {
            return move;
        }

        /** 是否为首选/最终着法（界面用红色）。 */
        public boolean primary() {
            return primary;
        }
    }

    private PickText() {
    }

    /** 五子棋 {@code A1..O15}（列字母 + 行号 1 起）；象棋 {@code (行,列)}（列 1 起、行 0 起）。 */
    public static String boardLabel(BoardKind kind, int row, int col) {
        if (kind == BoardKind.GOMOKU) {
            return String.valueOf((char) ('A' + col)) + (row + 1);
        }
        return "(" + row + "," + (col + 1) + ")";
    }

    /**
     * 引擎着法 → 棋盘坐标文字（附引擎原文，便于核对）。
     *
     * @return 无法对应到当前棋盘时返回「原文 +（引擎坐标无法对应到当前棋盘）」，绝不猜测落点
     */
    public static String moveText(BoardKind kind, String raw, int rows, int cols, Labeler labeler) {
        if (raw == null || raw.trim().isEmpty()) {
            return "—";
        }
        String trimmed = raw.trim();
        int[] seg = parse(kind, trimmed, rows, cols);
        if (seg == null) {
            return trimmed + "（引擎坐标无法对应到当前棋盘）";
        }
        Labeler labels = labeler == null ? boardLabels(kind) : labeler;
        if (kind == BoardKind.GOMOKU) {
            return labels.label(seg[2], seg[3]) + "（引擎 " + trimmed + "）";
        }
        return labels.label(seg[0], seg[1]) + "→" + labels.label(seg[2], seg[3])
                + "（引擎 " + trimmed + "）";
    }

    /**
     * 引擎着法 → {@code {fromRow, fromCol, toRow, toCol}}。
     *
     * <p>五子棋协议只给落点，没有起点；用相邻点当箭头尾，否则 {@code BoardView} 会按长度 0 跳过。
     *
     * @return 不是合法着法或超出棋盘时返回 {@code null}
     */
    public static int[] parse(BoardKind kind, String move, int rows, int cols) {
        if (move == null) {
            return null;
        }
        String trimmed = move.trim();
        if (kind == BoardKind.XIANGQI) {
            if (trimmed.length() != 4) {
                return null;
            }
            int fromCol = trimmed.charAt(0) - 'a';
            int fromRow = 9 - (trimmed.charAt(1) - '0');
            int toCol = trimmed.charAt(2) - 'a';
            int toRow = 9 - (trimmed.charAt(3) - '0');
            if (fromRow < 0 || toRow < 0 || fromCol < 0 || toCol < 0
                    || fromRow >= rows || toRow >= rows
                    || fromCol >= cols || toCol >= cols) {
                return null;
            }
            return new int[]{fromRow, fromCol, toRow, toCol};
        }
        String[] parts = trimmed.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            int toCol = Integer.parseInt(parts[0].trim());
            int toRow = Integer.parseInt(parts[1].trim());
            if (toRow < 0 || toRow >= rows || toCol < 0 || toCol >= cols) {
                return null;
            }
            int fromCol = toCol > 0 ? toCol - 1 : toCol + 1;
            return new int[]{toRow, fromCol, toRow, toCol};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 面板头行要说的那一步：结束阶段以最终着法为准，否则取候选 1 的首选。 */
    public static String primaryMove(SearchPick pick, State state) {
        if (state == State.FINISHED) {
            if (pick.finalWasNoLegalMove()) {
                // 「无合法着法」不是一步棋：没有主角，也不该有红箭头
                return null;
            }
            return pick.hasFinalMove() ? pick.finalMove() : pick.firstMove();
        }
        return pick.firstMove();
    }

    /**
     * 箭头列表：第一条永远是面板头行写着的那一步（{@code primary}），其余候选按序号跟在后面；
     * 没有首选时一个红箭头都不画，候选 2 起只能以灰箭头出现。
     *
     * <p>坐标对不上当前棋盘的着法不画（文字里会写明「无法对应到当前棋盘」），
     * 这样箭头和文字不会一个画了一个没画。
     */
    public static List<ArrowMove> arrows(SearchPick pick, State state,
                                         BoardKind kind, int rows, int cols) {
        if (pick.finalWasNoLegalMove()) return Collections.emptyList();
        List<ArrowMove> out = new ArrayList<>();
        String primary = primaryMove(pick, state);
        int[] primarySeg = primary == null ? null : parse(kind, primary, rows, cols);
        if (primarySeg != null) {
            out.add(new ArrowMove(1, primary, true));
        }
        for (Integer index : pick.indices()) {
            if (index == 1 && primarySeg != null) {
                continue;
            }
            String move = pick.moveOf(index);
            if (move == null) {
                continue;
            }
            int[] seg = parse(kind, move, rows, cols);
            if (seg == null) {
                continue;
            }
            // 最终着法恰好是此前某个候选（例如候选 2）时，同一坐标不能再画一条灰箭头：
            // 后画的会压住红色的首选，看起来像首选丢了。
            if (primarySeg != null && sameArrowTarget(kind, seg, primarySeg)) {
                continue;
            }
            out.add(new ArrowMove(index, move, false));
        }
        return Collections.unmodifiableList(out);
    }

    /** 两条箭头是否落在同一起终点（五子棋没有起点，只比落点）。 */
    private static boolean sameArrowTarget(BoardKind kind, int[] a, int[] b) {
        if (a[2] != b[2] || a[3] != b[3]) {
            return false;
        }
        return kind == BoardKind.GOMOKU || (a[0] == b[0] && a[1] == b[1]);
    }

    /**
     * 结果面板标题：收起时只看到这一行，所以首选/最终与深度必须在这里。
     *
     * <p>标题只放人话（坐标 + 深度/状态），引擎原文、PV、来源标记这类协议细节留在正文，
     * 否则在小屏上会被截断成半句话。
     */
    public static String title(SearchPick pick, BoardKind kind, int rows, int cols,
                               State state, Labeler labeler) {
        String primary = primaryMove(pick, state);
        if (state == State.PROGRESS) {
            if (primary == null) {
                return pick.isEmpty() ? "分析中 ｜ 尚无结果" : "分析中 ｜ 暂无首选";
            }
            return "首选 " + shortMove(kind, primary, rows, cols, labeler)
                    + " ｜ 深度 " + depthText(pick.firstDepth(), pick.firstSelDepth());
        }
        if (state == State.STOPPED) {
            if (pick.hasFinalMove()) {
                return "已停止 ｜ 已收到最终着法 "
                        + shortMove(kind, pick.finalMove(), rows, cols, labeler);
            }
            if (primary == null) {
                return "已停止 ｜ 尚无首选";
            }
            return "已停止 ｜ 此前首选 " + shortMove(kind, primary, rows, cols, labeler);
        }
        if (pick.finalWasNoLegalMove()) {
            return "最终 ｜ 无合法着法";
        }
        if (primary == null) {
            return "分析结束 ｜ 无最终着法";
        }
        if (!pick.finalHasPv()) {
            // 没有 PV 可比对：标题只报着法，深度/分值的取舍留给正文说明
            return "最终 " + shortMove(kind, primary, rows, cols, labeler);
        }
        if (pick.finalMatchesPvFirst()) {
            return "最终 " + shortMove(kind, primary, rows, cols, labeler)
                    + " ｜ 深度 " + depthText(pick.finalDepth(), pick.finalSelDepth());
        }
        return "最终 " + shortMove(kind, primary, rows, cols, labeler) + " ｜ 与前 PV 不同";
    }

    /** 只有棋盘坐标的短写法（不带引擎原文），用于标题等窄处。 */
    public static String shortMove(BoardKind kind, String raw, int rows, int cols,
                                   Labeler labeler) {
        if (raw == null || raw.trim().isEmpty()) {
            return "—";
        }
        int[] seg = parse(kind, raw, rows, cols);
        if (seg == null) {
            return raw.trim();
        }
        Labeler labels = labeler == null ? boardLabels(kind) : labeler;
        if (kind == BoardKind.GOMOKU) {
            return labels.label(seg[2], seg[3]);
        }
        return labels.label(seg[0], seg[1]) + "→" + labels.label(seg[2], seg[3]);
    }

    /** 结果面板正文：头行 + 候选明细 + 量纲说明。 */
    public static String panel(SearchPick pick, BoardKind kind, int rows, int cols,
                               State state, Labeler labeler) {
        StringBuilder sb = new StringBuilder(head(pick, kind, rows, cols, state, labeler));
        if (!pick.isEmpty() && !pick.finalWasNoLegalMove()) {
            for (Integer index : pick.indices()) {
                if (index == 1) {
                    continue;
                }
                sb.append('\n').append(candidateLine(pick, index, kind, rows, cols, labeler, false));
            }
        }
        return sb.toString();
    }

    // —— 内部：头行 ——

    private static String head(SearchPick pick, BoardKind kind, int rows, int cols,
                               State state, Labeler labeler) {
        switch (state) {
            case FINISHED:
                return finishedHead(pick, kind, rows, cols, labeler);
            case STOPPED:
                return stoppedHead(pick, kind, rows, cols, labeler);
            default:
                return progressHead(pick, kind, rows, cols, labeler);
        }
    }

    private static String progressHead(SearchPick pick, BoardKind kind, int rows, int cols,
                                       Labeler labeler) {
        String first = pick.firstMove();
        if (first != null) {
            if (parse(kind, first, rows, cols) == null) {
                return "这步下不到棋盘上";
            }
            StringBuilder sb = new StringBuilder("建议走 ")
                    .append(shortMove(kind, first, rows, cols, labeler));
            EngineResult firstResult = pick.candidate(1);
            if (firstResult != null && firstResult.hasWinRate()) {
                sb.append(" ｜ ").append(sideWinRate(firstResult));
            }
            return sb.toString();
        }
        if (pick.isEmpty()) {
            return "正在想";
        }
        return "正在想";
    }

    private static String stoppedHead(SearchPick pick, BoardKind kind, int rows, int cols,
                                      Labeler labeler) {
        StringBuilder sb = new StringBuilder("已停止（结果可能不完整）");
        if (pick.hasFinalMove()) {
            return sb.append(" ｜ 已收到最终着法 ")
                    .append(moveText(kind, pick.finalMove(), rows, cols, labeler))
                    .toString();
        }
        String first = pick.firstMove();
        if (first != null) {
            sb.append(" ｜ 停止前首选 ").append(moveText(kind, first, rows, cols, labeler))
                    .append(" ｜ 已搜深度 ").append(depthText(pick.firstDepth(), pick.firstSelDepth()));
        } else {
            sb.append(" ｜ 还没有首选");
        }
        return sb.toString();
    }

    private static String finishedHead(SearchPick pick, BoardKind kind, int rows, int cols,
                                       Labeler labeler) {
        if (pick.finalWasNoLegalMove()) {
            // 引擎说这个局面没有合法着法：这不是坐标，也不带任何深度/评分
            StringBuilder sb = new StringBuilder("最终：引擎没有给出合法着法（结束行为 ")
                    .append(pick.finalRawMove() == null ? "空" : pick.finalRawMove()).append("）");
            if (pick.finalIsBare()) {
                sb.append("，也没有深度、分值与 PV");
            }
            return sb.toString();
        }
        if (!pick.hasFinalMove()) {
            String first = pick.firstMove();
            StringBuilder sb = new StringBuilder("未收到最终着法（引擎没有给出可用的结束行）");
            if (first != null) {
                sb.append(" ｜ 停止前首选 ").append(moveText(kind, first, rows, cols, labeler))
                        .append(" ｜ 已搜深度 ").append(depthText(pick.firstDepth(), pick.firstSelDepth()));
            }
            return sb.toString();
        }
        String finalText = "最终 " + moveText(kind, pick.finalMove(), rows, cols, labeler);
        if (!pick.finalHasPv()) {
            // 没有任何 PV 可比对：不把任何深度/分值贴到这个着法上
            return finalText + (pick.finalIsBare()
                    ? " ｜ 引擎只给了裸坐标，没有深度、分值与 PV"
                    : " ｜ 本轮没有附带 PV，深度与分值无法核对该着法，故不显示");
        }
        if (pick.finalMatchesPvFirst()) {
            EngineResult firstResult = pick.candidate(1);
            if (firstResult != null && firstResult.hasWinRate() && firstResult.winRateSide() != null) {
                return "建议走 " + shortMove(kind, pick.finalMove(), rows, cols, labeler)
                        + " ｜ " + sideWinRate(firstResult);
            }
            StringBuilder sb = new StringBuilder(finalText)
                    .append(" ｜ 深度 ").append(depthText(pick.finalDepth(), pick.finalSelDepth()));
            if (pick.finalScoreText() != null && !"—".equals(pick.finalScoreText())) {
                sb.append(" ｜ 分值 ").append(pick.finalScoreText());
            }
            if (firstResult != null && firstResult.hasWinRate()) {
                sb.append(" ｜ ").append(sideWinRate(firstResult));
            }
            if (pick.finalIsBare()) {
                sb.append(" ｜ 结束行只给裸坐标，数字取自此前同一着法的候选 1 上报");
            }
            return sb.toString();
        }
        // 最终着法与此前 PV 首着不同：上一次 PV 的深度/评分描述的是另一步，不能贴到它身上
        StringBuilder sb = new StringBuilder(finalText)
                .append(" ｜ 来源 ").append(pick.finalIsBare() ? "结束行裸坐标" : "bestmove")
                .append(" ｜ 与此前 PV 首着 ")
                .append(moveText(kind, pick.firstPvMove(), rows, cols, labeler))
                .append(" 不同：上一次 PV 的深度 ")
                .append(depthText(pick.finalDepth(), pick.finalSelDepth()))
                .append(" 与分值 ").append(pick.finalScoreText())
                .append(" 不适用于这个着法");
        return sb.toString();
    }

    /** 快览只列实际候选，最终着法与旧 PV 不符时不套用旧胜率。 */
    public static String reviewRows(SearchPick pick, int rows, int cols, Labeler labels) {
        return reviewRows(pick, rows, cols, labels, 3);
    }

    public static String preview(SearchPick pick, int rows, int cols, Labeler labels) {
        return reviewRows(pick, rows, cols, labels, 1);
    }

    private static String reviewRows(SearchPick pick, int rows, int cols, Labeler labels, int limit) {
        List<String> lines = new ArrayList<>(limit);
        if (pick.finalWasNoLegalMove()) return "";
        for (int rank : pick.indices()) {
            if (lines.size() == limit) break;
            EngineResult result = pick.candidate(rank);
            if (rank == 1 && pick.hasFinalMove() && !pick.finalMatchesPvFirst()) continue;
            if (result == null || result.principalVariation().isEmpty()) continue;
            StringBuilder line = new StringBuilder().append(rank).append(' ');
            int count = 0;
            for (String move : result.principalVariation()) {
                if (++count > 4 || parse(BoardKind.GOMOKU, move, rows, cols) == null) break;
                line.append("  ").append(shortMove(BoardKind.GOMOKU, move, rows, cols, labels));
            }
            if (line.length() == String.valueOf(rank).length() + 1) continue;
            if (result.hasWinRate()) {
                String side = result.winRateSide() == null ? "行棋方" : result.winRateSide() == Piece.Kind.BLACK ? "黑" : "白";
                line.append(String.format(java.util.Locale.CHINA, "    %s %.1f%%", side, result.winRate() * 100));
            }
            lines.add(line.toString());
        }
        return String.join("\n", lines);
    }

    // —— 内部：候选明细 ——

    private static String candidateLine(SearchPick pick, int index, BoardKind kind,
                                        int rows, int cols, Labeler labeler, boolean oldPv) {
        EngineResult r = pick.candidate(index);
        String move = pick.moveOf(index);
        StringBuilder sb = new StringBuilder("候选 ").append(index);
        if (oldPv) {
            sb.append("（上一次 PV，非最终着法）");
        } else if (index == 1) {
            sb.append("（首选）");
        }
        sb.append("：");
        if (r == null) {
            sb.append("只有裸坐标 ").append(moveText(kind, move, rows, cols, labeler))
                    .append("（无深度、分值、PV）");
            return sb.toString();
        }
        sb.append("深度 ").append(depthText(r.depth(), r.selDepth()));
        sb.append(" ｜ 分值 ").append(r.scoreText());
        if (r.hasWinRate()) {
            sb.append(" ｜ ").append(sideWinRate(r));
        }
        if (r.nodes() != EngineResult.UNKNOWN) {
            sb.append(" ｜ 节点 ").append(r.nodes());
        }
        if (r.timeMillis() != EngineResult.UNKNOWN) {
            sb.append(" ｜ ").append(r.timeMillis()).append(" ms");
        }
        if (move != null) {
            sb.append(" ｜ 着法 ").append(moveText(kind, move, rows, cols, labeler));
        }
        if (!r.principalVariation().isEmpty()) {
            sb.append("\n    PV：").append(String.join(" ", r.principalVariation()));
        }
        return sb.toString();
    }

    /** 执色尚未选定时只看盘面，不把某一方的下一步提示成用户现在可下的一步。 */
    public static String swap2ColorEstimate(SearchPick pick, State state) {
        EngineResult first = pick.candidate(1);
        if (first != null && first.hasWinRate() && first.winRateSide() != null
                && !first.balancedMove() && (!pick.hasFinalMove() || pick.finalMatchesPvFirst())
                && !pick.finalWasNoLegalMove()) {
            return sideWinRate(first);
        }
        return state == State.PROGRESS ? "正在分析" : "暂无胜率";
    }

    /** 按本轮的黑白视角显示；均衡建议不能冒充当前盘面的强手估值。 */
    private static String sideWinRate(EngineResult result) {
        double side = result.winRate();
        Piece.Kind color = result.winRateSide();
        if (color == null) {
            return String.format(java.util.Locale.CHINA,
                    "当前行棋方 %.1f%% ｜ 对方 %.1f%%", side * 100.0, (1.0 - side) * 100.0);
        }
        double black = color == Piece.Kind.BLACK ? side : 1.0 - side;
        return String.format(java.util.Locale.CHINA, "%s黑方 %.1f%% ｜ 白方 %.1f%%",
                result.balancedMove() ? "推荐落子后：" : "", black * 100.0, (1.0 - black) * 100.0);
    }

    /** 深度写法：{@code 18/24}；引擎没报就是「—」。 */
    static String depthText(int depth, int selDepth) {
        String d = depth == EngineResult.UNKNOWN ? "—" : String.valueOf(depth);
        if (selDepth != EngineResult.UNKNOWN) {
            return d + "/" + selDepth;
        }
        return d;
    }
}