package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 「连续分析」的会话状态：一轮手动分析之后，规则对局里每走一步就自动续算新盘面。
 * 纯 Java（不依赖 Android），可直接单测。
 *
 * <h2>谁能开启、谁能结束</h2>
 * 只有<b>用户手动开始的一轮</b>能开启跟随，而且只在规则对局里开启 —— 自动续算的那几轮
 * 绝不自己再开启跟随，否则用户「没点分析」也会被一直算下去。结束跟随只有明确的几种：
 * 用户停止、切到后台、局面被编辑（撤销/清空/重置/换边/摆子）、棋种或规则或搜索设置变化。
 *
 * <h2>预测来自哪、什么时候消失</h2>
 * 预测来自 {@link PvTrail}：它记的是<b>当前根局面</b>引擎一选的那条 PV。用户走出的正是
 * PV 队首那一着就消费掉、把下一步交出去；走了别的着法，整条变例当场清空。
 * <ul>
 *   <li>{@link #noteFirstPick} 是唯一能替换预测的入口，调用方只允许传<b>当前一选</b>
 *       （multiPv 序号 1 的着法，或结束行确认的最终着法），候选 2 起一律不传；</li>
 *   <li>{@link #prediction()} 只在本轮还没有一选时才对外给出 —— 一旦本轮一选到达，
 *       预测就被它替换，界面上不会同时出现「本轮首选」和「上轮预测」两个主角；</li>
 *   <li>预测是<b>另一轮</b>算出来的着法，所以它永远不带深度与评分：本类只保存着法文本，
 *       任何数字都不留给预测使用。</li>
 * </ul>
 *
 * <h2>浅层新 PV 不能吃掉旧线更长的尾巴</h2>
 * 旧线是 {@code A B C D}，用户走了 A 之后新根很快只报出浅层 PV {@code [B]}：
 * 这时「B 之后是 C」依然成立，不能因为新 PV 只写了一步就把 C 丢掉。判断靠
 * {@link PvTrail#remainingMoves()}：新 PV 是当前变例剩余部分的<b>前缀</b>时不重记（更长尾巴保留），
 * 有分歧（{@code [X]}、{@code [B,Y]}）才整体替换。两条不相容的分支绝不拼接，
 * 变例队列本身<b>只有一份</b>（在 {@link PvTrail} 里），本类不另存镜像。
 *
 * <h2>同一局面重搜</h2>
 * 新一轮开始时若根局面与上一轮完全相同，上一轮已经上报的一选与已完成深度会被保留成
 * 「上一轮」的历史结果（{@link #previousFirstMove()} / {@link #previousDepth()}），
 * 供界面在新一轮还没给出结果时明确标注着显示；局面一变，这份历史立即丢弃 ——
 * 旧局面的着法与深度贴到新局面上就是错的。
 *
 * <p>本类只在界面线程上按顺序调用，自身不做同步。
 */
public final class FollowSession {

    /** 变例跟随器（纯模型，语义见其类注释）。 */
    private final PvTrail trail = new PvTrail();

    /** 是否处于跟随状态。 */
    private boolean active;

    /** 本轮（当前根局面）的局面临签名；未开始过为 {@code null}。 */
    private String roundPosition;

    /** 本轮已经上报的一选（规范化后的协议着法）；还没有为 {@code null}。 */
    private String roundFirstMove;

    /** 本轮一选对应的已完成深度；未上报为 {@link EngineResult#UNKNOWN}。 */
    private int roundDepth = EngineResult.UNKNOWN;

    /** 上一轮（同一局面）的历史结果。 */
    private String previousPosition;
    private String previousFirstMove;
    private int previousDepth = EngineResult.UNKNOWN;

    /** 是否处于跟随状态（只有跟随状态才会自动续算）。 */
    public boolean active() {
        return active;
    }

    /**
     * 用户手动开始了一轮分析。
     *
     * @param position  本轮根局面的签名（同签名视为「同一局面重搜」）
     * @param ruleBased 当前是否规则对局；只有规则对局才启用跟随
     */
    public void startManual(String position, boolean ruleBased) {
        beginRound(position);
        active = ruleBased;
        if (!ruleBased) {
            // 自由摆棋不跟随：没有「轮到谁」的语义，续算没有意义
            trail.clear();
        }
    }

    /**
     * 跟随触发的自动一轮（同一跟随会话里的下一轮）：只换根局面，不动跟随状态。
     *
     * @param position 新根局面的签名
     */
    public void beginAutoRound(String position) {
        beginRound(position);
    }

    /** 开始新一轮：把本轮快照按「是否同一局面」决定保留成上一轮历史。 */
    private void beginRound(String position) {
        boolean samePosition = roundFirstMove != null && position != null
                && position.equals(roundPosition);
        if (samePosition) {
            previousPosition = roundPosition;
            previousFirstMove = roundFirstMove;
            previousDepth = roundDepth;
        } else if (previousPosition != null && !previousPosition.equals(position)) {
            // 局面已经变了：上一轮的着法与深度不再适用于这个局面
            previousPosition = null;
            previousFirstMove = null;
            previousDepth = EngineResult.UNKNOWN;
        }
        roundPosition = position;
        roundFirstMove = null;
        roundDepth = EngineResult.UNKNOWN;
    }

    /** 结束跟随并丢掉预测（用户停止 / 后台 / 编辑 / 设置变化）。 */
    public void stop() {
        active = false;
        trail.clear();
    }

    /**
     * 本轮作废（搜索失败 / 引擎说这个局面没有合法着法）：结束跟随，预测与上一轮历史一起丢弃。
     *
     * <p>失败的 PV 一个 token 都不能留到下一次：那一轮没有结论，把它当续着依据就是在展示
     * 一个从来没成立过的预测。
     */
    public void abort() {
        active = false;
        trail.clear();
        roundFirstMove = null;
        roundDepth = EngineResult.UNKNOWN;
        previousFirstMove = null;
        previousDepth = EngineResult.UNKNOWN;
        previousPosition = null;
    }

    /**
     * 本轮一选上报：只有它能让预测让位。
     *
     * <p>{@code pv} 必须是<b>这一着所在</b>的一选 PV（引擎 {@code pv} 的原始 token 序列）；
     * {@code move} 是当前一选着法（候选 1 的着法或结束行最终着法）。PV 首着与 {@code move}
     * 对不上时不给可跟随的变例（结束行只给裸坐标、或最终着法与此前 PV 不同，都属于这种情况）。
     * 一选变了又没有可用 PV 时，旧变例必须清掉，否则下一次落子会按旧局面的变化去预测。
     *
     * @param kind  当前棋种
     * @param move  当前一选着法（引擎原文）；{@code null}/空白/不是落点时忽略
     * @param depth 该一选对应的已搜深度；{@link EngineResult#UNKNOWN} 表示没报
     * @param pv    该一选所在的 PV；{@code null} 或空表示这条上报没有 PV
     */
    public void noteFirstPick(BoardKind kind, String move, int depth, List<String> pv) {
        String normalized = PvTrail.normalize(kind, move);
        if (normalized == null) {
            return;
        }
        boolean sameMove = normalized.equals(roundFirstMove);
        roundFirstMove = normalized;
        // 深度只认这一条上报自己给的：换了着法就一律重写（没报就是「没有深度」），
        // 绝不把上一着的深度贴到新的最终着法上；同一着法的后续上报没带深度时才保留旧值。
        if (!sameMove || depth != EngineResult.UNKNOWN) {
            roundDepth = depth;
        }

        List<String> pvMoves = normalizeAll(kind, pv);
        if (normalized.equals(pvMoves.isEmpty() ? null : pvMoves.get(0))) {
            // 新 PV 是当前变例剩余部分的前缀（浅层只给了一两步）：不重记，保留更长的尾巴
            if (!isPrefixOfRemaining(pvMoves)) {
                trail.record(kind, pvMoves);
            }
            return;
        }
        String head = trail.predictedMove();
        if (head != null && !head.equals(normalized)) {
            // 一选换了，又没有能跟随的 PV：旧变例的队首已经不是当前的着法
            trail.clear();
        }
        // head 与当前一选一致（例如结束行只重复了裸坐标）：保留现有变例继续跟随
    }

    /**
     * 规则对局里真正落下一步棋（已换手、盘面已变）。
     *
     * @param kind        当前棋种
     * @param actualMove  实际着法的协议串（{@link PvTrail#protocolMove}）
     * @param newPosition 走完这一步之后的新局面签名
     * @return 是否需要自动分析新盘面（跟随中才为 {@code true}）
     */
    public boolean onLegalMove(BoardKind kind, String actualMove, String newPosition) {
        if (!active) {
            return false;
        }
        // 命中就前进到下一着；偏离 / 没变例 / 棋种不符时 advance 自己会清空整条变例
        trail.advance(kind, actualMove);
        // 局面变了：本轮一选与上一轮历史都不再适用于新盘面
        roundFirstMove = null;
        roundDepth = EngineResult.UNKNOWN;
        previousFirstMove = null;
        previousDepth = EngineResult.UNKNOWN;
        previousPosition = null;
        roundPosition = newPosition;
        return true;
    }

    /**
     * 当前对外显示的预测（界面标为「上轮预测」）。
     *
     * @return 本轮还没有一选时返回变例队首；本轮已经有了一选、没有变例或已停止跟随时返回
     *         {@code null}（此时界面显示的是本轮结果，不该再画一个预测）
     */
    public String prediction() {
        if (!active || roundFirstMove != null) {
            return null;
        }
        String head = trail.predictedMove();
        if (head == null) {
            return null;
        }
        // 同一局面重搜时，变例队首往往就是上一轮报过的那个一选：这在界面上已经由
        // 「上一轮首选 X ｜ 已完成深度 D」说清了，不该再以「上轮预测」重复一次（它还带着深度，
        // 预测却明确不带任何数字）。用户走出这一着后，变例照常前进给出下一步。
        if (head.equals(previousFirstMove())) {
            return null;
        }
        return head;
    }

    /** 本轮是否已经上报过一选。 */
    public boolean hasRoundFirstMove() {
        return roundFirstMove != null;
    }

    /** 本轮的一选着法（规范化协议串）；未上报为 {@code null}。 */
    public String roundFirstMove() {
        return roundFirstMove;
    }

    /** 本轮一选对应的已完成深度；未上报为 {@link EngineResult#UNKNOWN}。 */
    public int roundDepth() {
        return roundDepth;
    }

    /**
     * 同一局面重搜时保留的上一轮一选。
     *
     * @return 上一轮着法；没有、或当前根局面已经不是那个局面时为 {@code null}
     */
    public String previousFirstMove() {
        if (previousFirstMove == null) {
            return null;
        }
        if (roundPosition != null && !roundPosition.equals(previousPosition)) {
            return null;
        }
        return previousFirstMove;
    }

    /** 上一轮一选对应的已完成深度；没有历史时为 {@link EngineResult#UNKNOWN}。 */
    public int previousDepth() {
        return previousFirstMove() == null ? EngineResult.UNKNOWN : previousDepth;
    }

    // —— 变例尾巴 ——

    /** {@code pv} 是否就是当前变例剩余部分的前缀（含完全相等）。 */
    private boolean isPrefixOfRemaining(List<String> pv) {
        List<String> tail = trail.remainingMoves();
        return !pv.isEmpty() && pv.size() <= tail.size() && tail.subList(0, pv.size()).equals(pv);
    }

    /**
     * 把一条 PV 规范化成 {@link PvTrail#record} 会真正收下的队列。
     *
     * <p>与 {@code record} 一致：只保留<b>第一个坏 token 之前</b>的连续合法前缀，
     * token 不是落点就当场截断（不跳过它去用后面的着法、绝不拼接）；第一个就坏则整条为空。
     */
    private static List<String> normalizeAll(BoardKind kind, List<String> pv) {
        if (kind == null || pv == null || pv.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>(pv.size());
        for (String raw : pv) {
            String move = PvTrail.normalize(kind, raw);
            if (move == null) {
                break;
            }
            out.add(move);
        }
        return out;
    }
}