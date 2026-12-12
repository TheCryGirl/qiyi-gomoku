package com.qiyi.board.model;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 连珠禁手裁判器。纯 Java，对齐连珠国际规则（RIF）及 Rapfi 引擎判定语义。
 *
 * <h2>判定规则与优先级</h2>
 * <ol>
 *   <li><b>成五优先</b>：若落子同时达成精确五连（任一方向连续 5 颗黑子），
 *       黑方立即获胜，绝不判为禁手（即便另向同时出现长连、双四或双三）。
 *       证据：RIF 9.2 条款与 Rapfi {@code pattern.cpp:407-408}。</li>
 *   <li><b>长连禁手</b>：若未成五，任一方向形成 6 颗及以上连续黑子，判长连禁手。</li>
 *   <li><b>双四禁手</b>：若未成五、未长连，落子同时形成两个或两个以上的「四」
 *       （按四子坐标集合去重，含同向同线双四、异向双四、活四与冲四）。
 *       普通的单个直活四两端有两个成五点，但属于同一个四子集合，不判双四。</li>
 *   <li><b>双三禁手与假三排除</b>：若未成五、未长连、未双四，落子同时形成两个或两个以上的
 *       「活三」（能一步形成活四的三）。
 *       RIF 规定：活三扩展成活四必须“WITHOUT AT THE SAME TIME ATTAINING FIVE”；
 *       若扩展点同手另向成五，或扩展点本身是黑方禁手点，
 *       则该扩展点不能使本线合法成活四，该三为假三，予以排除。</li>
 *   <li>白棋不受任何禁手限制，五连与长连均算胜。</li>
 * </ol>
 */
public final class RenjuReferee {

