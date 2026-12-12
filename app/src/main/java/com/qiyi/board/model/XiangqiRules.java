package com.qiyi.board.model;

/**
 * 象棋走子校验，不修改棋盘、行棋方或撤销记录。
 *
 * <p>采用 {@link XiangqiBoard#setupInitialPosition()} 的标准开局坐标：黑方在 0–4 行，
 * 九宫为 0–2 行、3–5 列，向行号增加方向前进；红方在 5–9 行，
 * 九宫为 7–9 行、3–5 列，向行号减小方向前进。
 * 本类只验证走子，不负责轮次、胜负或重复局面判定。
 */
public final class XiangqiRules {

    private XiangqiRules() {
    }

    public static boolean isValidMove(XiangqiBoard board, int fromRow, int fromCol,
                                      int toRow, int toCol) {
        if (board == null || !inBounds(fromRow, fromCol) || !inBounds(toRow, toCol)
                || (fromRow == toRow && fromCol == toCol)) {
            return false;
        }
        Piece moving = board.get(fromRow, fromCol);
        Piece target = board.get(toRow, toCol);
        if (moving == null || (target != null && target.kind() == moving.kind())) {
            return false;
        }
        Piece[][] position = new Piece[10][9];
        for (int row = 0; row < 10; row++) {
            for (int col = 0; col < 9; col++) {
                position[row][col] = board.get(row, col);
            }
        }
        if (!canMove(position, moving, fromRow, fromCol, toRow, toCol)) {
            return false;
        }
        position[fromRow][fromCol] = null;
        position[toRow][toCol] = moving;
        return isGeneralSafe(position, moving.kind());
    }

    /**
     * 该方是否正被将军（含将帅照面）。{@code board} 为 {@code null} 或该方将帅不在盘上时返回
     * {@code false}：空局面与「将被吃掉」这类不完整局面按「不提示」处理。
     *
     * <p>只判定当前局面，不修改 {@code board}，也不检查是否有合法着法可解。
     */
    public static boolean isInCheck(XiangqiBoard board, Piece.Kind side) {
        if (board == null || side == null) {
            return false;
        }
        return isInCheck(toPosition(board), side);
    }

    /**
     * 棋子网格版本的将军判定。供提示层在临时数组上判定，也可以在测试里直接构造局面，
     * 不必真去改棋盘。
     */
    public static boolean isInCheck(Piece[][] position, Piece.Kind side) {
        return position != null && !isGeneralSafe(position, side);
    }

