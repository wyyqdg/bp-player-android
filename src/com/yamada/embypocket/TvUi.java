package com.yamada.embypocket;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Minimal Android-TV layer for a plain-View app: D-pad focusability, a visible focus
 * ring and a slight focus scale, plus first-focus on entry. No Leanback/Compose
 * dependency, so the same APK still behaves like the phone build on touch devices.
 *
 * Reference direction: Lumy Player (View + no Leanback) and the focus rules used by
 * Jellyfin/Wholphin TV clients: every actionable card is reachable by DPAD, focused
 * cards zoom slightly, and the ring is drawn above content instead of replacing the
 * existing foreground/ripple.
 */
final class TvUi {
    private static final Map<View, Boolean> READY = new WeakHashMap<>();
    private static final Map<View, FocusState> RINGS = new WeakHashMap<>();
    private static final class FocusState {
        final Drawable original;
        Drawable combined;
        FocusState(Drawable original) { this.original = original; }
    }
    private TvUi() {}

    /** This repository publishes one Android TV product; no phone-layout detection branch. */
    static boolean isTv(Context c) { return com.yamada.embypocket.BuildConfig.TV_ONLY; }

    /** Call right after setContentView in every Activity that should work on TV. */
    static void install(final Activity a) {
        if (a == null || !isTv(a)) return;
        try {
            a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Throwable ignored) {}
        final View root = a.getWindow().getDecorView();
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                try { decorate(root); } catch (Throwable ignored) {}
            }
        });
        root.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    decorate(root);
                    if (root.findFocus() == null) focusFirst(root);
                } catch (Throwable ignored) {}
            }
        }, 350);
    }

    /** Walk the tree and make every clickable leaf/row reachable and visible on focus. */
    static void decorate(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        if (!(v instanceof EditText) && (v.isClickable() || v.hasOnClickListeners()) && !READY.containsKey(v)) {
            READY.put(v, Boolean.TRUE);
            v.setFocusable(true);
            if (Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
            // Never replace a listener a widget installed for itself: HomePage's poster paints
            // its own focus frame (its rounded clip would swallow the shared ring).
            if (v.getOnFocusChangeListener() == null) {
                v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override public void onFocusChange(View view, boolean focused) {
                        try { paintFocus(view, focused); } catch (Throwable ignored) {}
                    }
                });
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) decorate(g.getChildAt(i));
        }
    }

    /** One theme-driven capsule treatment shared by TV navigation and action controls. */
    static void paintCapsule(View view, ImageView icon, android.widget.TextView label,
                             boolean focused, boolean selected) {
        if (view == null) return;
        Context c = view.getContext();
        Theme theme = Theme.get();
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        int shortSide=Math.min(view.getWidth(),view.getHeight());
        float radius=shortSide>0?Math.min(Ui.dp(c,theme.pillRadius),shortSide/2f):Ui.dp(c,28);
        shape.setCornerRadius(radius);
        if (selected) {
            shape.setColor(theme.accent);
            shape.setStroke(Math.max(2, Ui.dp(c, 2)), theme.accent);
        } else if (focused) {
            shape.setColor(theme.card);
            shape.setStroke(Math.max(2, Ui.dp(c, 2)), theme.accent);
        } else {
            shape.setColor(Ui.alpha(theme.card,.72f));
            shape.setStroke(Math.max(1,Ui.dp(c,1)),theme.line);
        }
        view.setBackground(shape);
        // accentText is a subdued label colour for tinted containers, not guaranteed to
        // contrast against the fully filled accent used by a selected capsule.
        int ink = selected ? UiStyle.colorContrast(theme.accent) : (focused ? theme.text : theme.textDim);
        if (icon != null) {
            icon.setColorFilter(ink);
            icon.setAlpha(selected || focused ? 1f : 0.82f);
        }
        if (label != null) label.setTextColor(ink);
    }

    private static void paintFocus(View v, boolean focused) {
        if (focused) {
            FocusState state = RINGS.get(v);
            if (state == null || v.getForeground() != state.combined) {
                state = new FocusState(v.getForeground());
                RINGS.put(v, state);
            }
            state.combined = withRing(state.original, focusRing(v));
            v.setForeground(state.combined);
        } else {
            FocusState state = RINGS.remove(v);
            if (state != null && v.getForeground() == state.combined) v.setForeground(state.original);
        }
        float scale = focused ? focusScale(v) : 1f;
        if (NavIconMotion.enabled(Theme.get().style)) {
            v.animate().scaleX(scale).scaleY(scale).setDuration(130).start();
        } else {
            v.animate().cancel();v.setScaleX(scale);v.setScaleY(scale);
        }
    }

    private static Drawable withRing(Drawable original, Drawable ring) {
        return original == null ? ring : new android.graphics.drawable.LayerDrawable(new Drawable[]{original, ring});
    }

    /**
     * Focus scale by size: a poster zooms a little, a full-width row or a wide button does
     * not, because a 6% blow-up on something the width of the screen just overlaps its
     * neighbours and clips at the page edge.
     */
    static float focusScale(View v) {
        int w = v == null ? 0 : v.getWidth();
        if (w > 0 && w >= Ui.dp(v.getContext(), 360)) return 1.02f;
        return 1.06f;
    }

    /** Put the scale back after a press, without changing the focus ring. */
    static void restoreScale(View v) {
        if (v == null) return;
        float s = v.isFocused() ? focusScale(v) : 1f;
        v.animate().scaleX(s).scaleY(s).setDuration(110).start();
    }

    /**
     * A ring that follows the control's own shape: a capsule button gets a capsule outline,
     * a rounded card gets a rounded outline. A fixed 14dp ring on a 99dp pill looked like a
     * box drawn on top of it. The stroke colour also flips to the contrast ink when the
     * control is filled with the accent, because an accent ring on an accent button is
     * invisible - the phone build never shows that because its pressed state is a ripple.
     */
    private static Drawable focusRing(View v) {
        Context c = v.getContext();
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(Color.TRANSPARENT);
        g.setCornerRadius(cornerRadiusPx(v));
        g.setStroke(Math.max(2, Ui.dp(c, 3)), ringColor(v));
        return g;
    }

    private static float cornerRadiusPx(View v) {
        Context c = v.getContext();
        int h = v.getHeight(), w = v.getWidth();
        float r = cornerOf(v.getBackground());
        if (r <= 0 && GlassButton.isGlass(v)) r = GlassButton.effectiveRadiusPx(v);
        if (r <= 0 && h > 0 && h <= Ui.dp(c, 56) && w >= h * 2) r = h / 2f;
        if (r <= 0) r = Ui.dp(c, 14);
        if (h > 0) r = Math.min(r, h / 2f);
        return r;
    }

    private static float cornerOf(Drawable d) {
        try {
            if (d instanceof GradientDrawable) {
                if (Build.VERSION.SDK_INT >= 24) {
                    float cr = ((GradientDrawable) d).getCornerRadius();
                    if (cr > 0) return cr;
                }
                return 0;
            }
            if (d instanceof android.graphics.drawable.RippleDrawable) {
                return cornerOf(((android.graphics.drawable.RippleDrawable) d).getDrawable(0));
            }
            if (d instanceof android.graphics.drawable.LayerDrawable) {
                android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
                float best = 0;
                for (int i = 0; i < l.getNumberOfLayers(); i++) {
                    float r = cornerOf(l.getDrawable(i));
                    if (r > best) best = r;
                }
                return best;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int ringColor(View v) {
        Integer fill = fillOf(v.getBackground());
        if (fill != null && fill == Ui.ACCENT) return UiStyle.colorContrast(Ui.ACCENT);
        return Ui.ACCENT;
    }

    private static Integer fillOf(Drawable d) {
        try {
            if (d == null) return null;
            if (d instanceof GradientDrawable) {
                if (Build.VERSION.SDK_INT < 24) return null;
                android.content.res.ColorStateList cs = ((GradientDrawable) d).getColor();
                return cs == null ? null : cs.getDefaultColor();
            }
            if (d instanceof android.graphics.drawable.RippleDrawable) {
                return fillOf(((android.graphics.drawable.RippleDrawable) d).getDrawable(0));
            }
            if (d instanceof android.graphics.drawable.LayerDrawable) {
                android.graphics.drawable.LayerDrawable l = (android.graphics.drawable.LayerDrawable) d;
                Integer solid = null;
                for (int i = 0; i < l.getNumberOfLayers(); i++) {
                    Integer c = fillOf(l.getDrawable(i));
                    if (c != null && (c >>> 24) > 0x80) solid = c;
                }
                return solid;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static boolean focusFirst(View root) {
        if (root == null) return false;
        // On the television shell the rail is the entry point: land on its first tab,
        // not on whichever clickable happens to sit leftmost in the tree.
        TvRail rail = findRail(root);
        if (rail != null) {
            View target = rail.firstFocusable();
            if (target != null && target.requestFocus()) return true;
        }
        return focusFirstInner(root);
    }

    private static boolean focusFirstInner(View root) {
        if (root == null) return false;
        if (root.isFocusable() && root.isShown()) return root.requestFocus();
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (focusFirstInner(g.getChildAt(i))) return true;
            }
        }
        return false;
    }

    /**
     * Rebuild the rings currently on screen after the palette changed: the stroke colour is
     * captured when a view takes focus, so a themed switch would otherwise leave the old
     * accent outline on the focused card or button.
     */
    static void refreshRings(View root) {
        if (root == null) return;
        FocusState state = RINGS.get(root);
        if (state != null && root.isFocused()) {
            // A page may repaint its selected-state foreground while retaining focus.
            if (root.getForeground() != state.combined) {
                state = new FocusState(root.getForeground());
                RINGS.put(root, state);
            }
            state.combined = withRing(state.original, focusRing(root));
            root.setForeground(state.combined);
        }
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) refreshRings(g.getChildAt(i));
        }
    }

    private static TvRail findRail(View v) {
        if (v == null) return null;
        if (v instanceof TvRail) return (TvRail) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TvRail found = findRail(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
