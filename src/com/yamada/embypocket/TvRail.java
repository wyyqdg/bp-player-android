package com.yamada.embypocket;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Left navigation rail for the television build.
 *
 * Four large DPAD-reachable entries plus a server switcher and a search entry. It is
 * deliberately flat: a solid background and a drawn selection marker instead of the
 * phone shell's wallpaper plus blur, so a cheap box keeps 60fps while scrolling.
 * Phones never instantiate this class.
 */
final class TvRail extends LinearLayout {

    interface Host {
        void onTvTab(String tab);
        void onTvSearch();
        void onTvServerSwitcher();
    }

    static final String[] IDS = { "home", "fav", "servers", "settings" };
    static final String[] NAMES = { "首页", "观看", "服务器", "设置" };

    private static final int TEXT_IDLE = 0xFFB9BEC4;
    private static final int TEXT_ACTIVE = 0xFFFFFFFF;

    private final TextView[] items = new TextView[IDS.length];
    private final TextView server;
    private final TextView search;
    private final Host host;
    private String current = "home";

    TvRail(Context c, Host host) {
        super(c);
        this.host = host;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(0xF20E1216);
        int pad = Ui.dp(c, 18);
        setPadding(pad, pad, pad, pad);

        server = entry(c, "切换服务器", 0.86f);
        server.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { TvRail.this.host.onTvServerSwitcher(); }
        });
        addView(server, lp(c, 54));

        addView(spacer(c, 22));

        for (int i = 0; i < IDS.length; i++) {
            final int index = i;
            final TextView tv = entry(c, NAMES[i], 1f);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { TvRail.this.host.onTvTab(IDS[index]); }
            });
            items[i] = tv;
            addView(tv, lp(c, 66));
        }

        addView(spacer(c, 18));

        search = entry(c, "搜索", 0.92f);
        search.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { TvRail.this.host.onTvSearch(); }
        });
        addView(search, lp(c, 58));

        paintAll();
    }

    /** Highlight the entry that matches the active tab. */
    void select(String tab) {
        if (tab == null) return;
        current = tab;
        paintAll();
    }

    /** First focusable entry, for the initial focus request on cold start. */
    View firstFocusable() {
        return items.length > 0 ? items[0] : server;
    }

    private void paintAll() {
        for (int i = 0; i < items.length; i++) {
            paint(items[i], items[i].isFocused(), IDS[i].equals(current));
        }
        paint(server, server.isFocused(), false);
        paint(search, search.isFocused(), false);
    }

    private void paint(TextView v, boolean focused, boolean selected) {
        if (v == null) return;
        Context c = getContext();
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(c, 10));
        if (selected) {
            g.setColor(0x38E8B04B);
            g.setStroke(Math.max(2, Ui.dp(c, 2)), Ui.ACCENT);
            v.setTextColor(TEXT_ACTIVE);
        } else if (focused) {
            g.setColor(0x26FFFFFF);
            g.setStroke(Math.max(2, Ui.dp(c, 2)), Ui.ACCENT);
            v.setTextColor(TEXT_ACTIVE);
        } else {
            g.setColor(Color.TRANSPARENT);
            v.setTextColor(v == server || v == search ? 0xFF8E959C : TEXT_IDLE);
        }
        v.setBackground(g);
    }

    private TextView entry(Context c, String text, float scale) {
        final TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(16f * scale);
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        tv.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 12), 0);
        tv.setFocusable(true);
        tv.setClickable(true);
        tv.setTextColor(TEXT_IDLE);
        tv.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                int slot = -1;
                for (int i = 0; i < items.length; i++) if (items[i] == v) { slot = i; break; }
                paint((TextView) v, hasFocus, slot >= 0 && IDS[slot].equals(current));
                v.animate().scaleX(hasFocus ? 1.03f : 1f).scaleY(hasFocus ? 1.03f : 1f)
                        .setDuration(110).start();
            }
        });
        return tv;
    }

    private LinearLayout.LayoutParams lp(Context c, int heightDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, heightDp));
        p.bottomMargin = Ui.dp(c, 6);
        return p;
    }

    private View spacer(Context c, int heightDp) {
        View v = new View(c);
        v.setFocusable(false);
        v.setClickable(false);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, heightDp));
        v.setLayoutParams(p);
        return v;
    }
}