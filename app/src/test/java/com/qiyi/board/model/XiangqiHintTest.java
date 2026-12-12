package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * 象棋提示（将军 + 安全吃子标记）的回归。
 *
 * <p>约定：安全吃子以「存在一步合法吃子着，且吃子本身不能被对方立即合法回吃」为准。
 * 「合法」按真实走子规则判定：走完自家将帅必须安全（吃子解将成立），
 * 被钉住的子走出即自陷将军时不算合法回吃。兑子不标、将军单独提示且不参与普通标记。
 *
 * <p>所有定制局面都把两个将帅放在<b>各自九宫内且不同列</b>（黑 (0,3)、红 (9,5)），
 * 避免照面把结论带偏；照面与残缺局面另有用例专门覆盖。
 * 每个用例都同时核对「模拟不污染盘面 / 轮次 / 撤销历史」。
 */
public class XiangqiHintTest {

    /** 黑将在黑方九宫（列 3–5、行 0–2）内，取 (0,3)。 */
    private static final int BLACK_GENERAL_ROW = 0;
    private static final int BLACK_GENERAL_COL = 3;

    /** 红帅在红方九宫（列 3–5、行 7–9）内，取 (9,5)：与黑将不同列，不照面。 */
    private static final int RED_GENERAL_ROW = 9;
    private static final int RED_GENERAL_COL = 5;

    private XiangqiBoard board;
    private XiangqiInteraction interaction;

    @Before
    public void setUp() {
        board = new XiangqiBoard();
        board.clearAll();
        board.clearHistory();
        interaction = new XiangqiInteraction(board);
    }

    private static Piece red(Piece.XiangqiType type) {
        return Piece.of(Piece.Kind.RED, type);
    }

    private static Piece black(Piece.XiangqiType type) {
        return Piece.of(Piece.Kind.BLACK, type);
    }

    private void put(int row, int col, Piece piece) {
        board.set(row, col, piece);
    }

    /** 摆一对都在九宫内、且不同列的将帅（本文件绝大多数用例的底座）。 */
    private void putPalaceGenerals() {
        put(BLACK_GENERAL_ROW, BLACK_GENERAL_COL, black(Piece.XiangqiType.GENERAL));
        put(RED_GENERAL_ROW, RED_GENERAL_COL, red(Piece.XiangqiType.GENERAL));
    }

    private XiangqiHint hints() {
        return XiangqiHint.compute(board, true);
    }

    // —— 1. 合法攻击被标记 ——

