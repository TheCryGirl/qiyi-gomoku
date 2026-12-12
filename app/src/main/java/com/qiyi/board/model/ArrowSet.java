package com.qiyi.board.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 棋盘上的箭头标注集合。UI 层通过 {@link BoardView} 之类的绘制方读取，
 * 引擎层通过 {@link #set} 写入 —— 这是「推荐着法箭头」的真实接口，
 * 未接入引擎时保持为空列表，不生成任何占位或伪造结果。
 */
public final class ArrowSet {

    /** 单次上报的箭头上限，避免异常数据把界面拖垮。 */
    public static final int MAX_ARROWS = 8;

    private final List<BoardArrow> arrows = new ArrayList<>();

    private final List<BoardArrow> readOnly = Collections.unmodifiableList(arrows);

    /** 监听绘制方；{@code null} 表示无监听。 */
    public interface Listener {
        void onArrowsChanged(ArrowSet set);
    }

    private Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 覆盖式设置箭头，超出 {@link #MAX_ARROWS} 的部分被忽略。 */
    public void set(List<BoardArrow> newArrows) {
        int size = 0;
        boolean same = true;
        if (newArrows != null) {
            for (BoardArrow a : newArrows) {
                if (a == null || size == MAX_ARROWS) break;
                if (size >= arrows.size() || !a.equals(arrows.get(size))) same = false;
                size++;
            }
        }
        if (same && size == arrows.size()) return;
        List<BoardArrow> next = size == 0 ? Collections.emptyList() : new ArrayList<>(newArrows.subList(0, size));
        arrows.clear();
        arrows.addAll(next);
        if (listener != null) {
            listener.onArrowsChanged(this);
        }
    }

    public void clear() {
        set(Collections.emptyList());
    }

    public int size() {
        return arrows.size();
    }

    public boolean isEmpty() {
        return arrows.isEmpty();
    }

    /** 只读视图。 */
    public List<BoardArrow> arrows() {
        return readOnly;
    }
}
