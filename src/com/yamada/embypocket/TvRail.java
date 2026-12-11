package com.yamada.embypocket;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Top navigation bar for the television build.
 *
 * Six compact entries sit in one horizontal row, in a fixed order: the server switcher, the
 * four destinations and the search entry. Every entry keeps its Lucide glyph and its Chinese
 * label; narrow windows shrink the padding and the glyph instead of hiding the word. Selection
 * is a translucent accent pill, focus is a separate accent outline, and both use the theme ink
 * for tinted containers in day and night palettes.
 *
 * D-pad movement is owned by this view: left/right walk the six entries and stop at both ends,
 * up stays on the bar, and down always lands on the host's first real content control.
 */
final class TvRail extends LinearLayout {

    interface Host {
        void onTvTab(String tab);
        void onTvServerSwitcher();
        void onTvSearch();
    }

    static final String[] IDS = { "home", "fav", "servers", "settings" };
    static final String[] NAMES = { "首页", "观看", "服务器", "设置" };
    private static final int[] GLYPHS = { LucideNavGlyph.HOME, LucideNavGlyph.WATCH,
            LucideNavGlyph.SERVERS, LucideNavGlyph.SETTINGS };

    private static final int ROW_HEIGHT_DP = 40;
    private static final int BAR_HEIGHT_DP = 56;
    private static final float LABEL_SP = 14f;
    private static final String[] TEXTS = { "切换服务器", "首页", "观看", "搜索", "服务器", "设置" };

    /** Fixed D-pad order; the selected pill still follows the four tab ids below. */
    private static final int SLOT_SERVER = 0, SLOT_HOME = 1, SLOT_WATCH = 2,
            SLOT_SEARCH = 3, SLOT_SERVERS = 4, SLOT_SETTINGS = 5;

    private final LinearLayout[] items = new LinearLayout[IDS.length];
    private final LinearLayout[] entries = new LinearLayout[6];
    private final LinearLayout server;
    private final LinearLayout search;
    private final TvNavSelection selection;
    private String current = "home";
    private boolean compact;
    private int gapPx;
    private int metricLevel = -1;
    private View contentTarget;

    /** Draw focus independently of selection, without allocating a drawable on each repaint. */
    private static final class RailRow extends LinearLayout {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();

