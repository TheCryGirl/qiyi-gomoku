package com.qiyi.board.engine;

import com.qiyi.board.model.Board;
import com.qiyi.board.model.BoardKind;
import com.qiyi.board.model.GomokuBoard;
import com.qiyi.board.model.GomokuRule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次搜索请求的完整输入。
 *
 * <p><b>防串局</b>：{@code requestToken} 在改棋盘、切棋种、停止搜索时自增，
 * 任何带旧 token 的回调都必须被丢弃（验收要求 6）。
 *
 * <p><b>两种模式的时间语义必须分开</b>：
 * <ul>
 *   <li>按时间（{@link #byDepth()} 为 false）：{@code moveTimeMillis} 就是引擎的思考预算，
 *       到点由<b>引擎自己</b>结束并给出结果。</li>
 *   <li>按深度（{@link #byDepth()} 为 true）：<b>没有隐藏的墙钟期限</b>。
 *       深度搜索由用户显式「停止」或引擎自己到达深度而结束。</li>
 * </ul>
 * 早期版本对两种模式都套了 {@code movetime + 5s} 的截止时间，等于按深度模式也被悄悄掐断，
 * 与「可调深度」的语义不符，已修正为只保留 {@link #watchdogMillis()} 这个防挂死兜底。
 */
public final class SearchRequest {

    /** 局面快照文本：象棋为 FEN，五子棋为本 App 约定的坐标串。 */
    private final String positionText;

    private final BoardKind boardKind;
    private final long requestToken;
    private final boolean byDepth;
    private final int depth;
    private final int moveTimeMillis;
    private final int threads;
    private final int hashMb;
    private final int multiPv;
    /** 五子棋规则快照，避免搜索过程中受全局易变状态影响。 */
    private final GomokuRule gomokuRule;
    /**
     * 兜底看门狗：只在「引擎彻底挂死」时强行收尾，单位毫秒；{@code 0} 表示不设。
     * 它是异常保护，<b>不是搜索预算</b>，不能在按深度模式下当截止时间使用。
     */
    private final long watchdogMillis;
    /** 换手前摆子：找最接近均衡的一手，后续由双方各自走强手。 */
    private final boolean balance;
    private final List<String> blockedMoves;

    private SearchRequest(Builder b) {
        this.positionText = b.positionText;
        this.boardKind = b.boardKind;
        this.requestToken = b.requestToken;
        this.byDepth = b.byDepth;
        this.depth = b.depth;
        this.moveTimeMillis = b.moveTimeMillis;
        this.threads = b.threads;
        this.hashMb = b.hashMb;
        this.multiPv = b.multiPv;
        this.gomokuRule = b.gomokuRule;
        this.watchdogMillis = b.watchdogMillis;
        this.balance = b.balance;
        this.blockedMoves = Collections.unmodifiableList(new ArrayList<>(b.blockedMoves));
    }

    public String positionText() {
        return positionText;
    }

    public BoardKind boardKind() {
        return boardKind;
    }

    public long requestToken() {
        return requestToken;
    }

    public boolean byDepth() {
        return byDepth;
    }

    public int depth() {
        return depth;
    }

    public int moveTimeMillis() {
        return moveTimeMillis;
    }

    public int threads() {
        return threads;
    }

    public int hashMb() {
        return hashMb;
    }

    public int multiPv() {
        return multiPv;
    }

    public GomokuRule gomokuRule() {
        return gomokuRule;
    }

    public int ruleCode() {
        return gomokuRule != null ? gomokuRule.rapfiRuleCode() : 0;
    }

    public long watchdogMillis() {
        return watchdogMillis;
    }

    /** 是否按平衡搜索（换手前尽量接近 50%）。 */
    public boolean balance() {
        return balance;
    }

    /** 本轮开局规则不允许的空点（Rapfi 坐标 x,y）。 */
    public List<String> blockedMoves() {
        return blockedMoves;
    }

    public static Builder builder(Board board, String positionText, long requestToken) {
        return new Builder(board, positionText, requestToken);
    }

    /** 请求构造器。 */
    public static final class Builder {
        private final String positionText;
        private final BoardKind boardKind;
        private final long requestToken;
        private boolean byDepth = true;
        private int depth = 12;
        private int moveTimeMillis = 3000;
        private int threads = 2;
        private int hashMb = 128;
        private int multiPv = 1;
        private GomokuRule gomokuRule;
        private long watchdogMillis;
        private boolean balance;
        private List<String> blockedMoves = Collections.emptyList();

        private Builder(Board board, String positionText, long requestToken) {
            if (board == null) {
                throw new IllegalArgumentException("board 不能为 null");
            }
            this.positionText = positionText;
            this.boardKind = board.kind();
            this.requestToken = requestToken;
            if (board instanceof GomokuBoard) {
                this.gomokuRule = ((GomokuBoard) board).rule();
            } else {
                this.gomokuRule = GomokuRule.FREESTYLE;
            }
        }

        public Builder byDepth(boolean value) {
            this.byDepth = value;
            return this;
        }

        public Builder depth(int value) {
            this.depth = value;
            return this;
        }

        public Builder moveTimeMillis(int value) {
            this.moveTimeMillis = value;
            return this;
        }

        public Builder threads(int value) {
            this.threads = value;
            return this;
        }

        public Builder hashMb(int value) {
            this.hashMb = value;
            return this;
        }

        public Builder multiPv(int value) {
            this.multiPv = value;
            return this;
        }

        public Builder gomokuRule(GomokuRule value) {
            this.gomokuRule = value != null ? value : GomokuRule.FREESTYLE;
            return this;
        }

        public Builder rule(GomokuRule value) {
            return gomokuRule(value);
        }

        public Builder watchdogMillis(long value) {
            this.watchdogMillis = value;
            return this;
        }

        public Builder balance(boolean value) {
            this.balance = value;
            return this;
        }

        public Builder blockedMoves(List<String> value) {
            this.blockedMoves = value;
            return this;
        }

        public SearchRequest build() {
            return new SearchRequest(this);
        }
    }
}
