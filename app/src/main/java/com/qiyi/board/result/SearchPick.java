package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次搜索的候选聚合与「首选」判定。纯 Java（不依赖 Android），可直接单测。
 *
 * <h2>首选为什么只认索引 1</h2>
 * 引擎的 multiPV 输出不保证按序号先后到达：Rapfi 在坏局面下会先给候选 2 再补候选 1，
 * Pikafish 的一次迭代里也可能先打印 PV 3。若把「第一条到达的结果」当首选，
 * 候选 2 就会冒充一选 —— 界面上的「首选」标签与红箭头都会指错着法。
 * 因此首选只看 multiPv 序号 1：它的 {@code bestMove}，否则它的 PV 首着；
 * 序号 1 还没到就明确显示「暂无首选」，绝不拿序号 2 起的结果顶替。
 *
 * <h2>结束行不参与候选聚合</h2>
 * Pikafish 的 {@code bestmove} 行会把它复制的<b>首选 info</b> 深度/分值/PV 一起带上来：
 * 这些数字描述的是<b>此前 PV 的那个着法</b>，不一定等于结束行给出的着法。
 * Rapfi 的结束行则是纯裸坐标，什么数字都没有。两种结束行都不能当成「更深的候选」
 * 去覆盖同序号 info，否则界面会给最终着法贴上属于别的着法的深度与评分。
 * 所以结束行单独记在 {@link #finalMove()}，候选列表仍只保留 info 行。
 *
 * <h2>同深度更新</h2>
 * 同一序号在相同深度上可能重新上报（迭代内 PV 更新、分值修正）：后到的覆盖先到的，
 * 但深度未知的行不得顶掉已知更深的候选。
 */
public final class SearchPick {

    /** 首选着法的来源，用来在界面上说清这个坐标是引擎明确点的还是从 PV 里取的首着。 */
    public enum MoveSource {
        /** 还没有首选。 */
        NONE,
        /** 结束行/结果里明确给出的着法。 */
        BEST_MOVE,
        /** 候选 1 的 PV 首着。 */
        PV_FIRST
    }

    /** 每个 multiPv 序号当前最可信的 info 行。 */
    private final Map<Integer, EngineResult> infos = new LinkedHashMap<>();

    /** 只在裸坐标行里出现过的着法（按序号）。裸行不覆盖 info，但它的着法更可信。 */
    private final Map<Integer, String> bareMoves = new LinkedHashMap<>();

    /** 结束行给出的最终着法；未收到或引擎说「没有合法着法」时为 {@code null}。 */
    private String finalMove;

    /** 结束行原文给的着法标记（可能为 {@code (none)}、{@code 0000}）；没有结束行为 {@code null}。 */
    private String finalRaw;

    /** 结束行本身（可能带它复制来的深度/分值/PV），未收到为 {@code null}。 */
    private EngineResult finalResult;

    /** 本轮是否已经结束（收到结束行或显式标记）。 */
    private boolean finished;

    /** 清空并准备新一轮搜索。 */
    public void reset() {
        infos.clear();
        bareMoves.clear();
        finalMove = null;
        finalRaw = null;
        finalResult = null;
        finished = false;
    }

    /** 引擎用来表示「本局面没有合法着法」的标记：UCI {@code (none)}、Rapfi/Piskvork {@code 0000}。 */
    public static boolean isNoLegalMoveToken(String move) {
        if (move == null) {
            return false;
        }
        String trimmed = move.trim();
        return "(none)".equalsIgnoreCase(trimmed)
                || "none".equalsIgnoreCase(trimmed)
                || "0000".equals(trimmed);
    }

    /** 结束行不会带来的序号（未给序号）归到槽位 1，避免结果被丢掉。 */
    public static int normalizeIndex(int rawIndex) {
        return rawIndex == EngineResult.UNKNOWN ? 1 : Math.max(1, rawIndex);
    }

    /** 是否为「无实质内容」的行：没有深度、没有分值、没有 PV，只有一个着法。 */
    public static boolean isBare(EngineResult result) {
        return result != null
                && result.depth() == EngineResult.UNKNOWN
                && result.scoreKind() == EngineResult.ScoreKind.NONE
                && result.principalVariation().isEmpty();
    }

    /**
     * 聚合一条引擎上报。
     *
     * @return 归到的 multiPv 序号；{@code result} 为 {@code null} 时返回 -1
     */
    public int merge(EngineResult result) {
        if (result == null) {
            return -1;
        }
        if (result.finalResult()) {
            // 结束行：只记最终着法，不参与候选聚合（见类注释）
            finalResult = result;
            finalRaw = result.bestMove();
            // (none) / 0000 不是坐标，是「没有合法着法」的标记，不能当落点显示
            String raw = finalRaw == null ? "" : finalRaw.trim();
            finalMove = (raw.isEmpty() || isNoLegalMoveToken(raw)) ? null : raw;
            return normalizeIndex(result.multiPvIndex());
        }
        int index = normalizeIndex(result.multiPvIndex());
        if (isBare(result)) {
            if (result.bestMove() != null && !result.bestMove().isEmpty()) {
                bareMoves.put(index, result.bestMove());
            }
            if (!infos.containsKey(index)) {
                infos.put(index, result);
            }
            return index;
        }
        EngineResult existing = infos.get(index);
        boolean accept = existing == null
                || (result.depth() != EngineResult.UNKNOWN && result.depth() >= existing.depth());
        if (accept) {
            infos.put(index, result);
        }
        return index;
    }

    /** 标记本轮结束（界面进入「最终」状态）。 */
    public void markFinished() {
        finished = true;
    }

    public boolean finished() {
        return finished;
    }

    /** 没有任何候选、也没有结束行。 */
    public boolean isEmpty() {
        return infos.isEmpty() && finalResult == null;
    }

    /** 已收到的候选序号，升序。 */
    public List<Integer> indices() {
        List<Integer> keys = new ArrayList<>(infos.keySet());
        Collections.sort(keys);
        return keys;
    }

    public int candidateCount() {
        return infos.size();
    }

    /** @return 该序号的 info 行；只有裸坐标时可能是只有着法的结果；没有则 {@code null} */
    public EngineResult candidate(int index) {
        return infos.get(index);
    }

    /** 该序号当前显示的着法：裸坐标优先，其次自身 bestMove，最后 PV 首着。 */
    public String moveOf(int index) {
        String bare = bareMoves.get(index);
        if (bare != null && !bare.isEmpty()) {
            return bare;
        }
        EngineResult r = infos.get(index);
        if (r == null) {
            return null;
        }
        if (r.bestMove() != null && !r.bestMove().isEmpty()) {
            return r.bestMove();
        }
        if (!r.principalVariation().isEmpty()) {
            return r.principalVariation().get(0);
        }
        return null;
    }

    /** 首选着法：只来自索引 1。 */
    public String firstMove() {
        return moveOf(1);
    }

    public MoveSource firstMoveSource() {
        if (firstMove() == null) {
            return MoveSource.NONE;
        }
        String bare = bareMoves.get(1);
        if (bare != null && !bare.isEmpty()) {
            return MoveSource.BEST_MOVE;
        }
        EngineResult r = infos.get(1);
        if (r != null && r.bestMove() != null && !r.bestMove().isEmpty()) {
            return MoveSource.BEST_MOVE;
        }
        return MoveSource.PV_FIRST;
    }

    /** 候选 1 的 PV 首着（不含裸坐标行）。用于核对最终着法是否与 PV 一致。 */
    public String firstPvMove() {
        EngineResult r = infos.get(1);
        if (r == null || r.principalVariation().isEmpty()) {
            return null;
        }
        return r.principalVariation().get(0);
    }

    // —— 候选 1 的字段（进度显示用） ——

    public int firstDepth() {
        EngineResult r = infos.get(1);
        return r == null ? EngineResult.UNKNOWN : r.depth();
    }

    public int firstSelDepth() {
        EngineResult r = infos.get(1);
        return r == null ? EngineResult.UNKNOWN : r.selDepth();
    }

    public String firstScoreText() {
        EngineResult r = infos.get(1);
        return r == null ? "—" : r.scoreText();
    }

    public boolean firstHasScore() {
        EngineResult r = infos.get(1);
        return r != null && r.scoreKind() != EngineResult.ScoreKind.NONE
                && r.scoreValue() != EngineResult.UNKNOWN;
    }

    // —— 最终着法 ——

    public String finalMove() {
        return finalMove;
    }

    public boolean hasFinalMove() {
        return finalMove != null;
    }

    /** 结束行原文的着法标记（可能是 {@code (none)}、{@code 0000}）；没有结束行时为 {@code null}。 */
    public String finalRawMove() {
        return finalRaw;
    }

    /** 结束行是否明确表示「本局面没有合法着法」。 */
    public boolean finalWasNoLegalMove() {
        return finalResult != null && isNoLegalMoveToken(finalRaw);
    }

    /** 结束行自己是不是裸坐标行（Rapfi 的落子行就是这种）。 */
    public boolean finalIsBare() {
        return finalResult != null && isBare(finalResult);
    }

    public boolean finalHasPv() {
        return firstPvMove() != null;
    }

    /**
     * 最终着法是否与候选 1 的 PV 首着一致。
     *
     * <p>只有为真时，候选 1 的深度/分值才可以贴着最终着法显示；
     * 不一致或根本没有 PV 时必须说清「上一次 PV 的数字不适用于这个着法」。
     */
    public boolean finalMatchesPvFirst() {
        String pv = firstPvMove();
        return finalMove != null && pv != null && pv.equals(finalMove);
    }

    /** 最终阶段的深度/分值来源：结束行自带的字段优先，否则退回候选 1。 */
    private EngineResult finalNumberSource() {
        if (finalResult != null && !isBare(finalResult)) {
            return finalResult;
        }
        return infos.get(1);
    }

    public int finalDepth() {
        EngineResult r = finalNumberSource();
        return r == null ? EngineResult.UNKNOWN : r.depth();
    }

    public int finalSelDepth() {
        EngineResult r = finalNumberSource();
        return r == null ? EngineResult.UNKNOWN : r.selDepth();
    }

    public String finalScoreText() {
        EngineResult r = finalNumberSource();
        return r == null ? "—" : r.scoreText();
    }
}