        RailRow(Context c) { super(c); ring.setStyle(Paint.Style.STROKE); }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (!isFocused()) return;
            float density = getResources().getDisplayMetrics().density;
            float stroke = Math.max(1f, density);
            float inset = 2f * density + stroke * .5f;
            bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
            if (bounds.width() <= 0f || bounds.height() <= 0f) return;
            Theme theme = Theme.get();
            float radius = Math.min(Math.max(0f, Math.max(18f, theme.pillRadius) * density - inset),
                    Math.min(bounds.width(), bounds.height()) * .5f);
            ring.setStrokeWidth(stroke);
            ring.setColor(Ui.alpha(theme.accent, .72f));
            canvas.drawRoundRect(bounds, radius, radius, ring);
        }
    }

    /** Bar height the shell should reserve; the row itself is vertically centred in it. */
    static int preferredHeight(Context c) {
        return Ui.dp(c, BAR_HEIGHT_DP);
    }

    TvRail(Context c, final Host host) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        setBackground(Ui.roundStroke(0xF022263B,Ui.dp(c,32),
                Math.max(1,Ui.dp(c,1)),Ui.alpha(Theme.get().line,.9f)));
        setClipChildren(false);
        setClipToPadding(false);
        setElevation(Ui.dp(c,6));
        setFocusable(false);
        int padH = Ui.dp(c, 8);
        int padV = Ui.dp(c, 4);
        setPadding(padH, padV, padH, padV);

        server = entry(c, LucideNavGlyph.SERVERS, "切换服务器", new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvServerSwitcher(); }
        });
        items[0] = entry(c, GLYPHS[0], NAMES[0], new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvTab(IDS[0]); }
        });
        items[1] = entry(c, GLYPHS[1], NAMES[1], new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvTab(IDS[1]); }
        });
        search = entry(c, LucideNavGlyph.SEARCH, "搜索", new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvSearch(); }
        });
        items[2] = entry(c, GLYPHS[2], NAMES[2], new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvTab(IDS[2]); }
        });
        items[3] = entry(c, GLYPHS[3], NAMES[3], new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvTab(IDS[3]); }
        });

        entries[SLOT_SERVER] = server;
        entries[SLOT_HOME] = items[0];
        entries[SLOT_WATCH] = items[1];
        entries[SLOT_SEARCH] = search;
        entries[SLOT_SERVERS] = items[2];
        entries[SLOT_SETTINGS] = items[3];

        for (LinearLayout row : entries) addView(row, lp(c));
        applyMetric(compact ? 1 : 0);
        applyFocusLinks();

        selection = new TvNavSelection(this);
        paintAll();

        // Land on the selected tab, not on the server switcher: the viewer should see the
        // active destination under the D-pad when the app opens.
        post(new Runnable() {
            @Override public void run() {
                View target = selectedItem();
                if (target != null) target.requestFocus();
                else if (entries.length > 0) entries[0].requestFocus();
            }
        });
    }

    void select(String tab) {
        if (tab == null) return;
        current = tab;
        paintAll();
    }

    /** Narrow windows keep every label; only the glyph and the inner padding shrink. */
    void setCompact(boolean value) {
        if (compact == value) return;
        compact = value;
        requestLayout();
        invalidate();
    }

    /** Repaint after the palette changed, since the bar is protected from the style walk. */
    void applyTheme() {
        Theme theme=Theme.get();
        setBackground(Ui.roundStroke(Ui.alpha(theme.navigationSurface(),.96f),Ui.dp(getContext(),32),
                Math.max(1,Ui.dp(getContext(),1)),Ui.alpha(theme.navigationLine(),.65f)));
        paintAll();
        invalidate();
    }

    /**
     * The first real content control. Every bar button sends D-pad down here so the bar can
     * never fold focus back into itself or jump sideways into a stale page row.
     */
    void setContentFocusTarget(View target) {
        contentTarget = target;
        if (target != null && target.getId() == View.NO_ID) target.setId(View.generateViewId());
        applyFocusLinks();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int widthMode = MeasureSpec.getMode(widthSpec);
        int widthSize = MeasureSpec.getSize(widthSpec);
        int heightMode = MeasureSpec.getMode(heightSpec);
        int heightSize = MeasureSpec.getSize(heightSpec);
        int rowH = Ui.dp(getContext(), ROW_HEIGHT_DP);
        int railPadH = getPaddingLeft() + getPaddingRight();
        int avail = widthMode == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE >> 2 : Math.max(0, widthSize - railPadH);

        int level = compact ? 1 : 0;
        while (level < 2 && requiredWidth(level) > avail) level++;
        applyMetric(level);
        int total = measureEntries(rowH);

        int desiredW = total + railPadH;
        int measuredW = widthMode == MeasureSpec.EXACTLY ? widthSize
                : widthMode == MeasureSpec.AT_MOST ? Math.min(widthSize, desiredW) : desiredW;
        int desiredH = rowH + getPaddingTop() + getPaddingBottom();
        int measuredH = heightMode == MeasureSpec.EXACTLY ? heightSize
                : heightMode == MeasureSpec.AT_MOST ? Math.min(heightSize, desiredH) : desiredH;
        setMeasuredDimension(Math.max(0, measuredW), Math.max(0, measuredH));
    }

    private int measureEntries(int rowH) {
        int total = 0;
        for (LinearLayout row : entries) {
            row.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                    MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY));
            total += row.getMeasuredWidth();
        }
        return total + gapPx * Math.max(0, entries.length - 1);
    }

    /**
     * Width the six entries need at one metric level, computed from the live label paint so
     * the choice between full and compact padding is stable across measure passes.
     */
    private int requiredWidth(int level) {
        int inner = metricInner(level), icon = metricIcon(level),
                margin = metricMargin(level), gap = metricGap(level);
        float total = gap * Math.max(0, TEXTS.length - 1);
        total += TEXTS.length * (inner * 2f + icon + margin);
        Paint paint = ((TextView) ((Object[]) entries[0].getTag())[1]).getPaint();
        for (String text : TEXTS) total += paint.measureText(text);
        return (int) Math.ceil(total);
    }

    private int metricInner(int level) { return Ui.dp(getContext(), level <= 0 ? 8 : level == 1 ? 5 : 3); }
    private int metricIcon(int level) { return Ui.dp(getContext(), level <= 0 ? 18 : level == 1 ? 16 : 14); }
    private int metricMargin(int level) { return Ui.dp(getContext(), level <= 0 ? 6 : level == 1 ? 4 : 3); }
    private int metricGap(int level) { return Ui.dp(getContext(), level <= 0 ? 8 : level == 1 ? 5 : 3); }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int x = getPaddingLeft();
        int innerTop = getPaddingTop();
        int innerHeight = Math.max(0, bottom - top - getPaddingTop() - getPaddingBottom());
        for (LinearLayout row : entries) {
            int w = row.getMeasuredWidth();
            int h = row.getMeasuredHeight();
            int y = innerTop + Math.max(0, (innerHeight - h) / 2);
            row.layout(x, y, x + w, y + h);
            x += w + gapPx;
        }
        selection.layoutChanged();
    }

    /**
     * The bar owns its horizontal D-pad. Focus search is also wired with next-focus ids, but
     * intercepting here keeps left/right inside the six entries even when the host rewires the
     * down link after a page swap.
     */
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT
                && key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        int index = focusedEntryIndex();
        if (index < 0) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP) return true;
        if (event.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event);
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (index > 0) entries[index - 1].requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (index < entries.length - 1) entries[index + 1].requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                entries[index].requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return focusContent();
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    private boolean focusContent() {
        if(contentTarget!=null&&contentTarget.isShown()&&contentTarget.isEnabled())contentTarget.requestFocus();
        return true;
    }

    private int focusedEntryIndex() {
        View focused = findFocus();
        while (focused != null && focused != this) {
            for (int i = 0; i < entries.length; i++) if (entries[i] == focused) return i;
            if (!(focused.getParent() instanceof View)) return -1;
            focused = (View) focused.getParent();
        }
        return -1;
    }

    private void applyFocusLinks() {
        int downId = contentTarget == null || contentTarget.getId() == View.NO_ID
                ? View.NO_ID : contentTarget.getId();
        for (int i = 0; i < entries.length; i++) {
            View entry = entries[i];
            entry.setNextFocusLeftId(i == 0 ? entry.getId() : entries[i - 1].getId());
            entry.setNextFocusRightId(i == entries.length - 1 ? entry.getId() : entries[i + 1].getId());
            entry.setNextFocusUpId(entry.getId());
            entry.setNextFocusDownId(downId == View.NO_ID ? entry.getId() : downId);
        }
    }

    private void applyMetric(int level) {
        if (metricLevel == level) return;
        metricLevel = level;
        int inner = metricInner(level);
        int icon = metricIcon(level);
        int margin = metricMargin(level);
        gapPx = metricGap(level);
        for (LinearLayout row : entries) {
            if (row.getPaddingLeft() != inner || row.getPaddingRight() != inner) {
                row.setPadding(inner, 0, inner, 0);
            }
            Object[] kids = (Object[]) row.getTag();
            if (kids == null) continue;
            ImageView glyph = (ImageView) kids[0];
            LinearLayout.LayoutParams gp = (LinearLayout.LayoutParams) glyph.getLayoutParams();
            if (gp.width != icon || gp.height != icon || gp.rightMargin != margin) {
                gp.width = icon;
                gp.height = icon;
                gp.rightMargin = margin;
                glyph.setLayoutParams(gp);
            }
        }
    }

    private View selectedItem() {
        for (int i = 0; i < items.length; i++) if (IDS[i].equals(current)) return items[i];
        return items.length > 0 ? items[0] : null;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        selection.draw(canvas);
        super.dispatchDraw(canvas);
    }

    @Override protected void onDetachedFromWindow() {
        selection.release();
        for (LinearLayout row : entries) resetRowMotion(row);
        super.onDetachedFromWindow();
    }

    /** Put the D-pad back on the active tab (after closing search or a dialog). */
    void focusSelected() {
        View target = selectedItem();
        if (target != null) target.requestFocus();
    }

    View firstFocusable() {
        View target = selectedItem();
        return target != null ? target : server;
    }

    /** The "切换服务器" entry, used as the anchor for the drop-down panel. */
    View serverEntry() {
        return server;
    }

    void focusServerEntry() {
        server.requestFocus();
    }

    /** The "搜索" entry, used when search hands the D-pad back to the bar. */
    View searchEntry() {
        return search;
    }

    void focusSearchEntry() {
        search.requestFocus();
    }

    private void paintAll() {
        selection.setSelected(selectedItem());
        paintRow(server, server.isFocused(), false);
        paintRow(search, search.isFocused(), false);
        for (int i = 0; i < items.length; i++) paintRow(items[i], items[i].isFocused(), IDS[i].equals(current));
    }

    private void paintRow(LinearLayout row, boolean focused, boolean selected) {
        if (row == null) return;
        Object[] kids = (Object[]) row.getTag();
        if (kids == null) return;
        Theme theme = Theme.get();
        int ink=theme.navigationText(selected||focused);
        ImageView icon = (ImageView) kids[0];
        icon.setColorFilter(ink);
        icon.setAlpha(selected || focused ? 1f : .82f);
        ((TextView) kids[1]).setTextColor(ink);
        if (!NavIconMotion.enabled(theme.style)) resetRowMotion(row);
        row.invalidate();
    }

    private static void resetRowMotion(View row) {
        row.animate().cancel();
        row.setScaleX(1f);
        row.setScaleY(1f);
    }

    private LinearLayout entry(Context c, int glyph, String text, View.OnClickListener click) {
        final LinearLayout row = new RailRow(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0);
        row.setFocusable(true);
        row.setClickable(true);
        row.setId(View.generateViewId());
        row.setContentDescription(text);
        // The bar is the one place a remote actually presses, so it gets the same squeeze
        // the phone's buttons show on touch: down to 0.97 and back to the focused size.
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(final View v) {
                v.animate().cancel();
                if (NavIconMotion.enabled(Theme.get().style)) {
                    v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70)
                            .withEndAction(new Runnable() {
                                @Override public void run() {
                                    if (!NavIconMotion.enabled(Theme.get().style) || !v.isAttachedToWindow()) {
                                        resetRowMotion(v);
                                        return;
                                    }
                                    float s = v.isFocused() ? 1.02f : 1f;
                                    v.animate().scaleX(s).scaleY(s).setDuration(110).start();
                                }
                            }).start();
                } else {
                    resetRowMotion(v);
                }
                click.onClick(v);
            }
        });

        ImageView icon = new ImageView(c);
        icon.setImageDrawable(new LucideNavGlyph(glyph, 1.8f));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18));
        ilp.rightMargin = Ui.dp(c, 6);
        row.addView(icon, ilp);

        TextView label = new TextView(c);
        label.setText(text);
        label.setTextSize(LABEL_SP);
        label.setMaxLines(1);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        row.setTag(new Object[] { icon, label });
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                int slot = -1;
                for (int i = 0; i < items.length; i++) if (items[i] == v) { slot = i; break; }
                paintRow((LinearLayout) v, hasFocus, slot >= 0 && IDS[slot].equals(current));
                v.animate().cancel();
                if (NavIconMotion.enabled(Theme.get().style)) {
                    v.animate().scaleX(hasFocus ? 1.02f : 1f).scaleY(hasFocus ? 1.02f : 1f)
                            .setDuration(110).start();
                } else {
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                }
            }
        });
        return row;
    }

    private LinearLayout.LayoutParams lp(Context c) {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(c, ROW_HEIGHT_DP));
    }
}
