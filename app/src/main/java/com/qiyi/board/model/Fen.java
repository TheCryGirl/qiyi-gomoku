package com.qiyi.board.model;

/**
 * 象棋 FEN 编解码。格式与 UCI 象棋引擎（含 Pikafish）一致：
 *
 * <pre>
 * &lt;棋盘 10 段，以 / 分隔，自上而下（黑方底线在前）&gt; &lt;行棋方 w|b&gt;
 *   [&lt;易位/权利用，象棋恒为 -&gt;] [&lt;过路兵目标格，恒为 -&gt;] [&lt;半回合计数&gt;] [&lt;回合数&gt;]
 * </pre>
 *
 * <p>棋子字符：红方大写 {@code K A B N R C P}，黑方小写 {@code k a b n r c p}。
 * 每段内数字 1..9 表示连续空格数。行棋方 {@code w} = 红方、{@code b} = 黑方。
 *
 * <p>本类只做编解码与格式校验，不判断局面是否合法（如是否被将军），
 * 也不实现走棋规则。
 */
public final class Fen {

    /** 单段最大宽度（10 个字符）加分隔符，用于给出定位清晰的行列错误信息。 */
    private static final int SEGMENT_COUNT = GameRules.XIANGQI_ROWS;

    private Fen() {
    }

    /** 把盘面编码为 FEN。空盘会得到 10 段 {@code 9}。 */
    public static String encode(XiangqiBoard board) {
        StringBuilder sb = new StringBuilder();
        for (int row = 0; row < board.rows(); row++) {
            if (row > 0) {
                sb.append('/');
            }
            int empty = 0;
            for (int col = 0; col < board.cols(); col++) {
                Piece p = board.get(row, col);
                if (p == null) {
                    empty++;
                    continue;
                }
                if (empty > 0) {
                    sb.append(empty);
                    empty = 0;
                }
                char c = p.fenChar();
                if (c == '0') {
                    throw new IllegalStateException(
                            "第 " + row + " 行第 " + col + " 列的棋子无法编码为 FEN：" + p);
                }
                sb.append(c);
            }
            if (empty > 0) {
                sb.append(empty);
            }
        }
        sb.append(board.sideToMove() == Piece.Kind.BLACK ? " b " : " w ");
        sb.append("- - 0 1");
        return sb.toString();
    }

    /**
     * 解析 FEN 并写入 {@code board}（会整体替换局面，可通过一次撤销还原）。
     *
     * @throws FenFormatException 格式非法时抛出，消息中标明出错位置
     */
    public static void decodeInto(String fen, XiangqiBoard board) {        if (fen == null) {
            throw new FenFormatException("FEN 为空");
        }
        String text = fen.trim();
        if (text.isEmpty()) {
            throw new FenFormatException("FEN 为空");
        }
        String[] fields = text.split("\\s+");
        String placement = fields[0];
        String[] segments = placement.split("/", -1);
        if (segments.length != SEGMENT_COUNT) {
            throw new FenFormatException(
                    "棋盘应有 " + SEGMENT_COUNT + " 段（以 / 分隔），实际 " + segments.length + " 段");
        }

        final Piece[][] parsed = new Piece[GameRules.XIANGQI_ROWS][GameRules.XIANGQI_COLS];
        for (int row = 0; row < SEGMENT_COUNT; row++) {
            String seg = segments[row];
            int col = 0;
            for (int i = 0; i < seg.length(); i++) {
                char c = seg.charAt(i);
                if (c >= '1' && c <= '9') {
                    col += c - '0';
                    if (col > GameRules.XIANGQI_COLS) {
                        throw new FenFormatException("第 " + (row + 1) + " 段空格数超出 9 列："
                                + "位置 " + (i + 1) + " 的 '" + c + "'");
                    }
                    continue;
                }
                Piece p = pieceOf(c);
                if (p == null) {
                    throw new FenFormatException("第 " + (row + 1) + " 段第 " + (i + 1)
                            + " 个字符无法识别：'" + c + "'");
                }
                if (col >= GameRules.XIANGQI_COLS) {
                    throw new FenFormatException("第 " + (row + 1) + " 段棋子过多，超出 "
                            + GameRules.XIANGQI_COLS + " 列");
                }
                parsed[row][col] = p;
                col++;
            }
            if (col != GameRules.XIANGQI_COLS) {
                throw new FenFormatException("第 " + (row + 1) + " 段合计 " + col
                        + " 列，应为 " + GameRules.XIANGQI_COLS + " 列");
            }        }

        final Piece.Kind side;
        if (fields.length < 2) {
            side = Piece.Kind.RED;
        } else {
            String s = fields[1];
            if ("w".equalsIgnoreCase(s) || "r".equalsIgnoreCase(s)) {
                side = Piece.Kind.RED;
            } else if ("b".equalsIgnoreCase(s)) {
                side = Piece.Kind.BLACK;
            } else {
                throw new FenFormatException("行棋方字段无法识别：" + s + "（应为 w 或 b）");
            }
        }

        board.replacePosition(parsed, side);
    }

    /** 标准开局 FEN。 */
    public static String initialFen() {
        XiangqiBoard board = new XiangqiBoard();
        board.reset();
        return encode(board);
    }

    private static Piece pieceOf(char c) {
        boolean red = Character.isUpperCase(c);
        Piece.XiangqiType type;
        switch (Character.toLowerCase(c)) {
            case 'k':
                type = Piece.XiangqiType.GENERAL;
                break;
            case 'a':
                type = Piece.XiangqiType.ADVISOR;
                break;
            case 'b':
                type = Piece.XiangqiType.ELEPHANT;
                break;
            case 'n':
                type = Piece.XiangqiType.HORSE;
                break;
            case 'r':
                type = Piece.XiangqiType.CHARIOT;
                break;
            case 'c':
                type = Piece.XiangqiType.CANNON;
                break;
            case 'p':
                type = Piece.XiangqiType.SOLDIER;
                break;
            default:
                return null;
        }
        return Piece.of(red ? Piece.Kind.RED : Piece.Kind.BLACK, type);
    }

    /** FEN 格式错误。 */
    public static final class FenFormatException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public FenFormatException(String message) {
            super(message);
        }
    }
}
