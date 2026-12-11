package com.yamada.embypocket;

import android.view.View;
import android.widget.GridView;

import java.util.Map;
import java.util.WeakHashMap;

/** Semantic focus and scroll retention for the TV search grid. */
final class TvSearchFocus {
    private static final Map<View, String> KEYS = new WeakHashMap<>();

    private TvSearchFocus() {}

    static final class State {
        String key;
        boolean gridFocused;
        boolean cancelled;
        int position = -1;
        int first;
        int top;
    }

    static void bind(View view, String key) {
        if (view == null || key == null) return;
        KEYS.put(view, key);
        if (view.getId() == View.NO_ID) view.setId(View.generateViewId());
    }

    static String keyOf(View view) {
        for (View current = view; current != null; ) {
            String key = KEYS.get(current);
            if (key != null) return key;
            if (current.getParent() instanceof View) current = (View) current.getParent();
            else break;
        }
        return null;
    }

    static State capture(View scope, GridView grid) {
        if (scope == null || grid == null || !TvUi.isTv(scope.getContext())) return null;
        State state = new State();
        state.first = grid.getFirstVisiblePosition();
        View firstChild = grid.getChildAt(0);
        state.top = firstChild == null ? 0 : firstChild.getTop();
        View focus = scope.findFocus();
        if (focus == null || !inside(grid, focus)) return state;
        state.gridFocused = true;
        state.key = keyOf(focus);
        if (state.key != null) state.position = grid.getPositionForView(focus);
        return state;
    }

    static void restore(View scope, GridView grid, State state, int positionOfKey) {
        if (scope == null || grid == null || state == null) return;
        final int count = grid.getAdapter() == null ? 0 : grid.getAdapter().getCount();
        final int fallback = state.position >= 0
                ? Math.min(state.position, Math.max(0, count - 1))
                : state.gridFocused ? Math.max(0, Math.min(state.first, count - 1)) : -1;
        final int target = positionOfKey >= 0 ? positionOfKey : fallback;
        grid.post(new Runnable() {
            @Override public void run() {
                if (state.cancelled || !scope.isAttachedToWindow()) return;
                int size = grid.getAdapter() == null ? 0 : grid.getAdapter().getCount();
                if (size == 0) return;
                int first = Math.max(0, Math.min(state.first, size - 1));
                grid.setSelectionFromTop(first, state.top);
                if (!state.gridFocused) return;
                View focus = scope.findFocus();
                if (focus != null && !inside(grid, focus)) return;
                View wanted = find(grid, state.key);
                if (wanted != null) {
                    wanted.requestFocus();
                    return;
                }
                if (target < 0 || target >= size) return;
                grid.setSelection(target);
                grid.post(new Runnable() {
                    @Override public void run() {
                        if (state.cancelled || !scope.isAttachedToWindow()) return;
                        View now = scope.findFocus();
                        if (now != null && !inside(grid, now)) return;
                        View again = find(grid, state.key);
                        if (again == null) {
                            View child = grid.getChildAt(target - grid.getFirstVisiblePosition());
                            if (child != null && child.isFocusable()) again = child;
                        }
                        if (again != null) again.requestFocus();
                    }
                });
            }
        });
    }

    private static View find(View root, String key) {
        if (root == null || key == null) return null;
        if (key.equals(KEYS.get(root))) return root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), key);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean inside(View parent, View child) {
        for (View current = child; current != null; ) {
            if (current == parent) return true;
            if (current.getParent() instanceof View) current = (View) current.getParent();
            else return false;
        }
        return false;
    }
}
