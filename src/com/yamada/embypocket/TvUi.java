package com.yamada.embypocket;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.EditText;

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
    private static final Map<View, Drawable> RINGS = new WeakHashMap<>();
    private static Boolean cachedTv;

    private TvUi() {}

    static boolean isTv(Context c) {
        if (c == null) return false;
        if (cachedTv != null) return cachedTv;
        boolean tv;
        try {
            // The television package (.tv) is always television, whatever the device claims.
            // Install the TV APK on a phone or a phone-shaped emulator and it must still lay
            // itself out for a couch and a D-pad, not for a thumb. This is also what makes a
            // plain Android 9 test box usable for verifying the TV shell.
            String pkg = c.getPackageName();
            if (pkg != null && pkg.endsWith(".tv")) {
                cachedTv = true;
                return true;
            }
            Configuration cfg = c.getResources().getConfiguration();
            tv = (cfg.uiMode & Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION;
            if (!tv) {
                PackageManager pm = c.getPackageManager();
                tv = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                        || pm.hasSystemFeature("android.hardware.type.television")
                        // AOSP boxes often ship without the Leanback feature and without touch.
                        || !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
            }
        } catch (Throwable t) {
            tv = false;
        }
        cachedTv = tv;
        return tv;
    }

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
                    focusFirst(root);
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

    private static void paintFocus(View v, boolean focused) {
        if (focused) {
            Drawable ring = focusRing(v);
            RINGS.put(v, ring);
            // Foreground instead of a ViewOverlay: cards clip to their rounded outline, and an
            // overlay ring is clipped away with them (the focus frame then becomes invisible).
            v.setForeground(ring);
            float scale = focusScale(v);
            v.animate().scaleX(scale).scaleY(scale).setDuration(130).start();
        } else {
            Drawable ring = RINGS.remove(v);
            if (ring != null && v.getForeground() == ring) v.setForeground(null);
            v.animate().scaleX(1f).scaleY(1f).setDuration(130).start();
        }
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
