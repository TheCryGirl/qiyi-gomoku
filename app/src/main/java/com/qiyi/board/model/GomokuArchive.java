package com.qiyi.board.model;

import java.util.List;

/** 静态棋盘保持旧格式，另存可核实的操作记录。 */
public final class GomokuArchive {
    private GomokuArchive() {}

    public static String encode(GomokuBoard board) {
        StringBuilder out = new StringBuilder(board.rows() * board.cols() + 2);
        for (int r = 0; r < board.rows(); r++) {
            for (int c = 0; c < board.cols(); c++) {
                Piece p = board.get(r, c);
                out.append(p == null ? '.' : p.kind() == Piece.Kind.BLACK ? 'b' : 'w');
            }
        }
        return out.append('|').append(board.sideToMove() == Piece.Kind.BLACK ? 'b' : 'w').toString();
    }

    public static boolean restore(GomokuBoard board, String text) {
        int size = board.rows() * board.cols();
        if (text == null || (text.length() != size && text.length() != size + 2)) return false;
        boolean legacy = text.length() == size;
        if (!legacy && !text.endsWith("|b") && !text.endsWith("|w")) return false;
        for (int i = 0; i < size; i++) {
            if (".bw".indexOf(text.charAt(i)) < 0) return false;
        }
        board.reset();
        for (int i = 0; i < size; i++) {
            char cell = text.charAt(i);
            if (cell == '.') continue;
            Piece.Kind kind = cell == 'b' ? Piece.Kind.BLACK : Piece.Kind.WHITE;
            board.set(i / board.cols(), i % board.cols(), Piece.of(kind, Piece.XiangqiType.NONE));
        }
        board.setSideToMove(legacy || text.endsWith("|b") ? Piece.Kind.BLACK : Piece.Kind.WHITE);
        board.clearHistory();
        return true;
    }

    /** 从当前盘面仅移除已记录的实战落子，保留旧静态底盘、摆棋和原来的行棋方。 */
    static String encodeHistory(GomokuBoard board, OpeningMode mode, String stage,
                                List<String> actions, List<Integer> moves) {
        if (actions.isEmpty()) return "";
        StringBuilder base = new StringBuilder(encode(board));
        if (!moves.isEmpty()) {
            base.setCharAt(base.length() - 1, base.charAt(moves.get(0)));
            for (int cell : moves) base.setCharAt(cell, '.');
        }
        return "1;" + mode.name() + ";" + base + ";" + stage + ";" + String.join(",", actions);
    }

    /**
     * 只在独立棋盘上重放。逐手通过当时的规则，再完整核对盘面、轮次和开局阶段（含候选点）。
     * 缺记录、记录异常或规则不再兼容时返回 null，调用方保留原本已经验证的静态棋盘。
     */
    public static OpeningFlow replayHistory(String text, OpeningMode mode, String cells, String stage) {
        if (text == null || text.isEmpty() || text.length() > 1536) return null;
        String[] parts = text.split(";", -1);
        if (parts.length != 5 || !"1".equals(parts[0]) || !mode.name().equals(parts[1])) return null;
        GomokuBoard board = new GomokuBoard();
        board.setRule(mode.isRenju() ? GomokuRule.RENJU : GomokuRule.FREESTYLE);
        if (!restore(board, parts[2])) return null;
        OpeningFlow flow = new OpeningFlow(board, mode);
        if (!flow.importState(parts[3])) return null;
        String[] actions = parts[4].split(",", -1);
        // 225 个落点外，最多还有十打的 10 个候选点和几次交换、决定。
        if (actions.length > board.rows() * board.cols() + 16) return null;
        GomokuPlacement placement = new GomokuPlacement(board);
        for (String action : actions) {
            if (!replayAction(action, flow, placement)) return null;
        }
        if (!encode(board).equals(cells) || !flow.exportState().equals(stage)) return null;
        return flow.exportHistory().equals(text) ? flow : null;
    }

    private static boolean replayAction(String action, OpeningFlow flow, GomokuPlacement placement) {
        boolean first = flow.phase() == OpeningFlow.Phase.FIRST_CHOOSE;
        switch (action) {
            case "black": return (first ? flow.chooseFirstBlack() : flow.chooseBlack()).ok();
            case "white": return (first ? flow.chooseFirstWhite() : flow.chooseWhite()).ok();
            case "add": return flow.chooseAddTwo().ok();
            case "swap": return flow.swap().ok();
            case "decline": return flow.declineSwap().ok();
            case "single": return flow.chooseSingleFifth().ok();
            case "ten": return flow.chooseTenFifth().ok();
        }
        if (action.length() == 2 && action.charAt(0) == 'd') {
            return flow.declareFifthCount(action.charAt(1) - '0').ok();
        }
        GomokuBoard board = flow.board();
        GomokuRule previous = board.rule();
        GomokuRule moveRule = previous;
        if (action.startsWith("f") || action.startsWith("r")) {
            if (flow.mode().hasOpening()) return false;
            moveRule = action.startsWith("r") ? GomokuRule.RENJU : GomokuRule.FREESTYLE;
            action = action.substring(1);
        }
        if (action.isEmpty() || action.length() > 3) return false;
        int cell = 0;
        for (int i = 0; i < action.length(); i++) {
            int digit = action.charAt(i) - '0';
            if (digit < 0 || digit > 9) return false;
            cell = cell * 10 + digit;
        }
        if (cell >= board.rows() * board.cols()) return false;
        int row = cell / board.cols(), col = cell % board.cols();
        if (flow.isOpening()) return flow.tap(row, col).ok();
        // 普通对局和 RIF 白四都走真实的两击确认路径，拒绝禁手、重复落点或终局续下。
        board.setRule(moveRule);
        try {
            placement.tap(row, col, null);
            return placement.tap(row, col, null).boardChanged();
        } finally {
            board.setRule(previous);
        }
    }
}
