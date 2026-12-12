package com.qiyi.board.view;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.view.ViewGroup;
import android.widget.TextView;
import com.qiyi.board.R;
import com.qiyi.board.settings.SearchSettings;

/** Owns the visual hierarchy only. Theme changes never touch the board or search session. */
public final class TableChrome {
    private final Activity host;
    private final TextView budget;
    private final ProgressBar activity;
    private final View details;
    private final float density;

    public TableChrome(Activity host) {
        this.host = host;
        density = host.getResources().getDisplayMetrics().density;
        budget = host.findViewById(R.id.text_budget);
        activity = host.findViewById(R.id.search_activity);
        details = host.findViewById(R.id.scroll_result);
    }

    public boolean expanded() { return details.getVisibility() == View.VISIBLE; }

    private int columnWidth;
    public boolean wide() { return columnWidth > 0; }

    /** Move only the frame, never recreate the board, controls or analysis session. */
    public void adapt(float aspect, Runnable restoreSize) {
        LinearLayout root = host.findViewById(R.id.root_layout);
        LinearLayout column = host.findViewById(R.id.control_column);
        View frame = host.findViewById(R.id.board_frame);
        LinearLayout stack = (LinearLayout) frame.getParent();
        int index = stack.indexOfChild(frame);
        LinearLayout.LayoutParams portrait = new LinearLayout.LayoutParams(
                (LinearLayout.LayoutParams) frame.getLayoutParams());
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int next = TableSize.boardColumn(r - l - v.getPaddingLeft() - v.getPaddingRight(),
                    b - t - v.getPaddingTop() - v.getPaddingBottom(), density, aspect);
            if (next == columnWidth) return;
            columnWidth = next;
            // Never reparent while Android is iterating children during a layout pass.
            root.post(() -> {
                if (next != columnWidth || host.isDestroyed()) return;
                if (wide()) {
                    if (frame.getParent() == stack) stack.removeView(frame);
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(next, ViewGroup.LayoutParams.MATCH_PARENT);
                    if (frame.getParent() == null) root.addView(frame, 0, p);
                    else frame.setLayoutParams(p);
                    column.setPaddingRelative(Math.round(10 * density), 0, 0, 0);
                    restoreSize.run();
                } else if (frame.getParent() == root) {
                    root.removeView(frame);
                    stack.addView(frame, index, new LinearLayout.LayoutParams(portrait));
                    column.setPaddingRelative(0, 0, 0, 0);
                    restoreSize.run();
                }
            });
        });
    }

    public void updateBudget(SearchSettings settings) {
        String mode = settings.mode() == SearchSettings.Mode.DEPTH
                ? host.getString(R.string.budget_depth, settings.depth())
                : host.getString(R.string.budget_time, settings.moveTimeMs());
        budget.setText(host.getString(R.string.budget_summary, mode, settings.multiPv(), settings.threads()));
    }

    public void searching(boolean running) {
        activity.setVisibility(running ? View.VISIBLE : View.INVISIBLE);
    }

    public void apply(boolean dark, int gameTool, int modeId, int secondaryId) {
        int ink = host.getColor(dark ? R.color.night_ink : R.color.day_ink);
        int accent = host.getColor(dark ? R.color.night_accent : R.color.day_accent);
        int card = host.getColor(dark ? R.color.night_card : R.color.day_card);
        int soft = host.getColor(dark ? R.color.night_soft : R.color.day_soft);
        int muted = host.getColor(dark ? R.color.night_muted : R.color.day_muted);
        int onAccent = host.getColor(dark ? R.color.night_table : R.color.day_card);
        host.findViewById(R.id.panel_result).setBackground(surface(card, 18));
        host.findViewById(R.id.move_tools).setBackground(surface(card, 14));
        host.findViewById(R.id.action_dock).setBackground(surface(card, 18));
        host.findViewById(R.id.position_status).setBackground(surface(soft, 12));
        TextView seal = host.findViewById(R.id.text_seal);
        seal.setTextColor(onAccent);
        seal.setBackground(surface(accent, 9));
        for (int id : new int[]{R.id.btn_undo, R.id.btn_flip, R.id.btn_palette_toggle, gameTool}) {
            TextView tool = host.findViewById(id);
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(tool, ColorStateList.valueOf(accent));
            tool.setTextColor(ink);
        }
        for (int id : new int[]{R.id.btn_theme, R.id.btn_toggle_result}) {
            TextView button = host.findViewById(id);
            button.setBackgroundTintList(null);
            button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20000000), surface(soft, 12), null));
            button.setTextColor(accent);
        }
        ((TextView) host.findViewById(modeId)).setTextColor(accent);
        ((TextView) host.findViewById(secondaryId)).setTextColor(muted);
        budget.setTextColor(muted);
        activity.setIndeterminateTintList(ColorStateList.valueOf(accent));
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(density * radius);
        return d;
    }
}