    /**
     * 该点是否正被某一方以一步<b>合法</b>吃子着攻击。
     *
     * <p>「合法」指这一步走完自家将帅仍然安全 —— 被钉住的子不能算回吃者
     * （它一动就送将），因此「钉住的保护不算保护」。
     *
     * <p>不处理将帅的「飞吃」：将只能吃对方将帅，不能隔着空格吃普通子。
     * 普通子的攻击一律交给 {@link #canMove}，行棋合法性交给 {@link #isGeneralSafe}。
     *
     * <p>只读 {@code position}，不修改任何盘面状态。
     */
    public static boolean isSquareAttackedLegally(Piece[][] position, int row, int col) {
        if (position == null || !inBounds(row, col) || position[row][col] == null) {
            return false;
        }
        // 用一份临时网格做「走一步看看合不合法」的模拟，绝不改写调用方传进来的数组。
        Piece[][] scratch = new Piece[position.length][];
        for (int i = 0; i < position.length; i++) {
            scratch[i] = position[i].clone();
        }
        Piece target = position[row][col];
        for (int r = 0; r < position.length; r++) {
            for (int c = 0; c < position[r].length; c++) {
                Piece enemy = position[r][c];
                if (enemy == null || (r == row && c == col)) {
                    continue;
                }
                // 一律先跳过同方：己方子不能吃己方子。
                if (enemy.kind() == target.kind()) {
                    continue;
                }
                if (!canMove(position, enemy, r, c, row, col)) {
                    continue;
                }
                // 模拟这一步：起点清空、终点被攻击者占据（目标子被吃）。
                scratch[r][c] = null;
                scratch[row][col] = enemy;
                boolean legal = isGeneralSafe(scratch, enemy.kind());
                scratch[r][c] = enemy;
                scratch[row][col] = target;
                if (legal) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 把棋盘复制成纯网格，供模拟使用；不复制行棋方与撤销历史。 */
    static Piece[][] toPosition(Board board) {
        Piece[][] position = new Piece[board.rows()][board.cols()];
        for (int row = 0; row < board.rows(); row++) {
            for (int col = 0; col < board.cols(); col++) {
                position[row][col] = board.get(row, col);
            }
        }
        return position;
    }

    private static boolean inBounds(int row, int col) {
        return row >= 0 && row < 10 && col >= 0 && col < 9;
    }

    private static boolean inPalace(Piece.Kind side, int row, int col) {
        return col >= 3 && col <= 5
                && (side == Piece.Kind.BLACK ? row >= 0 && row <= 2 : row >= 7 && row <= 9);
    }

    private static boolean onOwnSide(Piece.Kind side, int row) {
        return side == Piece.Kind.BLACK ? row <= 4 : row >= 5;
    }

    /** 棋子走法几何判定，不考虑走完之后的将军；提示层与 isValidMove 共用同一套几何。 */
    static boolean canMove(Piece[][] position, Piece piece, int fromRow,
                           int fromCol, int toRow, int toCol) {
        int dr = toRow - fromRow;
        int dc = toCol - fromCol;
        int ar = Math.abs(dr);
        int ac = Math.abs(dc);
        switch (piece.type()) {
            case CHARIOT:
                return (dr == 0 || dc == 0)
                        && blockers(position, fromRow, fromCol, toRow, toCol) == 0;
            case CANNON:
                return (dr == 0 || dc == 0)
                        && blockers(position, fromRow, fromCol, toRow, toCol)
                        == (position[toRow][toCol] == null ? 0 : 1);
            case HORSE:
                if (ar == 2 && ac == 1) {
                    return position[fromRow + dr / 2][fromCol] == null;
                }
                return ar == 1 && ac == 2
                        && position[fromRow][fromCol + dc / 2] == null;
            case ELEPHANT:
                return ar == 2 && ac == 2
                        && onOwnSide(piece.kind(), fromRow) && onOwnSide(piece.kind(), toRow)
                        && position[fromRow + dr / 2][fromCol + dc / 2] == null;
            case ADVISOR:
                return ar == 1 && ac == 1
                        && inPalace(piece.kind(), fromRow, fromCol)
                        && inPalace(piece.kind(), toRow, toCol);
            case GENERAL:
                return ar + ac == 1
                        && inPalace(piece.kind(), fromRow, fromCol)
                        && inPalace(piece.kind(), toRow, toCol);
            case SOLDIER:
                int forward = piece.kind() == Piece.Kind.BLACK ? 1 : -1;
                return (dr == forward && dc == 0)
                        || (!onOwnSide(piece.kind(), fromRow) && dr == 0 && ac == 1);
            default:
                return false;
        }
    }

    /** 仅用于同列或同行，且起终点不同的路径；不计起终点。 */
    private static int blockers(Piece[][] position, int fromRow, int fromCol,
                                int toRow, int toCol) {
        // 起终点相同会让下面的循环永远走不到终点并越界：这种调用没有「中间子」，
        // 直接返回 0（两个将帅恰好在同一格时即为此情形）。
        if (fromRow == toRow && fromCol == toCol) {
            return 0;
        }
        int rowStep = Integer.signum(toRow - fromRow);
        int colStep = Integer.signum(toCol - fromCol);
        int count = 0;
        for (int row = fromRow + rowStep, col = fromCol + colStep;
             row != toRow || col != toCol; row += rowStep, col += colStep) {
            if (position[row][col] != null) {
                count++;
            }
        }
        return count;
    }

    /** 以走子后的局面检查照面与自陷将军；摆棋空盘允许没有己方将帅。 */
    static boolean isGeneralSafe(Piece[][] position, Piece.Kind side) {
        for (int row = 0; row < 10; row++) {
            for (int col = 0; col < 9; col++) {
                Piece general = position[row][col];
                if (general == null || general.kind() != side
                        || general.type() != Piece.XiangqiType.GENERAL) {
                    continue;
                }
                for (int enemyRow = 0; enemyRow < 10; enemyRow++) {
                    for (int enemyCol = 0; enemyCol < 9; enemyCol++) {
                        Piece enemy = position[enemyRow][enemyCol];
                        if (enemy == null || enemy.kind() == side) {
                            continue;
                        }
                        if (enemy.type() == Piece.XiangqiType.GENERAL && enemyCol == col
                                && blockers(position, enemyRow, enemyCol, row, col) == 0) {
                            return false;
                        }
                        if (canMove(position, enemy, enemyRow, enemyCol, row, col)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }
}
