package com.yamada.embypocket;

import android.content.Context;
import android.os.Build;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared television sizing, focus and IME helpers for the server, line and danmaku
 * configuration pages. Business rules stay in those pages; this class only makes the
 * ten-foot form usable without a pointer or a hardware keyboard.
 */
final class TvConfigUi {
    private TvConfigUi() {}

    static boolean tv(Context context) {
        return TvUi.isTv(context);
    }

    /** Phone keeps the theme font multiplier; television gets an explicit readable size. */
    static float textSize(Context context, float phoneSp, float televisionSp) {
        if (tv(context)) return televisionSp;
        float scale = Theme.get().style.fontScale;
        return phoneSp * Math.max(.8f, Math.min(1.35f, scale));
    }

    static int rowHeight(Context context, int phoneDp, int televisionDp) {
        return Ui.dp(context, tv(context) ? televisionDp : phoneDp);
    }

    /**
     * Horizontal page padding for this page's real measured width, not the display width.
     * The television shell puts the page beside a rail, so screen width would overshoot.
     */
    static int pagePad(Context context, int containerWidth) {
        int width = Math.max(0, containerWidth);
        if (tv(context)) return TvLayout.pagePadding(context, width);
        return Math.max(Ui.dp(context, 18), Ui.pagePad(context)) + LayoutConfig.sideInset(context, width);
    }

    static void focusable(View view) {
        if (view == null) return;
        view.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) view.setDefaultFocusHighlightEnabled(false);
    }

    /**
     * Give every focusable descendant a stable id and a vertical chain in visual order.
     * Full-width couch rows do not need left/right travel, so those directions stay put.
     */
    static void linkTree(View root) {
        if (!(root instanceof ViewGroup)) return;
        List<View> list = new ArrayList<>();
        collect((ViewGroup) root, list);
        if (list.isEmpty()) return;
        for (int i = 0; i < list.size(); i++) {
            View view = list.get(i);
            if (view.getId() == View.NO_ID) view.setId(View.generateViewId());
            int id = view.getId();
            view.setNextFocusLeftId(id);
            view.setNextFocusRightId(id);
            view.setNextFocusUpId(i == 0 ? id : list.get(i - 1).getId());
            view.setNextFocusDownId(i == list.size() - 1 ? id : list.get(i + 1).getId());
        }
    }

    private static void collect(ViewGroup group, List<View> out) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child.isFocusable() && child.isEnabled()) out.add(child);
            if (child instanceof ViewGroup) collect((ViewGroup) child, out);
        }
    }

    static boolean focusFirst(View root) {
        if (root == null) return false;
        ArrayList<View> focusables = root.getFocusables(View.FOCUS_FORWARD);
        for (View view : focusables) {
            if (view.isShown() && view.isEnabled() && view.getWidth() > 0) return view.requestFocus();
        }
        for (View view : focusables) {
            if (view.isShown() && view.isEnabled()) return view.requestFocus();
        }
        return false;
    }

    static View findByTag(View root, String tag) {
        if (root == null || tag == null) return null;
        if (tag.equals(root.getTag())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findByTag(group.getChildAt(i), tag);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Walk up from the currently focused view to the nearest view carrying a string tag. */
    static String focusedTag(View focused, String prefix) {
        View node = focused;
        while (node != null) {
            Object tag = node.getTag();
            if (tag instanceof String && ((String) tag).startsWith(prefix)) return (String) tag;
            android.view.ViewParent parent = node.getParent();
            node = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    static void showIme(final EditText field) {
        if (field == null || !tv(field.getContext())) return;
        field.post(() -> {
            try {
                InputMethodManager ime = (InputMethodManager) field.getContext()
                        .getSystemService(Context.INPUT_METHOD_SERVICE);
                if (ime != null) ime.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
            } catch (Throwable ignored) {}
        });
    }

    static void hideIme(View view) {
        if (view == null || view.getWindowToken() == null) return;
        try {
            InputMethodManager ime = (InputMethodManager) view.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (ime != null) ime.hideSoftInputFromWindow(view.getWindowToken(), 0);
        } catch (Throwable ignored) {}
    }

    /**
     * Television text fields open the system IME when focused and close it on the remote's
     * NEXT/DONE key. The next control is focused explicitly, because the platform's default
     * focus search can leave the form when the IME is dismissed.
     */
    static void imeNext(final EditText field, final View next) {
        ime(field, next, false);
    }

    static void imeSubmit(final EditText field, final View action) {
        ime(field, action, true);
    }

    private static void ime(final EditText field, final View next, final boolean submit) {
        if (field == null || !tv(field.getContext())) return;
        field.setImeOptions((submit ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT)
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener((view, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_NEXT || enter) {
                hideIme(field);
                if (next != null) {
                    next.requestFocus();
                    if (submit) next.performClick();
                }
                return true;
            }
            return false;
        });
        field.setOnFocusChangeListener((view, focused) -> {
            if (focused) showIme(field);
        });
    }

    /** One field treatment for every configuration form. */
    static void field(EditText field, float phoneSp, float televisionSp) {
        if (field == null) return;
        field.setTextSize(textSize(field.getContext(), phoneSp, televisionSp));
        if (tv(field.getContext())) field.setMinHeight(Ui.dp(field.getContext(), 56));
    }
}
