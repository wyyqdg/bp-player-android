package com.yamada.embypocket;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Page-local semantic focus and scroll retention. It never selects the shell's navigation rail. */
final class TvHomeFocus {
    private static final Map<View, String> KEYS = new WeakHashMap<>();
    private static final Map<View, WeakReference<State>> RESTORES = new WeakHashMap<>();
    private TvHomeFocus() {}
    private static State pending(View scope) {
        WeakReference<State> saved=RESTORES.get(scope);
        return saved==null?null:saved.get();
    }

    static void bind(View view, String key) {
        KEYS.put(view, key);
        if (view.getId() == View.NO_ID) view.setId(View.generateViewId());
    }

    static String keyOf(View view) {
        for(View current=view;current!=null;current=current.getParent() instanceof View?(View)current.getParent():null) {
            String key=KEYS.get(current);
            if(key!=null)return key;
        }
        return null;
    }

    static View findByKey(View root,String key) {
        if(root==null||key==null)return null;
        if(key.equals(KEYS.get(root))&&root.isFocusable()&&root.isEnabled()&&root.getVisibility()==View.VISIBLE)return root;
        if(root instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++) {
                View found=findByKey(group.getChildAt(i),key);
                if(found!=null)return found;
            }
        }
        return null;
    }

    static final class State {
        View focus, globalFocus;
        String key;
        int slot, scrollY;
        final Map<String, Integer> rails = new LinkedHashMap<>();
    }

    static State capture(View scope, ScrollView scroll) {
        if (scope == null || !TvUi.isTv(scope.getContext())) return null;
        State state = new State();
        state.focus = scope.findFocus();
        state.globalFocus = scope.getRootView().findFocus();
        state.scrollY = scroll == null ? 0 : scroll.getScrollY();
        List<View> targets = new ArrayList<>();
        collect(scope, targets, state.rails);
        for (View v = state.focus; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            if (KEYS.containsKey(v)) { state.key = KEYS.get(v); state.slot = targets.indexOf(v); break; }
            if (v == scope) break;
        }
        State pending = pending(scope);
        if (pending != null && ((state.key != null && state.key.equals(pending.key))
                || (state.focus == null && pending.focus == null && state.globalFocus == pending.globalFocus))) {
            state.rails.putAll(pending.rails);state.scrollY=pending.scrollY;
        }
        return state;
    }

    static void restore(View scope, ScrollView scroll, State state) {
        if (state == null) return;
        List<View> targets = new ArrayList<>();
        collect(scope, targets, null);
        View target = null;
        if (state.focus != null) {
            for (View v : targets) if (state.key != null && state.key.equals(KEYS.get(v))) { target = v; break; }
            if (target == null && !targets.isEmpty()) target = targets.get(Math.max(0, Math.min(state.slot, targets.size() - 1)));
            // Restore synchronously, before another remote key can move to a different page.
            if (target != null) target.requestFocus();
        }
        final View expected = state.focus == null ? state.globalFocus : target;
        RESTORES.put(scope, new WeakReference<>(state));
        final ViewTreeObserver observer=scope.getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if(observer.isAlive())observer.removeOnPreDrawListener(this);
                if(pending(scope)!=state)return true;
                RESTORES.remove(scope);
                // A later D-pad action wins; restore only after new children were measured.
                if(scope.isAttachedToWindow()&&scope.getRootView().findFocus()==expected) {
                    restoreRails(scope,state.rails);
                    if(scroll!=null)scroll.scrollTo(0,state.scrollY);
                }
                return true;
            }
        });
    }

    private static void collect(View view, List<View> targets, Map<String, Integer> rails) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        String key = KEYS.get(view);
        if (view instanceof HorizontalScrollView) {
            if (rails != null && key != null) rails.put(key, view.getScrollX());
        } else if (key != null && view.isFocusable()) {
            targets.add(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), targets, rails);
        }
    }

    private static void restoreRails(View view, Map<String, Integer> rails) {
        if (view instanceof HorizontalScrollView) {
            Integer x = rails.get(KEYS.get(view));
            if (x != null) view.scrollTo(x, 0);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) restoreRails(group.getChildAt(i), rails);
        }
    }

    static List<View> targets(View root) {
        List<View> out = new ArrayList<>();
        focusables(root, out);
        return out;
    }

    private static void focusables(View view, List<View> out) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        if (!(view instanceof HorizontalScrollView) && view.isFocusable() && view.isClickable()) {
            out.add(view);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) focusables(group.getChildAt(i), out);
        }
    }

    static void linkRows(List<List<View>> rows) {
        for (int i=rows.size()-1;i>=0;i--) if (rows.get(i).isEmpty()) rows.remove(i);
        for (List<View> row : rows) for (View card : row)
            if (card.getId() == View.NO_ID) card.setId(View.generateViewId());
        for (int r = 0; r < rows.size(); r++) {
            final int row = r;
            for (int c = 0; c < rows.get(r).size(); c++) {
                final int column = c;
                View card = rows.get(r).get(c);
                card.setNextFocusUpId(r == 0 ? View.NO_ID : nearest(card, rows.get(r - 1), c).getId());
                card.setNextFocusDownId(r + 1 == rows.size() ? View.NO_ID : nearest(card, rows.get(r + 1), c).getId());
                card.setOnKeyListener((v, code, event) -> {
                    boolean vertical=code==KeyEvent.KEYCODE_DPAD_DOWN||code==KeyEvent.KEYCODE_DPAD_UP;
                    if(!vertical)return false;
                    // Consume both halves of a remote key. Otherwise the platform handles its
                    // ACTION_UP after our semantic ACTION_DOWN move and jumps to another subtree.
                    if(event.getAction()==KeyEvent.ACTION_UP)return true;
                    if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
                    int next=code==KeyEvent.KEYCODE_DPAD_DOWN?row+1:row-1;
                    if(next<0){
                        View top=v.getRootView().findViewById(v.getNextFocusUpId());
                        if(top!=null&&top!=v&&top.isShown())top.requestFocus();
                        return true;
                    }
                    if(next>=rows.size())return true;
                    View target=nearest(v,rows.get(next),column);
                    target.requestFocus();
                    return true;
                });
            }
        }
    }

    private static View nearest(View source, List<View> row, int fallback) {
        if (source.getWidth() <= 0) return row.get(Math.min(fallback, row.size() - 1));
        int[] at = new int[2];
        source.getLocationOnScreen(at);
        int centre = at[0] + source.getWidth() / 2, distance = Integer.MAX_VALUE;
        View best = row.get(Math.min(fallback, row.size() - 1));
        for (View candidate : row) {
            if (candidate.getWidth() <= 0) continue;
            candidate.getLocationOnScreen(at);
            int delta = Math.abs(at[0] + candidate.getWidth() / 2 - centre);
            if (delta < distance) { best = candidate; distance = delta; }
        }
        return best;
    }
}
