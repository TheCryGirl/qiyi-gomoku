package com.qiyi.board.result;

import com.qiyi.board.engine.EngineResult;
import com.qiyi.board.model.BoardKind;

/**
 * 连续分析的界面文字：标题里那一步「上轮预测」，以及结果区正文里的附加行。纯 Java，可直接单测。
 *
 * <h2>预测与一选不会同时当主角</h2>
 * 有预测时标题以预测开头（{@value #PREDICTION_LABEL}），正文说明它只是上一轮变化里的下一步、
 * <b>没有深度也没有评分</b>；本轮一选一到，{@link FollowSession#prediction()} 就变回
 * {@code null}，标题改由本轮的 {@link PickText#title} 说明。两套数字永远不会互相借用。
 *
 * <h2>同一局面重搜的历史</h2>
 * 上一轮的一选与已完成深度只有在「本轮还没给出一选」时才作为历史呈现，并且逐字标注
 * 「上一轮」—— 它是同一个局面上真跑出来的结果，不是推算，也不是给新局面的结论。
 */
public final class FollowText {

    /** 棋盘与标题上给续着的标记，必须与「本轮首选」区分开。 */
    public static final String PREDICTION_LABEL = "上轮预测";

    private FollowText() {
    }

    /**
     * 结果面板标题。
     *
     * @return 有预测或有上一轮历史时的标题；两者都没有时返回 {@code null}，
     *         由调用方退回 {@link PickText#title}
     */
    public static String title(FollowSession session, SearchPick pick, PickText.State state,
                               BoardKind kind, int rows, int cols, PickText.Labeler labeler) {
        String prediction = session.prediction();
        String roundWord = roundWord(pick, state, kind, rows, cols, labeler);
        if (prediction != null) {
            return PREDICTION_LABEL + " "
                    + PickText.shortMove(kind, prediction, rows, cols, labeler)
                    + " ｜ " + roundWord;
        }
        String previous = session.previousFirstMove();
        if (previous != null && !session.hasRoundFirstMove()) {
            return roundWord
                    + " ｜ 上一轮首选 " + PickText.shortMove(kind, previous, rows, cols, labeler)
                    + " ｜ 已完成深度 " + depthOnly(session.previousDepth());
        }
        return null;
    }

    /**
     * 结果面板正文的附加行（调用方接在 {@link PickText#panel} 之后）。
     *
     * @return 没有预测、没有历史、也没有在跟随时返回空串
     */
    public static String notes(FollowSession session, BoardKind kind, int rows, int cols,
                               PickText.Labeler labeler) {
        StringBuilder sb = new StringBuilder();
        String prediction = session.prediction();
        if (prediction != null) {
            sb.append(PREDICTION_LABEL).append(' ')
                    .append(PickText.moveText(kind, prediction, rows, cols, labeler))
                    .append("：上一轮变化里的下一步，只作预览 —— 没有深度、没有评分，"
                            + "也不是本轮一选");
        }
        String previous = session.previousFirstMove();
        if (previous != null && !session.hasRoundFirstMove()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append("上一轮（同一局面）：首选 ")
                    .append(PickText.moveText(kind, previous, rows, cols, labeler))
                    .append(" ｜ 已完成深度 ").append(depthOnly(session.previousDepth()))
                    .append(" —— 本轮尚未给出一选，先按上一轮参考");
        }
        if (session.active()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append("连续分析：跟随中 —— 你落下合法一步后自动分析新盘面；点「停止跟随」结束");
        }
        return sb.toString();
    }

    /** 本轮所处的阶段（预测存在时它就是标题的第二段）。 */
    private static String roundWord(SearchPick pick, PickText.State state, BoardKind kind,
                                    int rows, int cols, PickText.Labeler labeler) {
        switch (state) {
            case STOPPED:
                return "本轮已停止";
            case FINISHED:
                if (pick.finalWasNoLegalMove()) {
                    return "本轮无合法着法";
                }
                if (pick.hasFinalMove()) {
                    return "本轮最终 " + PickText.shortMove(kind, pick.finalMove(), rows, cols, labeler);
                }
                return "本轮结束（无最终着法）";
            default:
                if (pick.firstMove() != null) {
                    return "本轮首选 " + PickText.shortMove(kind, pick.firstMove(), rows, cols, labeler)
                            + " ｜ 深度 " + PickText.depthText(pick.firstDepth(), pick.firstSelDepth());
                }
                return "本轮分析中（尚无结果）";
        }
    }

    /** 单个深度值；没上报就是「—」，不推算。 */
    private static String depthOnly(int depth) {
        return depth == EngineResult.UNKNOWN ? "—" : String.valueOf(depth);
    }
}