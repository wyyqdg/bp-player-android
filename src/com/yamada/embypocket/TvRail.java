package com.yamada.embypocket;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Left navigation rail for the television build.
 *
 * It deliberately mirrors the phone's bottom bar: every entry carries the same Lucide glyph
 * and the same label, so the rail reads as navigation at a glance instead of a column of bare
 * words. Selection is a filled accent pill, focus is an accent outline, and both the glyph and
 * the label tint with the theme so a pale day theme and a dark night theme both look right.
 */
final class TvRail extends LinearLayout {

    interface Host {
        void onTvTab(String tab);
        void onTvSearch();
        void onTvServerSwitcher();
    }

    static final String[] IDS = { "home", "fav", "servers", "settings" };
    static final String[] NAMES = { "首页", "观看", "服务器", "设置" };
    private static final int[] GLYPHS = { LucideNavGlyph.HOME, LucideNavGlyph.WATCH,
            LucideNavGlyph.SERVERS, LucideNavGlyph.SETTINGS };

    private final LinearLayout[] items = new LinearLayout[IDS.length];
    private final LinearLayout server;
    private final LinearLayout search;
    private String current = "home";

    TvRail(Context c, final Host host) {
        super(c);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(Ui.BG);
        int pad = Ui.dp(c, 14);
        setPadding(pad, pad, pad, pad);

        server = entry(c, LucideNavGlyph.SERVERS, "切换服务器", new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvServerSwitcher(); }
        });
        addView(server, lp(c));

        addView(spacer(c, 18));

        for (int i = 0; i < IDS.length; i++) {
            final int index = i;
            items[i] = entry(c, GLYPHS[i], NAMES[i], new View.OnClickListener() {
                @Override public void onClick(View v) { host.onTvTab(IDS[index]); }
            });
            addView(items[i], lp(c));
        }

        addView(spacer(c, 14));

        search = entry(c, LucideNavGlyph.SEARCH, "搜索", new View.OnClickListener() {
            @Override public void onClick(View v) { host.onTvSearch(); }
        });
        addView(search, lp(c));

        paintAll();

        // Land on the selected tab, not on the server switcher: the viewer should see the
        // active destination under the D-pad when the app opens.
        post(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < items.length; i++) {
                    if (IDS[i].equals(current)) { items[i].requestFocus(); return; }
                }
                if (items.length > 0) items[0].requestFocus();
            }
        });
    }

    void select(String tab) {
        if (tab == null) return;
        current = tab;
        paintAll();
    }

    /** Put the D-pad back on the active tab (after closing search or a dialog). */
    void focusSelected() {
        for (int i = 0; i < items.length; i++) {
            if (IDS[i].equals(current)) { items[i].requestFocus(); return; }
        }
    }

    View firstFocusable() {
        return items.length > 0 ? items[0] : server;
    }

    /** The "切换服务器" entry, used as the anchor for the drop-down panel. */
    View serverEntry() {
        return server;
    }

    void focusServerEntry() {
        server.requestFocus();
    }

    private void paintAll() {
        paintRow(server, server.isFocused(), false);
        for (int i = 0; i < items.length; i++) paintRow(items[i], items[i].isFocused(), IDS[i].equals(current));
        paintRow(search, search.isFocused(), false);
    }

    private void paintRow(LinearLayout row, boolean focused, boolean selected) {
        if (row == null) return;
        Context c = getContext();
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(c, 26));
        if (selected) {
            g.setColor(Ui.ACCENT);
            g.setStroke(Math.max(2, Ui.dp(c, 2)), Ui.ACCENT);
        } else if (focused) {
            g.setColor(Ui.CARD);
            g.setStroke(Math.max(2, Ui.dp(c, 2)), Ui.ACCENT);
        } else {
            g.setColor(Color.TRANSPARENT);
        }
        row.setBackground(g);
        Object[] kids = (Object[]) row.getTag();
        if (kids == null) return;
        ImageView icon = (ImageView) kids[0];
        TextView label = (TextView) kids[1];
        int tone = selected ? 0xFF1A1200 : (focused ? Ui.TEXT : Ui.TEXT_DIM);
        icon.setColorFilter(tone);
        label.setTextColor(tone);
        icon.setAlpha(selected ? 1f : (focused ? 1f : 0.82f));
    }

    private LinearLayout entry(Context c, int glyph, String text, View.OnClickListener click) {
        final LinearLayout row = new LinearLayout(c);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
        row.setFocusable(true);
        row.setClickable(true);
        // The rail is the one place a remote actually presses, so it gets the same squeeze
        // the phone's buttons show on touch: down to 0.97 and back to the focused size.
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(final View v) {
                v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70)
                        .withEndAction(new Runnable() {
                            @Override public void run() {
                                float s = v.isFocused() ? 1.02f : 1f;
                                v.animate().scaleX(s).scaleY(s).setDuration(110).start();
                            }
                        }).start();
                click.onClick(v);
            }
        });

        ImageView icon = new ImageView(c);
        icon.setImageDrawable(new LucideNavGlyph(glyph, 1.8f));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22));
        ilp.rightMargin = Ui.dp(c, 14);
        row.addView(icon, ilp);

        TextView label = new TextView(c);
        label.setText(text);
        label.setTextSize(15f);
        label.setMaxLines(1);
        label.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        row.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        row.setTag(new Object[] { icon, label });
        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                int slot = -1;
                for (int i = 0; i < items.length; i++) if (items[i] == v) { slot = i; break; }
                paintRow((LinearLayout) v, hasFocus, slot >= 0 && IDS[slot].equals(current));
                v.animate().scaleX(hasFocus ? 1.02f : 1f).scaleY(hasFocus ? 1.02f : 1f)
                        .setDuration(110).start();
            }
        });
        return row;
    }

    private LinearLayout.LayoutParams lp(Context c) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 56));
        p.bottomMargin = Ui.dp(c, 6);
        return p;
    }

    private View spacer(Context c, int heightDp) {
        View v = new View(c);
        v.setFocusable(false);
        v.setClickable(false);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, heightDp)));
        return v;
    }
}