package com.yamada.embypocket;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;

/**
 * Theme-driven translucent destination capsule for the horizontal TV bar.
 *
 * The capsule travels along X, stretches a little while it moves, and is drawn from the
 * selected row's live bounds so a re-layout never leaves a stale pixel behind. Paints, path,
 * bounds and the gradient are reused between frames; drawing does not allocate.
 */
final class TvNavSelection {
    private final ViewGroup rail;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Rect targetBounds = new Rect();
    private View selected;
    private ValueAnimator motion;
    // NaN means resting: read the row's live center instead of keeping a stale pixel position.
    private float center = Float.NaN;
    private float stretch;
    private int layoutWidth = -1, layoutHeight = -1;
    private int shaderWidth = -1, shaderAccent;
    private boolean shaderDay;
    private long shaderRevision = -1;
    private LinearGradient gradient;

    TvNavSelection(ViewGroup rail) {
        this.rail = rail;
        fill.setStyle(Paint.Style.FILL);
        rim.setStyle(Paint.Style.STROKE);
    }

    void setSelected(View next) {
        if (next == selected) {
            layoutChanged();
            if (!NavIconMotion.enabled(Theme.get().style) || !rail.isAttachedToWindow()) release();
            rail.invalidate();
            return;
        }
        float start = center;
        if (Float.isNaN(start) && selected != null) start = mid(selected);
        release();
        selected = next;
        rememberLayout();
        if (next == null || next.getWidth() == 0) { rail.invalidate(); return; }
        final float end = mid(next);
        StyleTokens style = Theme.get().style;
        if (Float.isNaN(start) || !NavIconMotion.enabled(style) || !rail.isAttachedToWindow()
                || Math.abs(end - start) < 1f) {
            rail.invalidate();
            return;
        }
        final float animationStart = start;
        final float distance = end - animationStart;
        center = animationStart;
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(NavIconMotion.duration(480f, style));
        motion.setInterpolator(new LinearInterpolator());
        motion.addUpdateListener(a -> {
            if (a != motion) return;
            if (!NavIconMotion.enabled(Theme.get().style) || !rail.isAttachedToWindow()) {
                release();
                rail.invalidate();
                return;
            }
            float t = a.getAnimatedFraction();
            float travel = Math.min(1f, t / .72f);
            float eased = 1f + (travel - 1f) * (travel - 1f) * (2.02f * (travel - 1f) + 1.02f);
            center = t >= 1f ? Float.NaN : animationStart + distance * eased;
            stretch = t >= 1f ? 0f : (float) Math.sin(Math.PI * t)
                    * Math.min(1f, Math.abs(distance) / Math.max(1f, rail.getWidth() * .25f));
            rail.invalidate();
        });
        motion.start();
    }

    private static float mid(View target) { return target.getLeft() + target.getWidth() * .5f; }

    /** A resize/relayout invalidates an in-flight destination as well as the resting center. */
    void layoutChanged() {
        View target = selected;
        if (layoutWidth == rail.getWidth() && layoutHeight == rail.getHeight()
                && (target == null || (targetBounds.left == target.getLeft() && targetBounds.top == target.getTop()
                && targetBounds.right == target.getRight() && targetBounds.bottom == target.getBottom()))) return;
        release();
        rememberLayout();
        rail.invalidate();
    }

    private void rememberLayout() {
        layoutWidth = rail.getWidth();
        layoutHeight = rail.getHeight();
        if (selected == null) targetBounds.setEmpty();
        else targetBounds.set(selected.getLeft(), selected.getTop(), selected.getRight(), selected.getBottom());
    }

    void draw(Canvas canvas) {
        layoutChanged();
        Theme theme = Theme.get();
        if (motion != null && !NavIconMotion.enabled(theme.style)) release();
        View target = selected;
        if (target == null || target.getVisibility() != View.VISIBLE || rail.getWidth() <= 0
                || target.getWidth() <= 0 || target.getHeight() <= 0) return;
        float density = rail.getResources().getDisplayMetrics().density;
        float cx = Float.isNaN(center) ? mid(target) : center;
        float width = Math.max(1f, target.getWidth() - 4f * density + 9f * density * stretch);
        float top = target.getTop() + 2f * density;
        float bottom = target.getBottom() - 2f * density;
        if (bottom <= top) return;
        float left = cx - width * .5f, right = cx + width * .5f;
        if (right <= left) return;
        float radius = Math.min(Math.max(0f, theme.pillRadius * density),
                Math.min(width * .5f, (bottom - top) * .5f));
        ensureShader(theme);
        shape.reset();
        shape.addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW);
        fill.setShader(gradient);
        canvas.drawPath(shape, fill);
        float stroke = Math.max(1f, .7f * density);
        float inset = stroke * .5f;
        if (width <= stroke || bottom - top <= stroke) return;
        rim.setStrokeWidth(stroke);
        rim.setColor(Ui.alpha(theme.accentText, theme.day ? .28f : .20f));
        rim.setShader(null);
        canvas.drawRoundRect(left + inset, top + inset, right - inset, bottom - inset,
                Math.max(0f, radius - inset), Math.max(0f, radius - inset), rim);
    }

    private void ensureShader(Theme theme) {
        int width = rail.getWidth();
        long revision = Theme.revision();
        if (shaderWidth == width && shaderAccent == theme.accent && shaderDay == theme.day
                && shaderRevision == revision && gradient != null) return;
        shaderWidth = width;
        shaderAccent = theme.accent;
        shaderDay = theme.day;
        shaderRevision = revision;
        float alpha = theme.day ? .16f : .22f;
        gradient = new LinearGradient(0f, 0f, Math.max(1f, width), 0f,
                new int[] { Ui.alpha(theme.accent, alpha * .78f), Ui.alpha(theme.accent, alpha), Ui.alpha(theme.accent, alpha * .84f) },
                null, Shader.TileMode.CLAMP);
    }

    void release() {
        if (motion != null) { motion.cancel(); motion = null; }
        center = Float.NaN;
        stretch = 0f;
    }
}
