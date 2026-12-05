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
        if (!(v instanceof EditText) && v.isClickable() && !READY.containsKey(v)) {
            READY.put(v, Boolean.TRUE);
            v.setFocusable(true);
            if (Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
            v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View view, boolean focused) {
                    try { paintFocus(view, focused); } catch (Throwable ignored) {}
                }
            });
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) decorate(g.getChildAt(i));
        }
    }

    private static void paintFocus(View v, boolean focused) {
        if (focused) {
            Drawable ring = RINGS.get(v);
            if (ring == null) {
                ring = ring(v.getContext());
                RINGS.put(v, ring);
            }
            ring.setBounds(0, 0, v.getWidth(), v.getHeight());
            if (ring.getCallback() == null) v.getOverlay().add(ring);
            v.animate().scaleX(1.06f).scaleY(1.06f).setDuration(130).start();
        } else {
            Drawable ring = RINGS.get(v);
            if (ring != null) v.getOverlay().remove(ring);
            v.animate().scaleX(1f).scaleY(1f).setDuration(130).start();
        }
    }

    private static Drawable ring(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(Color.TRANSPARENT);
        g.setCornerRadius(Ui.dp(c, 14));
        g.setStroke(Math.max(2, Ui.dp(c, 3)), Ui.ACCENT);
        return g;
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
