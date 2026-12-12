package com.qiyi.board.model;

/** Static board codec. Validate every cell and the optional legacy turn before mutating. */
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
}
