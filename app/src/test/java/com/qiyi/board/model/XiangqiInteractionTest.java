package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * 象棋「两步操作」回归：第一击不改盘面、第二击才移动、移动只需一次撤销。
 *
 * <p>直接驱动生产状态机 {@link XiangqiInteraction}，不复制一份 UI 逻辑，避免假通过。
 */
public class XiangqiInteractionTest {

    private XiangqiBoard board;
    private XiangqiInteraction interaction;

    @Before
    public void setUp() {
        board = new XiangqiBoard();
        board.setupInitialPosition();
        board.clearHistory();
        interaction = new XiangqiInteraction(board);
    }

    private Piece at(int row, int col) {
        return board.get(row, col);
    }

    @Test
    public void 第一击只选中不改盘面() {
        Piece before = at(9, 0);
        XiangqiInteraction.Result r = interaction.tap(9, 0);

        assertFalse("第一击不能改盘面", r.boardChanged());
        assertTrue(r.selectionChanged());
        assertTrue(interaction.hasSelection());
        assertEquals(9, interaction.selectedRow());
        assertEquals(0, interaction.selectedCol());
        assertSame(before, at(9, 0));
        assertFalse("选中不该产生可撤销记录", board.canUndo());
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 第二击同点取消选中() {
        interaction.tap(9, 0);
        XiangqiInteraction.Result r = interaction.tap(9, 0);

        assertFalse(r.boardChanged());
        assertFalse(interaction.hasSelection());
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT), at(9, 0));
        assertFalse(board.canUndo());
    }

    @Test
    public void 点其他同方棋子改选不落子() {
        interaction.tap(9, 0);
        XiangqiInteraction.Result r = interaction.tap(9, 1);

        assertFalse(r.boardChanged());
        assertEquals(9, interaction.selectedRow());
        assertEquals(1, interaction.selectedCol());
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.CHARIOT), at(9, 0));
        assertFalse(board.canUndo());
    }

    @Test
    public void 第二击空点移动而源点被清空() {
        Piece horse = at(9, 1);
        interaction.tap(9, 1);
        XiangqiInteraction.Result r = interaction.tap(7, 2);

        assertTrue(r.boardChanged());
        assertEquals(7, r.committedRow());
        assertEquals(2, r.committedCol());
        assertNull("源点必须被清空，不是复制", at(9, 1));
        assertEquals(horse, at(7, 2));
        assertFalse(interaction.hasSelection());
        // 走一步即换手
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
    }

    @Test
    public void 一次撤销完整还原源点目标点与行棋方() {
        interaction.tap(9, 1);
        interaction.tap(7, 2);

        assertTrue(interaction.undoTap());
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE), at(9, 1));
        assertNull(at(7, 2));
        assertEquals("撤销一步必须同时还原行棋方", Piece.Kind.RED, board.sideToMove());
        assertFalse("一次移动只应占一条撤销记录", board.canUndo());
    }

    @Test
    public void 换素材只改后续落子不动盘面() {
        interaction.setPalette(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE));
        assertFalse(board.canUndo());
        assertEquals(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE), interaction.palette());
    }

    @Test
    public void 素材摆棋需要两次点击同一点() {
        interaction.setPalette(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE));
        XiangqiInteraction.Result first = interaction.tap(3, 3);

        assertFalse("第一触不能直接落子", first.boardChanged());
        assertTrue("第一触必须留下预选", interaction.hasPending());
        assertNull(at(3, 3));

        XiangqiInteraction.Result second = interaction.tap(3, 3);
        assertTrue("同一点第二触才落子", second.boardChanged());
        assertEquals(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE), at(3, 3));
        assertFalse(interaction.hasPending());
    }

    @Test
    public void 素材换目标点改预选不落子() {
        interaction.setPalette(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CANNON));
        interaction.tap(1, 1);
        assertTrue("第一处应留下预选", interaction.hasPending());
        XiangqiInteraction.Result r = interaction.tap(1, 3);

        assertFalse("换目标点不能落子", r.boardChanged());
        assertEquals(1, interaction.pendingRow());
        assertEquals(3, interaction.pendingCol());
        assertNull(at(1, 1));
        assertNull(at(1, 3));
    }

    @Test
    public void 素材不会覆盖已有棋子改选需两次点击() {
        interaction.setPalette(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
        // (9,1) 本来就是红马，点它不应产生落子
        interaction.tap(9, 1);
        assertFalse(board.canUndo());
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE), at(9, 1));

        // 点黑方棋子 (0,1) → 先预选，再确认才替换
        XiangqiInteraction.Result first = interaction.tap(0, 1);
        assertFalse("第一触不能直接改盘面", first.boardChanged());
        assertTrue("第一触应留下预选", interaction.hasPending());
        assertEquals("第一触不得改动已有棋子", Piece.Kind.BLACK, at(0, 1).kind());
        interaction.tap(0, 1);
        assertEquals(Piece.Kind.RED, at(0, 1).kind());
    }

    @Test
    public void 吃子移动一次撤销同时还原被吃子() {
        Piece blackHorse = at(0, 1);
        interaction.setPalette(null);
        // 红炮（7,1）隔黑卒（3,1）打掉黑马（0,1）：标准开局下真实合法的吃子着
        interaction.tap(7, 1);
        XiangqiInteraction.Result r = interaction.tap(0, 1);
        assertTrue(r.boardChanged());
        assertEquals(Piece.Kind.RED, at(0, 1).kind());
        assertEquals(Piece.XiangqiType.CANNON, at(0, 1).type());

        assertTrue(interaction.undoTap());
        assertEquals(blackHorse, at(0, 1));
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.CANNON), at(7, 1));
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertFalse(board.canUndo());
    }

    @Test
    public void 擦除同样两步() {
        assertSame(null, at(4, 4));
        board.set(4, 4, Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER));

        XiangqiInteraction.Result first = interaction.eraseTap(4, 4);
        assertFalse("第一触不能直接擦除", first.boardChanged());
        assertEquals(Piece.Kind.BLACK, at(4, 4).kind());

        XiangqiInteraction.Result second = interaction.eraseTap(4, 4);
        assertTrue(second.boardChanged());
        assertNull(at(4, 4));
    }

    @Test
    public void 素材同值点击必须清掉旧预选() {
        interaction.setPalette(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
        XiangqiInteraction.Result first = interaction.tap(4, 4);
        assertFalse(first.boardChanged());
        assertTrue(interaction.hasPending());
        assertEquals(4, interaction.pendingRow());

        // 再点盘上已有的红马 (9,1)：这不是「同一点第二击」，绝不能把旧预选 (4,4) 落子
        XiangqiInteraction.Result second = interaction.tap(9, 1);
        assertFalse("点素材同值点不能落子", second.boardChanged());
        assertNull("(4,4) 绝不能被落子", at(4, 4));
        assertTrue("应重新预选到 (9,1)", interaction.hasPending());
        assertEquals(9, interaction.pendingRow());
        assertEquals(1, interaction.pendingCol());

        // 再点 (9,1) 才是确认 —— 该点已有同值红马，于是无盘面变化
        XiangqiInteraction.Result third = interaction.tap(9, 1);
        assertFalse(third.boardChanged());
        assertNull(at(4, 4));
    }

    @Test
    public void 素材同值点击后原预选点不会落子() {
        interaction.setPalette(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.SOLDIER));
        interaction.tap(1, 1);
        interaction.tap(0, 6); // 盘上已有黑象，触发同值分支
        assertNull("旧预选点必须保持为空", at(1, 1));
        assertEquals(Piece.Kind.BLACK, at(0, 6).kind());
    }

    @Test
    public void 移动后撤销再撤销不会二次合并出错() {
        interaction.tap(9, 1);
        interaction.tap(7, 2);
        assertTrue(interaction.undoTap());
        // 此时历史为空：再撤销必须安全返回 false，而不是抛异常
        assertFalse(interaction.undoTap());
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE), at(9, 1));
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 移动后接摆棋再撤销不抛异常() {
        interaction.tap(9, 1);
        interaction.tap(7, 2);            // 一次合并，仅一条记录
        interaction.setPalette(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.HORSE));
        interaction.tap(1, 1);
        interaction.tap(1, 1);            // 摆一个黑马

        assertTrue(interaction.undoTap()); // 撤掉摆棋
        assertNull(at(1, 1));
        assertTrue(interaction.undoTap()); // 再撤掉那次移动
        assertNull(at(7, 2));
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE), at(9, 1));
        assertEquals(Piece.Kind.RED, board.sideToMove());
    }

    @Test
    public void 素材可切回移动模式() {
        interaction.setPalette(Piece.of(Piece.Kind.RED, Piece.XiangqiType.CANNON));
        assertTrue(interaction.hasPalette());
        interaction.clearPalette();
        assertFalse("清素材后应回到移动模式", interaction.hasPalette());

        // 移动模式下第一击仍然是「选中已有棋子」
        XiangqiInteraction.Result r = interaction.tap(9, 0);
        assertFalse(r.boardChanged());
        assertTrue(interaction.hasSelection());
        assertEquals(9, interaction.selectedRow());
    }

    @Test
    public void 摆棋素材变更会清掉选中与预选() {
        interaction.setPalette(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE));
        interaction.tap(4, 4);
        assertTrue(interaction.hasPending());
        interaction.setPalette(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CANNON));
        assertFalse("换素材必须清旧预选", interaction.hasPending());
        assertNull(at(4, 4));
    }

    @Test
    public void 外部改动清空选择状态() {
        interaction.tap(9, 0);
        interaction.onExternalBoardChange();
        assertFalse(interaction.hasSelection());
        assertFalse(interaction.hasPending());
    }

    @Test
    public void 移动后接续多步仍逐次撤销() {
        interaction.tap(9, 1);
        interaction.tap(7, 2); // 红马 9,1 → 7,2（红 → 黑）
        interaction.tap(0, 0);
        interaction.tap(1, 0); // 黑车 0,0 → 1,0（黑 → 红）

        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT), at(1, 0));

        interaction.undoTap();
        assertEquals(Piece.Kind.BLACK, board.sideToMove());
        assertEquals(Piece.of(Piece.Kind.BLACK, Piece.XiangqiType.CHARIOT), at(0, 0));
        assertNull(at(1, 0));

        interaction.undoTap();
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertEquals(Piece.of(Piece.Kind.RED, Piece.XiangqiType.HORSE), at(9, 1));
        assertNull(at(7, 2));
        assertFalse(board.canUndo());
    }
}
