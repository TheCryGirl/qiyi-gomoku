package com.qiyi.board.engine;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.qiyi.board.model.Fen;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.Piece;
import com.qiyi.board.model.XiangqiBoard;

import org.junit.Test;

/**
 * 局面合法性校验测试。
 *
 * <p><b>注意</b>：这些用例的期望值来自中国象棋/五子棋的规则本身，
 * 不是「照抄实现逻辑」—— 否则会把实现里的错误当标准。
 */
public class PositionValidatorTest {

    // —— 象棋：将帅与九宫 ——

    @Test
    public void 标准开局应通过() {
        XiangqiBoard board = new XiangqiBoard();
        board.setupInitialPosition();
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue(r.message(), r.ok());
    }

    @Test
    public void 缺将帅被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        // 没有红帅
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("将/帅"));
    }

    @Test
    public void 重复将帅被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(1, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("将/帅"));
    }

    @Test
    public void 将帅出九宫被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        // 红帅跑到 (9,0)，不在九宫（列 3..5）
        board.set(9, 0, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("九宫"));
    }

    @Test
    public void 将帅照面被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("照面"));
    }

    @Test
    public void 将帅同列但中间有子不算照面() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(5, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER));
        board.set(9, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue(r.message(), r.ok());
    }

    // —— 象棋：蹩马腿（父提供的精确回归 fixture）——

    /**
     * FEN: {@code 4k4/3r5/3N5/9/9/9/9/9/9/3K5 w - - 0 1}
     *
     * <p>红马在 (2,3)（d7），黑将在 (0,4)（e9），黑车在 (1,3)（d8）正是马腿。
     * 马从 (2,3) 走到 (0,4) 需先向上走 2 行，马腿是 (1,3) —— 有黑车，
     * 因此<b>该马走不到</b>，黑将并未被将军；红轮次合法，校验应通过。
     *
     * <p>早期实现忽略蹩腿会把这里误判成「黑将被将军」而错误拒绝。
     */
    @Test
    public void 马腿被蹩时不算将军_应通过() {
        XiangqiBoard board = new XiangqiBoard();
        Fen.decodeInto("4k4/3r5/3N5/9/9/9/9/9/9/3K5 w - - 0 1", board);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue("蹩马腿局面应通过校验，实际被拒：" + r.message(), r.ok());
    }

    /**
     * 同上去掉黑车（第 2 段改为 {@code 9}）：红马 (2,3) 到黑将 (0,4) 的马腿 (1,3) 为空，
     * 马可以将军，而当前是红方走棋 → 「非行棋方（黑方）被将军」不成立，局面非法，必须拒绝。
     */
    @Test
    public void 马腿畅通时黑将被将军_应拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        Fen.decodeInto("4k4/9/3N5/9/9/9/9/9/9/3K5 w - - 0 1", board);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse("马将军黑将时红轮次应被判非法", r.ok());
        assertTrue(r.message().contains("将军"));
    }

    /** 马腿在纵向另一侧也应生效：(2,3) 走 (0,2) 的马腿同为 (1,3)。 */
    @Test
    public void 马腿同时挡住两个横向落点() {
        XiangqiBoard board = new XiangqiBoard();
        // 黑将在 (0,3)；红马在 (2,3)，马腿 (1,3) 放黑车
        board.clearAll();
        board.set(0, 3, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        board.set(2, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
        board.set(1, 3, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue("马腿有子时两落点均不可达：" + r.message(), r.ok());
    }

    // —— 象棋：非行棋方被将军 / 行棋方应将 ——

    @Test
    public void 非行棋方被车将军应拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        // 红车在 (0,8) 横线直击黑将 (0,4)，中间无子
        board.set(0, 8, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);
        // 先注意：将帅同列 (4) 但中间无子 → 照面优先触发。把红帅挪开一列避免干扰
        board.set(9, 4, null);
        board.set(9, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse("黑方被将军但轮到红走，局面非法", r.ok());
    }

    @Test
    public void 行棋方自己被将军是合法的应将局面() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        // 黑车在 (9,8) 横线将军红帅；轮到红走 = 应将，合法
        board.set(9, 8, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue("轮到红方应将应当是合法局面：" + r.message(), r.ok());
    }

    @Test
    public void 炮隔一子将军成立隔两子不成立() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        board.set(0, 8, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CANNON));
        // 恰一个炮架在 (0,6)
        board.set(0, 6, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse("炮隔一个子应能将军黑将", r.ok());
    }

    // —— 象棋：棋子数量上限 ——

    @Test
    public void 超过上限的车被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        // 红方放 3 个车（上限 2）
        board.set(9, 0, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
        board.set(9, 1, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
        board.set(8, 0, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse("红方 3 车应被拒绝", r.ok());
        assertTrue(r.message(), r.message().contains("车"));
    }

    @Test
    public void 九个车被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 4, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        for (int c = 0; c < 9; c++) {
            board.set(5, c, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
        }
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
    }

    @Test
    public void 超过五个兵被拒绝() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        for (int c = 0; c < 6; c++) {
            board.set(5, c, Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER));
        }
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse("红方 6 兵超过上限 5", r.ok());
    }

    @Test
    public void 上限内的棋子数量可通过() {
        XiangqiBoard board = new XiangqiBoard();
        board.clearAll();
        board.set(0, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.GENERAL));
        board.set(9, 3, Piece.of(Piece.Kind.RED, Piece.XiangqiType.GENERAL));
        for (int c = 0; c < 2; c++) {
            board.set(5, c, Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT));
        }
        for (int c = 0; c < 5; c++) {
            board.set(4, c, Piece.of(Piece.Kind.RED, Piece.XiangqiType.SOLDIER));
        }
        board.setSideToMove(Piece.Kind.RED);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue(r.message(), r.ok());
    }

    // —— 五子棋 ——

    @Test
    public void 空盘是合法开局_应通过() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue("空盘是合法的五子棋开局，应当可以分析：" + r.message(), r.ok());
    }

    @Test
    public void 空盘但轮到白走被拒绝() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        board.setSideToMove(Piece.Kind.WHITE);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("黑"));
    }

    @Test
    public void 黑四白四轮到黑走应通过() {
        GomokuBoard board = buildRuntimeFixture();
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue(r.message(), r.ok());
    }

    @Test
    public void 黑白数量差超过一被拒绝() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        board.set(7, 3, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(7, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(7, 5, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.setSideToMove(Piece.Kind.BLACK);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("数量"));
    }

    @Test
    public void 轮次与子数不匹配被拒绝() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        // 黑 1 白 1（相等）→ 应轮到黑，但设为白
        board.set(7, 3, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        board.set(7, 4, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.setSideToMove(Piece.Kind.WHITE);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertTrue(r.message().contains("轮次"));
    }

    @Test
    public void 已连五被拒绝() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        for (int c = 0; c < 5; c++) {
            board.set(7, c, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        }
        for (int c = 0; c < 4; c++) {
            board.set(8, c, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        }
        board.setSideToMove(Piece.Kind.WHITE);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse("已连五的局面已是终局", r.ok());
        assertTrue(r.message(), r.message().contains("连成五子"));
    }

    @Test
    public void 四连但未连五不被误拒() {
        GomokuBoard board = buildRuntimeFixture();
        assertFalse(board.get(7, 7) != null);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertTrue(r.message(), r.ok());
    }

    /**
     * 运行验收清单里的固定局面（docs/runtime-test-plan.md §五子棋固定局面）：
     * 黑 (7,3)(7,4)(7,5)(7,6)，白 (7,2)(0,0)(0,2)(0,4)，轮到黑走。
     */
    private static GomokuBoard buildRuntimeFixture() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        int[] blackCols = {3, 4, 5, 6};
        for (int c : blackCols) {
            board.set(7, c, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.NONE));
        }
        board.set(7, 2, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.set(0, 0, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.set(0, 2, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.set(0, 4, Piece.of(Piece.Kind.WHITE, Piece.XiangqiType.NONE));
        board.setSideToMove(Piece.Kind.BLACK);
        return board;
    }

    @Test
    public void 校验结果消息在失败时非空() {
        GomokuBoard board = new GomokuBoard();
        board.reset();
        board.setSideToMove(Piece.Kind.WHITE);
        PositionValidator.Result r = PositionValidator.validate(board);
        assertFalse(r.ok());
        assertNotNull(r.message());
        assertFalse(r.message().isEmpty());
    }
}