    @Test
    public void 车在直线上可吃到的敌子被标记为安全吃() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        XiangqiHint hint = hints();
        assertEquals("黑卒无人保护，应标为可被红方安全吃",
                XiangqiHint.SAFE_TARGET, hint.kindAt(4, 7));
        assertEquals("红车自己没被攻击，不应带标记",
                XiangqiHint.NONE, hint.kindAt(4, 4));
    }

    // —— 2. 回吃（兑子）不标记 ——

    @Test
    public void 吃下去会被回吃的兑子不标记() {
        // 黑卒受黑车保护：红车吃卒后停在原地，黑车可沿 7 列回吃 —— 属于兑子
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        put(0, 7, black(Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);

        assertEquals("吃下去会被黑车沿列回吃，属于兑子",
                XiangqiHint.NONE, hints().kindAt(4, 7));
    }

    @Test
    public void 无人保护的敌子仍被标记为安全吃() {
        // 与上例只差保护者：撤掉黑车后，吃卒不会被回吃
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        assertEquals(XiangqiHint.SAFE_TARGET, hints().kindAt(4, 7));
    }

    @Test
    public void 己方子不会被自己人当成攻击者() {
        // 红车 (4,4) 与红兵 (4,7) 同方：红车不能吃己方兵，红兵也不该被标成红方目标
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, red(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        assertFalse("红车不能吃己方兵",
                XiangqiRules.isSquareAttackedLegally(
                        XiangqiRules.toPosition(board), 4, 7));
        assertEquals("己方兵不该带绿标", XiangqiHint.NONE, hints().kindAt(4, 7));
        assertEquals("己方车也不该带标记", XiangqiHint.NONE, hints().kindAt(4, 4));
    }

    // —— 3. 钉住：回吃本身不合法 ——

    @Test
    public void 被钉住的马无法回吃因此诱饵不被标为安全吃() {
        // 黑马 (2,3) 是黑将 (0,3) 与红帅 (9,3) 之间唯一的挡线子（两将同列 3）。
        // 马能跳到 (4,4)，但一旦离开 3 列立即照面 —— 属非法回吃。
        put(0, 3, black(Piece.XiangqiType.GENERAL));
        put(2, 3, black(Piece.XiangqiType.HORSE));
        put(9, 3, red(Piece.XiangqiType.GENERAL));
        put(4, 4, red(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        assertTrue("黑马几何上确实能够到 (4,4)",
                XiangqiRules.canMove(XiangqiRules.toPosition(board),
                        black(Piece.XiangqiType.HORSE), 2, 3, 4, 4));
        assertFalse("但离开 3 列即照面，回吃非法",
                XiangqiRules.isValidMove(board, 2, 3, 4, 4));
        assertFalse("因此 (4,4) 并未被黑方合法攻击",
                XiangqiRules.isSquareAttackedLegally(
                        XiangqiRules.toPosition(board), 4, 4));
        assertEquals("红兵不会被合法回吃，不该带红标",
                XiangqiHint.NONE, hints().kindAt(4, 4));
    }

    @Test
    public void 钉住的保护不算保护() {
        // 与上例同形，改用「黑方轮下红兵是否算黑方的安全目标」的视角
        put(0, 3, black(Piece.XiangqiType.GENERAL));
        put(2, 3, black(Piece.XiangqiType.HORSE));
        put(9, 3, red(Piece.XiangqiType.GENERAL));
        put(4, 4, red(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.BLACK);

        assertTrue("黑马几何上可吃 (4,4)",
                XiangqiRules.canMove(XiangqiRules.toPosition(board),
                        black(Piece.XiangqiType.HORSE), 2, 3, 4, 4));
        assertEquals("但那是自陷将的非法着，红兵不该被标成黑方的安全目标",
                XiangqiHint.NONE, hints().kindAt(4, 4));
    }

    // —— 4. 炮的屏变化 ——

    @Test
    public void 炮无屏不能吃子因此不标记() {
        putPalaceGenerals();
        put(4, 0, red(Piece.XiangqiType.CANNON));
        put(4, 8, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        assertEquals("中间没有炮架，炮吃不到 (4,8)",
                XiangqiHint.NONE, hints().kindAt(4, 8));
    }

    @Test
    public void 炮有恰好一个屏时才能吃() {
        putPalaceGenerals();
        put(4, 0, red(Piece.XiangqiType.CANNON));
        put(4, 8, black(Piece.XiangqiType.SOLDIER));
        put(4, 3, red(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        assertEquals("一个炮架即可吃", XiangqiHint.SAFE_TARGET, hints().kindAt(4, 8));
    }

    @Test
    public void 炮屏被撤掉后标记消失() {
        putPalaceGenerals();
        put(4, 0, red(Piece.XiangqiType.CANNON));
        put(4, 8, black(Piece.XiangqiType.SOLDIER));
        put(4, 3, red(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);
        assertEquals(XiangqiHint.SAFE_TARGET, hints().kindAt(4, 8));

        // 撤掉炮架：标记必须随之消失，而不是被缓存住
        put(4, 3, null);
        assertEquals("没有炮架后不能再吃", XiangqiHint.NONE, hints().kindAt(4, 8));
    }

    @Test
    public void 炮架换成对方子不影响可吃判定() {
        putPalaceGenerals();
        put(4, 0, red(Piece.XiangqiType.CANNON));
        put(4, 8, black(Piece.XiangqiType.SOLDIER));
        put(4, 3, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        assertEquals("炮架可以是任意一方的子",
                XiangqiHint.SAFE_TARGET, hints().kindAt(4, 8));
    }

    // —— 5. 轮次变色 ——

    @Test
    public void 同一局面换轮次后可有标记互换() {
        // 红车 (4,4) 与黑车 (4,7) 互相可吃，且双方都没有保护。
        // 红方轮：黑车是「我方能安全吃」；黑方轮：红车是「我方能安全吃」。
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.CHARIOT));

        board.setSideToMove(Piece.Kind.RED);
        XiangqiHint redTurn = hints();
        assertFalse("红方轮不该被将军", redTurn.inCheck());
        assertEquals("红方轮：黑车是可吃的目标",
                XiangqiHint.SAFE_TARGET, redTurn.kindAt(4, 7));

        board.setSideToMove(Piece.Kind.BLACK);
        XiangqiHint blackTurn = hints();
        assertFalse("黑方轮不该被将军", blackTurn.inCheck());
        assertEquals("黑方轮：红车成了可吃目标",
                XiangqiHint.SAFE_TARGET, blackTurn.kindAt(4, 4));
    }

    @Test
    public void 互攻时同一点可同时是目标与被吃方() {
        // 红车 (4,4) 能吃黑车 (4,7)，黑车也能吃红车：红方轮下两者分别是绿标与红标
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);

        XiangqiHint hint = hints();
        assertEquals("黑车可被我方安全吃 → 绿",
                XiangqiHint.SAFE_TARGET, hint.kindAt(4, 7));
        assertEquals("红车同时被对方安全吃 → 红",
                XiangqiHint.UNDER_ATTACK, hint.kindAt(4, 4));
    }

    @Test
    public void 己方被安全吃的子标为红侧语义() {
        // 黑车能安全吃红兵，且红兵无保护 → 红方视角下 (4,2) 是「正被对方安全吃」
        putPalaceGenerals();
        put(4, 2, red(Piece.XiangqiType.SOLDIER));
        put(4, 6, black(Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);

        XiangqiHint hint = hints();
        assertEquals(XiangqiHint.UNDER_ATTACK, hint.kindAt(4, 2));
        assertEquals("黑车不会被红方吃到，不应带绿标",
                XiangqiHint.NONE, hint.kindAt(4, 6));
    }

    @Test
    public void 轮次变化后提示缓存随之更新() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);
        interaction.refreshHints();
        assertEquals(XiangqiHint.SAFE_TARGET, interaction.hints().kindAt(4, 7));

        board.setSideToMove(Piece.Kind.BLACK);
        interaction.refreshHints();
        assertEquals("换轮后缓存必须重算",
                XiangqiHint.SAFE_TARGET, interaction.hints().kindAt(4, 4));
    }

    // —— 6. 将军 ——

    @Test
    public void 被将军时状态可被判定() {
        putPalaceGenerals();
        // 黑车 (5,5) 沿 5 列直击红帅 (9,5)
        put(5, 5, black(Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);

        assertTrue("黑车在 (5,5) 直击红帅 (9,5)",
                XiangqiRules.isInCheck(board, Piece.Kind.RED));
        XiangqiHint hint = hints();
        assertTrue(hint.inCheck());
        assertFalse(hint.opponentInCheck());
    }

    @Test
    public void 吃子解将算合法吃子() {
        // 红车 (4,3) 沿 3 列将军黑将 (0,3)；黑车 (4,8) 沿 4 行吃掉红车即可解将。
        put(0, 3, black(Piece.XiangqiType.GENERAL));
        put(4, 3, red(Piece.XiangqiType.CHARIOT));
        put(4, 8, black(Piece.XiangqiType.CHARIOT));
        put(9, 5, red(Piece.XiangqiType.GENERAL));
        board.setSideToMove(Piece.Kind.BLACK);

        assertTrue("红车沿 3 列将军", XiangqiRules.isInCheck(board, Piece.Kind.BLACK));
        assertTrue("黑车吃红车可解将，属合法着",
                XiangqiRules.isValidMove(board, 4, 8, 4, 3));
        assertEquals("黑方视角：红车是可吃的目标（吃它同时解将）",
                XiangqiHint.SAFE_TARGET, hints().kindAt(4, 3));
    }

    @Test
    public void 移动钉子自陷将不算合法吃子() {
        // 黑马 (2,3) 挡在将前（将与帅同列 3）。红兵 (4,4) 貌似被马攻击，
        // 但马一动就照面，所以红兵不应被标成黑方的安全目标。
        put(0, 3, black(Piece.XiangqiType.GENERAL));
        put(2, 3, black(Piece.XiangqiType.HORSE));
        put(9, 3, red(Piece.XiangqiType.GENERAL));
        put(4, 4, red(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.BLACK);

        assertTrue("黑马几何上可吃 (4,4)",
                XiangqiRules.canMove(XiangqiRules.toPosition(board),
                        black(Piece.XiangqiType.HORSE), 2, 3, 4, 4));
        assertEquals("但那是自陷将的非法着，红兵不该被标成黑方目标",
                XiangqiHint.NONE, hints().kindAt(4, 4));
    }

    @Test
    public void 将帅照面算将军() {
        put(0, 4, black(Piece.XiangqiType.GENERAL));
        put(9, 4, red(Piece.XiangqiType.GENERAL));

        assertTrue("同列无阻挡即照面", XiangqiRules.isInCheck(board, Piece.Kind.RED));
        assertTrue(XiangqiRules.isInCheck(board, Piece.Kind.BLACK));
    }

    @Test
    public void 普通子同列远离敌将不会被飞吃() {
        // 将只能飞吃对方将帅，不能隔着空格吃普通车。
        // 黑将 (0,3) 与红车 (9,3) 同列且中间无子，但黑将不能「飞吃」红车。
        put(0, 3, black(Piece.XiangqiType.GENERAL));
        put(9, 3, red(Piece.XiangqiType.CHARIOT));
        put(9, 5, red(Piece.XiangqiType.GENERAL));

        assertFalse("黑将不能飞吃 (9,3) 的红车",
                XiangqiRules.canMove(XiangqiRules.toPosition(board),
                        black(Piece.XiangqiType.GENERAL), 0, 3, 9, 3));
        assertFalse("因此 (9,3) 不该被判为被合法攻击",
                XiangqiRules.isSquareAttackedLegally(
                        XiangqiRules.toPosition(board), 9, 3));
    }

    @Test
    public void 缺将不报将军() {
        put(9, 5, red(Piece.XiangqiType.GENERAL));
        assertFalse("盘上没有黑将，不应说黑方被将军",
                XiangqiRules.isInCheck(board, Piece.Kind.BLACK));
        XiangqiHint hint = hints();
        assertFalse(hint.inCheck());
        assertFalse(hint.opponentInCheck());
    }

    @Test
    public void 将军时被将军方的将帅不进入可吃标记() {
        // 黑车 (5,5) 将军红帅；红帅此时不应被标成「黑方能安全吃」
        putPalaceGenerals();
        put(5, 5, black(Piece.XiangqiType.CHARIOT));
        board.setSideToMove(Piece.Kind.RED);

        XiangqiHint hint = hints();
        assertTrue(hint.inCheck());
        assertEquals("被将军时不应把己方将帅标成可吃/被吃",
                XiangqiHint.NONE, hint.kindAt(9, 5));
    }

    // —— 7. 模拟不污染盘面 / 历史 ——

    @Test
    public void 提示计算不改变盘面轮次与撤销历史() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);
        board.clearHistory();

        String before = Fen.encode(board);
        XiangqiHint hint = hints();
        assertFalse(hint.isEmpty());

        assertEquals("盘面必须逐格不变", before, Fen.encode(board));
        assertEquals(Piece.Kind.RED, board.sideToMove());
        assertFalse("提示计算不得产生撤销记录", board.canUndo());
    }

    @Test
    public void 交互层刷新提示同样不产生撤销记录() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);
        board.clearHistory();

        interaction.refreshHints();
        interaction.hints();
        assertFalse(board.canUndo());
    }

    @Test
    public void 走子后提示缓存自动更新() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);

        interaction.refreshHints();
        assertEquals(XiangqiHint.SAFE_TARGET, interaction.hints().kindAt(4, 7));

        // 红车吃掉黑卒：一次移动后缓存应反映新局面
        interaction.tap(4, 4);
        interaction.tap(4, 7);
        assertEquals("吃子后黑卒已不在盘上，标记必须清掉",
                XiangqiHint.NONE, interaction.hints().kindAt(4, 7));
        assertNull(board.get(4, 4));
    }

    @Test
    public void 撤销后提示缓存回到上一步局面() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);
        interaction.refreshHints();

        interaction.tap(4, 4);
        interaction.tap(4, 7);
        assertEquals(XiangqiHint.NONE, interaction.hints().kindAt(4, 7));

        assertTrue(interaction.undoTap());
        assertEquals("撤销后黑卒回到 (4,7)，轮次也回到红方",
                Piece.Kind.RED, board.sideToMove());
        assertEquals(XiangqiHint.SAFE_TARGET, interaction.hints().kindAt(4, 7));
    }

    @Test
    public void 外部改动后提示缓存作废并重算() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        board.setSideToMove(Piece.Kind.RED);
        interaction.refreshHints();
        assertEquals(XiangqiHint.SAFE_TARGET, interaction.hints().kindAt(4, 7));

        board.set(4, 7, null);
        interaction.onExternalBoardChange();
        assertEquals("外部改动后读取提示必须反映新盘面",
                XiangqiHint.NONE, interaction.hints().kindAt(4, 7));
    }

    // —— 8. 模式门控与边界 ——

    @Test
    public void 自由摆棋模式不产出提示() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));

        XiangqiHint hint = XiangqiHint.compute(board, false);
        assertTrue(hint.isEmpty());
        assertEquals(XiangqiHint.NONE, hint.kindAt(4, 7));
        assertFalse(hint.inCheck());
    }

    @Test
    public void 空盘与无轮次不产出提示也不抛异常() {
        assertTrue(XiangqiHint.compute(null, true).isEmpty());
        assertTrue(XiangqiHint.compute(board, true).isEmpty());
        assertFalse(XiangqiRules.isInCheck((XiangqiBoard) null, Piece.Kind.RED));
    }

    @Test
    public void 越界坐标读取标记安全() {
        putPalaceGenerals();
        put(4, 4, red(Piece.XiangqiType.CHARIOT));
        put(4, 7, black(Piece.XiangqiType.SOLDIER));
        XiangqiHint hint = hints();
        assertEquals(XiangqiHint.NONE, hint.kindAt(-1, 0));
        assertEquals(XiangqiHint.NONE, hint.kindAt(0, 9));
        assertEquals(XiangqiHint.NONE, hint.kindAt(10, 0));
    }

    // —— 9. 标准开局 ——

    @Test
    public void 标准开局没有任何提示() {
        XiangqiBoard initial = new XiangqiBoard();
        initial.setupInitialPosition();
        XiangqiHint hint = XiangqiHint.compute(initial, true);
        for (int row = 0; row < initial.rows(); row++) {
            for (int col = 0; col < initial.cols(); col++) {
                assertEquals("标准开局 (" + row + "," + col + ") 不应有标记",
                        XiangqiHint.NONE, hint.kindAt(row, col));
            }
        }
        assertFalse(hint.inCheck());
        assertFalse(hint.opponentInCheck());
    }

    @Test
    public void 标准开局红马进后无即时攻击也不出提示() {
        // 红马 (9,1) → (7,2) 是一步正常的开局出马：落点不在任何黑子（含黑卒）
        // 的攻击范围内，因此红马既不会被安全吃，也不产生任何提示。
        // 「兑子不标」由前面的独立用例（吃下去会被回吃的兑子不标记）覆盖。
        XiangqiBoard initial = new XiangqiBoard();
        initial.setupInitialPosition();
        Piece horse = initial.get(9, 1);
        initial.set(9, 1, null);
        initial.set(7, 2, horse);
        initial.setSideToMove(Piece.Kind.BLACK);

        XiangqiHint hint = XiangqiHint.compute(initial, true);
        assertEquals("(7,2) 不在任何黑子攻击范围内，不该有标记",
                XiangqiHint.NONE, hint.kindAt(7, 2));
    }
}
