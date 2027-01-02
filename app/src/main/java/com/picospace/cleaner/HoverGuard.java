package com.picospace.cleaner;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

/**
 * Keeps non-interactive views out of pointer / gaze focus and hover highlight.
 *
 * <p>The spatial platform derives per-view hover/focus behaviour from view properties such as
 * clickability and focusability. Plain labels, cards, charts and scroll containers are not
 * clickable, so we clear focusability and the default focus highlight from them; only clickable
 * controls (and text inputs) keep interactive behaviour and highlight. Every setter is guarded so
 * a pass is a no-op when the view is already clean and never schedules another layout loop.</p>
 */
final class HoverGuard {
    private HoverGuard() {}

    static void apply(View root) {
        if (root == null) return;
        if (root.getDefaultFocusHighlightEnabled()) root.setDefaultFocusHighlightEnabled(false);
        boolean interactive = root.isClickable() || root.isLongClickable() || root instanceof EditText;
        if (!interactive) {
            if (root.isFocusableInTouchMode()) root.setFocusableInTouchMode(false);
            if (root.isFocusable()) root.setFocusable(false);
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0, n = group.getChildCount(); i < n; i++) {
                apply(group.getChildAt(i));
            }
        }
    }
}