    private static final int BOARD_SIZE = 15;
    private static final int[][] DIRS = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};

    private RenjuReferee() {
    }

    /**
     * 检查黑棋在指定空点落子是否为禁手。
     */
    public static ForbiddenVerdict checkForbidden(GomokuBoard board, int row, int col) {
        if (board == null || row < 0 || row >= BOARD_SIZE || col < 0 || col >= BOARD_SIZE) {
            return ForbiddenVerdict.NONE;
        }
        if (!board.isEmpty(row, col)) {
            return ForbiddenVerdict.NONE;
        }
        int[][] grid = toGrid(board);
        return checkGridForbidden(grid, row, col, 0);
    }

    /** 一份盘面快照供所有试下共用；每次判定都会还原试下的棋子。 */
    static BitSet forbiddenPoints(GomokuBoard board) {
        int[][] grid = toGrid(board);
        BitSet points = new BitSet();
        for (int row = 0; row < BOARD_SIZE; row++) {
            for (int col = 0; col < BOARD_SIZE; col++) {
                if (grid[row][col] == 0 && checkGridForbidden(grid, row, col, 0).isForbidden()) {
                    points.set(row * BOARD_SIZE + col);
                }
            }
        }
        return points;
    }

    /** 将盘面转为 15×15 矩阵：0=空，1=黑，2=白。 */
    private static int[][] toGrid(GomokuBoard board) {
        int[][] grid = new int[BOARD_SIZE][BOARD_SIZE];
        for (int r = 0; r < BOARD_SIZE; r++) {
            for (int c = 0; c < BOARD_SIZE; c++) {
                Piece p = board.get(r, c);
                if (p == null) {
                    grid[r][c] = 0;
                } else if (p.kind() == Piece.Kind.BLACK) {
                    grid[r][c] = 1;
                } else {
                    grid[r][c] = 2;
                }
            }
        }
        return grid;
    }

    /**
     * 在矩阵上递归判定黑棋落子在 (row, col) 的禁手情况。
     * 每次递归放置一颗新黑子，空点数严格单调递减（至多 225 点），天然有限终止。
     */
    private static ForbiddenVerdict checkGridForbidden(int[][] grid, int row, int col, int depth) {
        // 假设黑棋落子
        grid[row][col] = 1;

        try {
            // 1. 成五优先：任一方向连续黑子恰为 5 则直接成五获胜，绝非禁手
            for (int[] d : DIRS) {
                if (countConsecutive(grid, row, col, d[0], d[1]) == 5) {
                    return ForbiddenVerdict.NONE;
                }
            }

            // 2. 长连禁手：任一方向连续黑子 >= 6
            for (int[] d : DIRS) {
                if (countConsecutive(grid, row, col, d[0], d[1]) >= 6) {
                    return ForbiddenVerdict.OVERLINE;
                }
            }

            // 3. 双四禁手：寻找所有包含 (row, col) 的不同「四」集合
            Set<String> distinctFours = findDistinctFours(grid, row, col);
            if (distinctFours.size() >= 2) {
                return ForbiddenVerdict.DOUBLE_FOUR;
            }

            // 4. 双三禁手（排除假三）
            Set<String> distinctThrees = findDistinctGenuineThrees(grid, row, col, depth);
            if (distinctThrees.size() >= 2) {
                return ForbiddenVerdict.DOUBLE_THREE;
            }

            return ForbiddenVerdict.NONE;
        } finally {
            grid[row][col] = 0; // 恢复盘面
        }
    }

    /**
     * 计算穿过 (row, col) 沿方向 (dr, dc) 的连续黑子数。
     */
    private static int countConsecutive(int[][] grid, int row, int col, int dr, int dc) {
        int count = 1;
        int r = row + dr;
        int c = col + dc;
        while (inside(r, c) && grid[r][c] == 1) {
            count++;
            r += dr;
            c += dc;
        }
        r = row - dr;
        c = col - dc;
        while (inside(r, c) && grid[r][c] == 1) {
            count++;
            r -= dr;
            c -= dc;
        }
        return count;
    }

    /**
     * 寻找所有穿过 (row, col) 的不同「四」集合。
     *
     * <p>一个「四」定义为：长度为 5 的窗口内恰有 4 颗黑子（含 (row, col)）与 1 个空点，
     * 且在该空点补子能形成「精确五连」（窗口两侧紧邻格均不为黑棋，避免长连）。
     * 以窗口内的 4 颗黑子坐标集合作为去重标识。
     */
    private static Set<String> findDistinctFours(int[][] grid, int row, int col) {
        Set<String> fours = new HashSet<>();

        for (int[] d : DIRS) {
            int dr = d[0];
            int dc = d[1];

            // (row, col) 在 5 格窗口内的相对位置可以是 0..4
            for (int offset = 0; offset < 5; offset++) {
                int startR = row - offset * dr;
                int startC = col - offset * dc;
                int endR = startR + 4 * dr;
                int endC = startC + 4 * dc;

                if (!inside(startR, startC) || !inside(endR, endC)) {
                    continue;
                }

                // 统计该 5 格窗口
                int blackCount = 0;
                int emptyCount = 0;
                int emptyR = -1;
                int emptyC = -1;
                List<Integer> stoneCoords = new ArrayList<>(4);

                for (int i = 0; i < 5; i++) {
                    int r = startR + i * dr;
                    int c = startC + i * dc;
                    int val = grid[r][c];
                    if (val == 1) {
                        blackCount++;
                        stoneCoords.add(r * BOARD_SIZE + c);
                    } else if (val == 0) {
                        emptyCount++;
                        emptyR = r;
                        emptyC = c;
                    }
                }

                if (blackCount == 4 && emptyCount == 1) {
                    // 检查在 empty 补子是否会变成长连（> 5）：
                    // 补在 empty 时，5 格窗口外的紧邻两端不能为黑
                    int beforeR = startR - dr;
                    int beforeC = startC - dc;
                    int afterR = endR + dr;
                    int afterC = endC + dc;
                    boolean overline = false;
                    if (inside(beforeR, beforeC) && grid[beforeR][beforeC] == 1) {
                        overline = true;
                    }
                    if (inside(afterR, afterC) && grid[afterR][afterC] == 1) {
                        overline = true;
                    }
                    if (!overline) {
                        // 该四合法，按 4 颗黑子坐标升序序列化为唯一键
                        Collections.sort(stoneCoords);
                        fours.add(stoneCoords.toString());
                    }
                }
            }
        }

        return fours;
    }

    /**
     * 寻找所有穿过 (row, col) 的不同「真实活三」集合（排除假三）。
     *
     * <p>一个「活三」对应一个能通过一步落子成为「活四（两端开放的连四）」的 3 颗黑子组合。
     * 「活四」在一条线上表现为 6 格窗口：[空, 黑, 黑, 黑, 黑, 空]，且两端外侧不延成长连。
     * 因此，候选活三是 6 格窗口：两端为空，中间 4 格中有 3 颗黑子与 1 个空点。
     * 中间的那个空点就是「能成活四的落子点」。
     *
     * <p>RIF 条款：成三要求落子点“without at the same time attaining five”。
     * 若扩展点在任一方向成五，或扩展点本身为禁手点，则该三为假三。
     */
    private static Set<String> findDistinctGenuineThrees(int[][] grid, int row, int col, int depth) {
        Set<String> threes = new HashSet<>();

        for (int[] d : DIRS) {
            int dr = d[0];
            int dc = d[1];

            // 6 格窗口：[0]端点空, [1..4]内层, [5]端点空
            // (row, col) 在内层的位置可以是 1..4
            for (int offset = 1; offset <= 4; offset++) {
                int startR = row - offset * dr; // 窗口下标 0 的坐标
                int startC = col - offset * dc;
                int endR = startR + 5 * dr;     // 窗口下标 5 的坐标
                int endC = startC + 5 * dc;

                if (!inside(startR, startC) || !inside(endR, endC)) {
                    continue;
                }

                // 两端必须为空
                if (grid[startR][startC] != 0 || grid[endR][endC] != 0) {
                    continue;
                }

                // 统计内层 4 格 [1..4]
                int blackCount = 0;
                int emptyCount = 0;
                int extendR = -1;
                int extendC = -1;
                List<Integer> stoneCoords = new ArrayList<>(3);

                for (int i = 1; i <= 4; i++) {
                    int r = startR + i * dr;
                    int c = startC + i * dc;
                    int val = grid[r][c];
                    if (val == 1) {
                        blackCount++;
                        stoneCoords.add(r * BOARD_SIZE + c);
                    } else if (val == 0) {
                        emptyCount++;
                        extendR = r;
                        extendC = c;
                    }
                }

                if (blackCount == 3 && emptyCount == 1) {
                    // 检查两端外侧是否会导致长连
                    int outerBeforeR = startR - dr;
                    int outerBeforeC = startC - dc;
                    int outerAfterR = endR + dr;
                    int outerAfterC = endC + dc;
                    if (inside(outerBeforeR, outerBeforeC) && grid[outerBeforeR][outerBeforeC] == 1) {
                        continue;
                    }
                    if (inside(outerAfterR, outerAfterC) && grid[outerAfterR][outerAfterC] == 1) {
                        continue;
                    }

                    // 假三检查 1：RIF 明确活四扩展不能同手成五（without at the same time attaining five）
                    grid[extendR][extendC] = 1;
                    boolean formsFive = false;
                    for (int[] d2 : DIRS) {
                        if (countConsecutive(grid, extendR, extendC, d2[0], d2[1]) == 5) {
                            formsFive = true;
                            break;
                        }
                    }
                    grid[extendR][extendC] = 0;
                    if (formsFive) {
                        continue;
                    }

                    // 假三检查 2：在 extend 点落子是否为黑棋禁手点
                    ForbiddenVerdict extendVerdict = checkGridForbidden(grid, extendR, extendC, depth + 1);
                    if (extendVerdict.isForbidden()) {
                        // 延伸点为禁手，黑棋无法合法成活四 -> 假三，排除！
                        continue;
                    }

                    // 是真活三，按 3 颗黑子坐标升序去重
                    Collections.sort(stoneCoords);
                    threes.add(stoneCoords.toString());
                }
            }
        }

        return threes;
    }

    private static boolean inside(int r, int c) {
        return r >= 0 && r < BOARD_SIZE && c >= 0 && c < BOARD_SIZE;
    }
}
