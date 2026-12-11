package com.yamada.embypocket;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Bottom-sheet editor for one server's automatic keep-alive schedule. */
public final class KeepAliveSettings {
    private static final int SEARCH_LIMIT = 30;

    private KeepAliveSettings() {}

    public static void show(Context context, Server server) {
        KeepAliveJobs.Config saved = KeepAliveJobs.config(context, server);
        Dialog sheet = new Dialog(context);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Context ui = context;

        LinearLayout box = vertical(ui);
        int pad = Ui.dp(ui, 20);
        box.setPadding(pad, Ui.dp(ui, 18), pad, Ui.dp(ui, 14));
        box.setBackground(Ui.round(Ui.CARD, Ui.dp(ui, 24)));

        LinearLayout head = new LinearLayout(ui);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = vertical(ui);
        TextView title = text(ui, "自动保号", 20, Ui.TEXT, true);
        titles.addView(title);
        TextView subtitle = text(ui, server.label() + " · 仅保存在本机", 12, Ui.TEXT_MUTE, false);
        subtitle.setPadding(0, Ui.dp(ui, 4), 0, 0);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(subtitle);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = text(ui, "关闭", 13, Ui.TEXT_DIM, false);
        close.setGravity(Gravity.CENTER);
        close.setMinHeight(Ui.dp(ui, 38));
        close.setPadding(Ui.dp(ui, 12), 0, Ui.dp(ui, 12), 0);
        close.setBackground(Ui.round(Ui.alpha(Ui.TEXT, .07f), Ui.dp(ui, 19)));
        close.setFocusable(true);
        close.setContentDescription("关闭保号设置");
        close.setOnClickListener(v -> sheet.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(-2, Ui.dp(ui, 38)));
        box.addView(head);

        final ArrayList<View[]> focusRows = new ArrayList<>();
        focusRows.add(new View[]{close});
        ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(false);
        LinearLayout form = vertical(ui);
        form.setPadding(0, Ui.dp(ui, 14), 0, 0);
        scroll.addView(form, new FrameLayout.LayoutParams(-1, -2));

        // ---- enable
        LinearLayout enableCard = card(ui);
        Switch enabled = new Switch(ui);
        enabled.setText("启用自动保号");
        enabled.setTextSize(15);
        enabled.setTextColor(Ui.TEXT);
        enabled.setMinHeight(Ui.dp(ui, 48));
        enabled.setFocusable(true);
        enabled.setContentDescription("启用自动保号");
        enabled.setChecked(saved.enabled);
        tint(enabled);
        enableCard.addView(enabled, new LinearLayout.LayoutParams(-1, -2));
        TextView enableHint = text(ui, "离开播放器后按本月目标静音续播；回到前台会暂停后台保号并计入真实观看。", 11, Ui.TEXT_MUTE, false);
        enableHint.setPadding(0, 0, 0, Ui.dp(ui, 2));
        enableCard.addView(enableHint);
        form.addView(enableCard, full());
        focusRows.add(new View[]{enabled});

        // ---- cycle segmented
        section(form, ui, "运行周期");
        final int days = saved.days > 0 ? saved.days : 23;
        // An explicitly chosen custom cycle stays selected, even when its number is 23 or 30.
        final int[] preset = {saved.customCycle ? 2 : days == 23 ? 0 : days == 30 ? 1 : 2};
        LinearLayout segments = new LinearLayout(ui);
        segments.setPadding(Ui.dp(ui, 4), Ui.dp(ui, 4), Ui.dp(ui, 4), Ui.dp(ui, 4));
        segments.setBackground(Ui.round(Ui.alpha(Ui.TEXT, .05f), Ui.dp(ui, 15)));
        EditText custom = numberField(ui, String.valueOf(days), "天数");
        custom.setContentDescription("自定义周期天数");
        final TextView[] customHintRef = new TextView[1];
        String[] segmentLabels = {"23 天", "30 天", "自定义"};
        TextView[] segmentViews = new TextView[3];
        Runnable paint = () -> {
            for (int i = 0; i < 3; i++) {
                boolean on = preset[0] == i;
                segmentViews[i].setTextColor(on ? Ui.ACCENT : Ui.TEXT_DIM);
                segmentViews[i].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
                segmentViews[i].setBackground(Ui.round(on ? Ui.alpha(Ui.ACCENT, .16f) : Color.TRANSPARENT, Ui.dp(ui, 12)));
                segmentViews[i].setContentDescription(segmentLabels[i] + (on ? "，已选择" : ""));
            }
            custom.setVisibility(preset[0] == 2 ? View.VISIBLE : View.GONE);
            if (customHintRef[0] != null) customHintRef[0].setVisibility(preset[0] == 2 ? View.VISIBLE : View.GONE);
            linkTvFocus(ui, focusRows);
        };
        for (int i = 0; i < 3; i++) {
            final int index = i;
            TextView segment = text(ui, segmentLabels[i], 13, Ui.TEXT_DIM, false);
            segment.setGravity(Gravity.CENTER);
            segment.setMinHeight(Ui.dp(ui, 48));
            segment.setFocusable(true);
            segment.setContentDescription(segmentLabels[i] + (preset[0] == i ? "，已选择" : ""));
            segment.setOnClickListener(v -> {
                preset[0] = index;
                if (index < 2) custom.setText(index == 0 ? "23" : "30");
                paint.run();
            });
            segmentViews[i] = segment;
            segments.addView(segment, new LinearLayout.LayoutParams(0, Ui.dp(ui, 48), 1));
        }
        form.addView(segments, full());
        focusRows.add(new View[]{segmentViews[0], segmentViews[1], segmentViews[2]});
        focusRows.add(new View[]{custom});
        form.addView(custom, full());
        TextView customHint = text(ui, "自定义周期，天数范围 1–365", 11, Ui.TEXT_MUTE, false);
        customHint.setPadding(Ui.dp(ui, 4), Ui.dp(ui, 2), 0, 0);
        form.addView(customHint);
        customHintRef[0] = customHint;
        paint.run();

        // ---- natural-month target
        section(form, ui, "本月观看目标");
        TextView monthSummary=text(ui,monthlyText(saved.monthTotalMs,saved.goalHours),13,Ui.TEXT,false);
        monthSummary.setContentDescription("本月真实观看时长与目标");
        form.addView(monthSummary,full());
        LinearLayout goalBox=vertical(ui);
        TextView goalLabel=text(ui,"每月目标（小时，1–744）",12,Ui.TEXT_DIM,false);
        goalBox.addView(goalLabel);
        EditText goalHours=numberField(ui,String.valueOf(saved.goalHours),"小时");
        goalHours.setContentDescription("每月观看目标小时");goalBox.addView(goalHours,full());
        form.addView(goalBox,full());focusRows.add(new View[]{goalHours});
        // ---- lead + duration side by side
        section(form, ui, "触发与播放");
        LinearLayout pair = new LinearLayout(ui);
        LinearLayout leadBox = vertical(ui);
        TextView leadLabel = text(ui, "提前开始（天）", 12, Ui.TEXT_DIM, false);
        leadBox.addView(leadLabel);
        EditText lead = numberField(ui, String.valueOf(Math.min(saved.leadDays, saved.days - 1)), "");
        lead.setContentDescription("提前开始天数");
        TvConfigUi.imeNext(custom,lead);
        leadBox.addView(lead, full());
        LinearLayout durationBox = vertical(ui);
        TextView durationLabel = text(ui, "最少播放（分钟）", 12, Ui.TEXT_DIM, false);
        durationBox.addView(durationLabel);
        EditText minutes = numberField(ui, String.valueOf(saved.minutes > 0 ? saved.minutes : 10), "");
        minutes.setContentDescription("最少实际播放时长，分钟");
        durationBox.addView(minutes, full());
        TvConfigUi.imeNext(lead,minutes);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -2, 1);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -2, 1);
        rightLp.leftMargin = Ui.dp(ui, 10);
        pair.addView(leadBox, leftLp);
        pair.addView(durationBox, rightLp);
        form.addView(pair, full());
        focusRows.add(new View[]{lead, minutes});
        TextView explain = text(ui, "周期 23 天、提前 3 天：成功后第 20 天起开始尝试。播放时长按真实推进计，不足会重试。",
                11, Ui.TEXT_MUTE, false);
        explain.setPadding(Ui.dp(ui, 2), Ui.dp(ui, 8), 0, 0);
        form.addView(explain);

        // ---- network
        LinearLayout network = card(ui);
        Switch wifiOnly = new Switch(ui);
        wifiOnly.setText("仅不计费网络");
        wifiOnly.setTextSize(14);
        wifiOnly.setTextColor(Ui.TEXT);
        wifiOnly.setMinHeight(Ui.dp(ui, 48));
        wifiOnly.setFocusable(true);
        wifiOnly.setContentDescription("仅不计费网络");
        wifiOnly.setChecked(saved.wifiOnly);
        tint(wifiOnly);
        TvConfigUi.imeNext(minutes,wifiOnly);
        network.addView(wifiOnly, new LinearLayout.LayoutParams(-1, -2));
        TextView netHint = text(ui, "通常为 Wi‑Fi；关闭后移动数据也会运行。", 11, Ui.TEXT_MUTE, false);
        network.addView(netHint);
        form.addView(network, full());
        focusRows.add(new View[]{wifiOnly});

        // ---- item
        section(form, ui, "保号使用的影片");
        final Item[] picked = {new Item(clean(saved.itemId), clean(saved.itemName), clean(saved.itemType))};
        LinearLayout itemCard = card(ui);
        TextView itemTitle = text(ui, "", 15, Ui.TEXT, true);
        itemTitle.setMaxLines(2);
        itemTitle.setEllipsize(TextUtils.TruncateAt.END);
        itemCard.addView(itemTitle);
        TextView itemMeta = text(ui, "", 11, Ui.TEXT_MUTE, false);
        itemMeta.setPadding(0, Ui.dp(ui, 4), 0, 0);
        itemMeta.setMaxLines(1);
        itemMeta.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        itemCard.addView(itemMeta);
        LinearLayout itemTools = new LinearLayout(ui);
        itemTools.setPadding(0, Ui.dp(ui, 10), 0, 0);
        final EditText itemId = numberlessField(ui);
        itemId.setText(picked[0].id);
        itemId.setHint("项目 ID");
        itemId.setVisibility(View.GONE);
        TextView pick = pill(ui, "从媒体库选择", false);
        pick.setOnClickListener(v -> showPicker(ui, server, pick, item -> {
            picked[0] = item;
            itemId.setText(item.id);
            itemId.setError(null);
            paintItem(itemTitle, itemMeta, picked[0]);
        }));
        itemTools.addView(pick, new LinearLayout.LayoutParams(0, Ui.dp(ui, 48), 1));
        TextView manual = pill(ui, "手填 ID", false);
        LinearLayout.LayoutParams manualLp = new LinearLayout.LayoutParams(0, Ui.dp(ui, 48), 1);
        manualLp.leftMargin = Ui.dp(ui, 8);
        itemTools.addView(manual, manualLp);
        itemCard.addView(itemTools);
        LinearLayout.LayoutParams idLp = full();
        idLp.topMargin = Ui.dp(ui, 8);
        itemCard.addView(itemId, idLp);
        manual.setOnClickListener(v -> {
            boolean show = itemId.getVisibility() != View.VISIBLE;
            itemId.setVisibility(show ? View.VISIBLE : View.GONE);
            manual.setText(show ? "收起 ID" : "手填 ID");
            linkTvFocus(ui,focusRows);
            if (show) {
                itemId.requestFocus();itemId.setSelection(itemId.getText().length());
                TvConfigUi.showIme(itemId);
            } else manual.requestFocus();
        });
        itemId.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String value = clean(s);
                if (!value.equals(picked[0].id)) picked[0] = new Item(value, "", "");
                paintItem(itemTitle, itemMeta, picked[0]);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        paintItem(itemTitle, itemMeta, picked[0]);
        form.addView(itemCard, full());
        focusRows.add(new View[]{pick, manual});
        focusRows.add(new View[]{itemId});

        // ---- status
        section(form, ui, "运行状态");
        LinearLayout statusCard = card(ui);
        final TextView statusValue = text(ui, clean(saved.status).isEmpty() ? "暂无记录" : clean(saved.status), 12, Ui.TEXT, false);
        statusValue.setGravity(Gravity.END);
        LinearLayout statusLine = new LinearLayout(ui);
        statusLine.setGravity(Gravity.CENTER_VERTICAL);
        statusLine.setPadding(0, Ui.dp(ui, 5), 0, Ui.dp(ui, 5));
        statusLine.addView(text(ui, "状态", 12, Ui.TEXT_MUTE, false), new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(0, -2, 1);
        svLp.leftMargin = Ui.dp(ui, 12);
        statusLine.addView(statusValue, svLp);
        statusCard.addView(statusLine);
        final android.widget.ProgressBar bar = new android.widget.ProgressBar(ui, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.alpha(Ui.TEXT, .12f)));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, Ui.dp(ui, 5));
        barLp.topMargin = Ui.dp(ui, 2);
        barLp.bottomMargin = Ui.dp(ui, 6);
        statusCard.addView(bar, barLp);
        statusCard.addView(statusRow(ui, "周期", saved.days + " 天 · 提前 " + Math.min(saved.leadDays, saved.days - 1) + " 天", Ui.TEXT_DIM));
        final LinearLayout lastRow = statusRow(ui, "上次成功", date(ui, saved.lastSuccess), Ui.TEXT_DIM);
        statusCard.addView(lastRow);
        final LinearLayout nextRow = statusRow(ui, "下次计划", saved.enabled ? date(ui, saved.nextDue) : "未启用", Ui.TEXT_DIM);
        statusCard.addView(nextRow);
        final TextView diag = text(ui, "", 11, Ui.TEXT_MUTE, false);
        diag.setVisibility(View.GONE);
        diag.setPadding(0, Ui.dp(ui, 6), 0, 0);
        statusCard.addView(diag);
        final TextView interrupt = pill(ui, "中断保号", false);
        interrupt.setTextColor(Ui.errorText(ui));
        interrupt.setBackground(Ui.round(Ui.alpha(Ui.errorText(ui), .14f), Ui.dp(ui, 15)));
        LinearLayout.LayoutParams intLp = new LinearLayout.LayoutParams(-1, Ui.dp(ui, 42));
        intLp.topMargin = Ui.dp(ui, 10);
        interrupt.setVisibility(KeepAliveJobs.running(server) ? View.VISIBLE : View.GONE);
        interrupt.setContentDescription("中断保号");
        TextView probe = pill(ui, "检测这个服务器能否播放", false);
        probe.setContentDescription("检测这个服务器能否播放");
        TvConfigUi.imeSubmit(itemId,probe);
        LinearLayout.LayoutParams probeLp = new LinearLayout.LayoutParams(-1, Ui.dp(ui, 42));
        probeLp.topMargin = Ui.dp(ui, 8);
        probe.setOnClickListener(v -> {
            diag.setVisibility(View.VISIBLE);
            diag.setText("正在向服务器查询…");
            new Thread(() -> {
                String result = KeepAliveProbe.inspect(server, clean(itemId.getText()));
                diag.post(() -> diag.setText(result));
            }, "keep-alive-probe").start();
        });
        statusCard.addView(probe, probeLp);
        statusCard.addView(interrupt, intLp);
        form.addView(statusCard, full());

        focusRows.add(new View[]{probe});
        focusRows.add(new View[]{interrupt});
        final Runnable syncStatus = () -> {
            KeepAliveJobs.Config current = KeepAliveJobs.config(ui, server);
            String live = KeepAliveJobs.liveStatus(server);
            statusValue.setText(!live.isEmpty() ? live : clean(current.status).isEmpty() ? "暂无记录" : current.status);
            statusValue.setTextColor(Ui.TEXT);
            monthSummary.setText(monthlyText(current.monthTotalMs,current.goalHours));
            ((TextView) lastRow.getChildAt(1)).setText(date(ui, current.lastSuccess));
            ((TextView) nextRow.getChildAt(1)).setText(current.enabled ? date(ui, current.nextDue) : "未启用");
            long[] p = KeepAliveJobs.progress(ui, server);
            bar.setVisibility(p[2] > 0 ? View.VISIBLE : View.GONE);
            if (p[1] > 0) bar.setProgress((int) Math.min(1000, p[0] * 1000 / p[1]));
            boolean running = KeepAliveJobs.running(server);
            boolean lostInterrupt = !running && interrupt.hasFocus();
            int visibility = running ? View.VISIBLE : View.GONE;
            if (interrupt.getVisibility() != visibility) {
                interrupt.setVisibility(visibility);
                linkTvFocus(ui, focusRows);
                // A status tick changes focus only when its current control disappeared.
                if (lostInterrupt && TvUi.isTv(ui)) probe.requestFocus();
            }
        };
        interrupt.setOnClickListener(v -> {
            boolean stopped = KeepAliveJobs.stop(ui, server);
            syncStatus.run();
            toast(ui, stopped ? "已中断，本周期稍后重试" : "当前没有在运行");
        });
        final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!sheet.isShowing()) return;
                syncStatus.run();
                ticker.postDelayed(this, 1000);
            }
        };
        sheet.setOnDismissListener(d -> ticker.removeCallbacksAndMessages(null));
        TextView note = text(ui, "本月累计按播放器真实位置推进量记录，按设备本地自然月清零。后台只播电影或单集，"
                + "选择剧集时按季/集顺序循环；前台播放会暂停后台保号。系统可能延后执行，续期以服务器为准。",
                11, Ui.TEXT_MUTE, false);
        note.setPadding(Ui.dp(ui, 2), Ui.dp(ui, 10), 0, Ui.dp(ui, 2));
        form.addView(note);

        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        box.addView(scroll, scrollLp);

        // ---- actions
        LinearLayout actions = new LinearLayout(ui);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, Ui.dp(ui, 12), 0, 0);
        TextView run = pill(ui, "立即运行", false);
        run.setOnClickListener(v -> {
            if (clean(itemId.getText()).isEmpty() && clean(picked[0].id).isEmpty()) {
                itemId.setVisibility(View.VISIBLE);
                itemId.requestFocus();
                itemId.setError("先选择要播放的影片");
                return;
            }
            confirmRun(ui, sheet, () -> save(context, server, sheet, enabled, wifiOnly, preset[0], custom,
                    lead, minutes, goalHours, itemId, picked[0], true));
        });
        actions.addView(run, new LinearLayout.LayoutParams(0, Ui.dp(ui, 46), 1));
        TextView cancel = pill(ui, "取消", false);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, Ui.dp(ui, 46), 1);
        cancelLp.leftMargin = Ui.dp(ui, 8);
        cancel.setOnClickListener(v -> sheet.dismiss());
        actions.addView(cancel, cancelLp);
        TextView save = pill(ui, "保存", true);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(0, Ui.dp(ui, 46), 1);
        saveLp.leftMargin = Ui.dp(ui, 8);
        save.setOnClickListener(v -> save(context, server, sheet, enabled, wifiOnly, preset[0], custom,
                lead, minutes, goalHours, itemId, picked[0], false));
        actions.addView(save, saveLp);
        box.addView(actions);
        focusRows.add(new View[]{run, cancel, save});

        sheet.setContentView(box);
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(TvUi.isTv(ui) ? Gravity.CENTER : Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        sheet.show();
        if (window != null) {
            int[] bounds = TvUi.isTv(ui)
                    ? KeepAliveTvLayout.bounds(ui.getResources().getDisplayMetrics().widthPixels,
                    ui.getResources().getDisplayMetrics().heightPixels,
                    ui.getResources().getDisplayMetrics().density, false)
                    : new int[]{Math.min(Ui.dp(ui, 480), ui.getResources().getDisplayMetrics().widthPixels - Ui.dp(ui, 20)),
                    Math.min(Ui.dp(ui, 620), Math.round(ui.getResources().getDisplayMetrics().heightPixels * 0.9f))};
            window.setLayout(bounds[0], bounds[1]);
        }
        linkTvFocus(ui, focusRows);
        syncStatus.run();
        ticker.postDelayed(refresh, 1000);
        if (TvUi.isTv(ui) && window != null) window.getDecorView().post(() -> {
            if (!sheet.isShowing()) return;
            // Predictable first focus on the single-action toggle; Close remains immediately up.
            enabled.requestFocus();
            android.graphics.Rect rect=new android.graphics.Rect();enabled.getDrawingRect(rect);
            enabled.requestRectangleOnScreen(rect,true);
        });
    }

    private static void linkTvFocus(Context context, ArrayList<View[]> rows) {
        if (!TvUi.isTv(context)) return;
        int[][] ids = new int[rows.size()][];
        for (int row = 0; row < rows.size(); row++) {
            ArrayList<Integer> visible = new ArrayList<>();
            for (View view : rows.get(row)) {
                if (view == null || view.getVisibility() != View.VISIBLE || !view.isEnabled()) continue;
                view.setFocusable(true);
                if (view.getId() == View.NO_ID) view.setId(View.generateViewId());
                visible.add(view.getId());
            }
            ids[row] = new int[visible.size()];
            for (int i = 0; i < visible.size(); i++) ids[row][i] = visible.get(i);
        }
        for (int row = 0; row < rows.size(); row++) for (int column = 0; column < rows.get(row).length; column++) {
            View view = rows.get(row)[column];
            if (view == null || view.getVisibility() != View.VISIBLE || !view.isEnabled()) continue;
            int id = view.getId();
            view.setNextFocusLeftId(KeepAliveTvLayout.target(ids, id, KeepAliveTvLayout.LEFT));
            view.setNextFocusRightId(KeepAliveTvLayout.target(ids, id, KeepAliveTvLayout.RIGHT));
            view.setNextFocusUpId(KeepAliveTvLayout.target(ids, id, KeepAliveTvLayout.UP));
            view.setNextFocusDownId(KeepAliveTvLayout.target(ids, id, KeepAliveTvLayout.DOWN));
        }
    }

    private static void paintItem(TextView title, TextView meta, Item item) {
        if (item == null || clean(item.id).isEmpty()) {
            title.setText("尚未选择影片");
            title.setTextColor(Ui.TEXT_MUTE);
            meta.setText("未选择时无法启用保号");
            return;
        }
        title.setTextColor(Ui.TEXT);
        title.setText(clean(item.name).isEmpty() ? "已填写项目 ID" : item.name);
        meta.setText(clean(item.name).isEmpty() ? item.id : "ID " + item.id);
    }

    private static void confirmRun(Context ui, Dialog parent, Runnable action) {
        new AlertDialog.Builder(ui, Ui.alertTheme(ui))
                .setTitle("立即运行一次？")
                .setMessage("会保存当前设置并马上开始静音拉流，可能更新该条目的观看记录与播放进度。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开始", (d, which) -> {
                    parent.dismiss();
                    action.run();
                }).show();
    }

    private static void save(Context context, Server server, Dialog sheet, Switch enabled, Switch wifiOnly,
                             int preset, EditText custom, EditText lead, EditText minutes, EditText goalHours,
                             EditText itemId, Item picked, boolean run) {
        if (enabled.isChecked() && (!server.signedIn() || clean(server.userId).isEmpty())) {
            toast(context, "请先登录此服务器再启用保号");
            return;
        }
        int days = preset == 0 ? 23 : preset == 1 ? 30 : positive(custom, 365);
        if (days == 0) return;
        int leadDays = -1;
        try {
            leadDays = Integer.parseInt(clean(lead.getText()));
        } catch (NumberFormatException ignored) {}
        if (leadDays < 0 || leadDays >= days) {
            lead.requestFocus();
            lead.setError("请输入 0–" + (days - 1));
            return;
        }
        int duration = positive(minutes, 120);
        if (duration == 0) return;
        int targetHours=positive(goalHours,KeepAliveCalendar.MAX_GOAL_HOURS);
        if(targetHours==0)return;
        String id = clean(itemId.getText());
        if (id.isEmpty()) id = clean(picked.id);
        if (enabled.isChecked() && id.isEmpty()) {
            itemId.setVisibility(View.VISIBLE);
            itemId.requestFocus();
            itemId.setError("请选择影片或填写项目 ID");
            return;
        }

        // Read again to preserve the most recent job status/timestamps, not those at dialog open.
        KeepAliveJobs.Config config = KeepAliveJobs.config(context, server);
        String selectedType=id.equals(picked.id)?picked.type:"";
        if(!id.equals(config.itemId)||(!selectedType.isEmpty()&&!selectedType.equals(config.itemType)))config.cursorItemId="";
        config.enabled = enabled.isChecked();
        config.wifiOnly = wifiOnly.isChecked();
        config.days = days;
        config.customCycle = preset == 2;
        config.leadDays = leadDays;
        config.minutes = duration;
        config.goalHours=KeepAliveCalendar.clampGoalHours(targetHours);
        config.itemId = id;
        config.itemType=selectedType;
        config.itemName = id.equals(picked.id) ? picked.name : "";
        KeepAliveJobs.save(context, server, config, !run);
        sheet.dismiss();
        if (run) {
            boolean started = KeepAliveJobs.runNow(context, server);
            toast(context, started ? "已开始后台播放，可在保号设置里中断"
                    : "无法开始：请确认已登录并选好影片");
            return;
        }
        KeepAliveJobs.Config now = KeepAliveJobs.config(context, server);
        toast(context, !now.enabled ? "已关闭自动保号"
                : now.nextDue > System.currentTimeMillis()
                    ? "已保存 · 下次 " + date(context, now.nextDue)
                    : "已保存，正在后台执行");
    }

    // ------------------------------------------------------------------ building blocks

    private static LinearLayout vertical(Context c) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private static LinearLayout.LayoutParams full() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = 0;
        return lp;
    }

    private static TextView text(Context c, String value, float size, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    private static void section(LinearLayout form, Context c, String label) {
        TextView view = text(c, label, 12, Ui.TEXT_MUTE, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(c, 18);
        lp.bottomMargin = Ui.dp(c, 8);
        lp.leftMargin = Ui.dp(c, 2);
        form.addView(view, lp);
    }

    private static LinearLayout card(Context c) {
        LinearLayout box = vertical(c);
        int pad = Ui.dp(c, 14);
        box.setPadding(pad, Ui.dp(c, 12), pad, Ui.dp(c, 12));
        box.setBackground(Ui.round(Ui.alpha(Ui.TEXT, .05f), Ui.dp(c, 18)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(c, 4);
        box.setLayoutParams(lp);
        return box;
    }

    private static TextView pill(Context c, String label, boolean primary) {
        TextView v = text(c, label, 14, primary ? Ui.ACCENT : Ui.TEXT, primary);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(Ui.dp(c, 44));
        v.setBackground(Ui.round(primary ? Ui.alpha(Ui.ACCENT, .16f) : Ui.alpha(Ui.TEXT, .07f), Ui.dp(c, 15)));
        v.setContentDescription(label);
        v.setFocusable(true);
        v.setClickable(true);
        return v;
    }

    private static LinearLayout statusRow(Context c, String label, String value, int color) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(c, 5), 0, Ui.dp(c, 5));
        TextView left = text(c, label, 12, Ui.TEXT_MUTE, false);
        TextView right = text(c, value, 12, color, false);
        right.setGravity(Gravity.END);
        right.setSingleLine(true);
        right.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(left, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(0, -2, 1);
        valueLp.leftMargin = Ui.dp(c, 12);
        row.addView(right, valueLp);
        return row;
    }

    private static void tint(Switch toggle) {
        android.content.res.ColorStateList colors = new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Ui.ACCENT, Ui.TEXT_MUTE});
        toggle.setThumbTintList(colors);
        toggle.setTrackTintList(new android.content.res.ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Ui.alpha(Ui.ACCENT, .45f), Ui.alpha(Ui.TEXT, .14f)}));
    }

    private static EditText numberField(Context c, String value, String hint) {
        EditText input = new EditText(c);
        input.setTextSize(15);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.TEXT_MUTE);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(value);
        int pad = Ui.dp(c, 12);
        input.setPadding(pad, Ui.dp(c, 10), pad, Ui.dp(c, 10));
        input.setBackground(Ui.roundStroke(Ui.alpha(Ui.TEXT, .06f), Ui.dp(c, 12), Ui.dp(c, 1), Ui.alpha(Ui.TEXT, .18f)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(c, 6);
        input.setLayoutParams(lp);
        return input;
    }

    private static EditText numberlessField(Context c) {
        EditText input = new EditText(c);
        input.setTextSize(13);
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.TEXT_MUTE);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = Ui.dp(c, 12);
        input.setPadding(pad, Ui.dp(c, 9), pad, Ui.dp(c, 9));
        input.setBackground(Ui.roundStroke(Ui.alpha(Ui.TEXT, .06f), Ui.dp(c, 12), Ui.dp(c, 1), Ui.alpha(Ui.TEXT, .18f)));
        return input;
    }

    private static int positive(EditText field, int maximum) {
        try {
            int value = Integer.parseInt(clean(field.getText()));
            if (value >= 1 && value <= maximum) return value;
        } catch (NumberFormatException ignored) {}
        field.requestFocus();
        field.setError("请输入 1–" + maximum + " 的整数");
        return 0;
    }

    private static String monthlyText(long watchedMs,int goalHours){
        double watched=Math.max(0,watchedMs)/3_600_000.0;
        return String.format(Locale.ROOT,"本月已看 %.1f / %d 小时%s",watched,
                KeepAliveCalendar.clampGoalHours(goalHours),
                KeepAliveCalendar.goalReached(watchedMs,goalHours)?" · 已达标":"");
    }

    private static String date(Context context, long millis) {
        if (millis <= 0) return "—";
        Date date = new Date(millis);
        return DateFormat.getDateFormat(context).format(date) + " "
                + DateFormat.getTimeFormat(context).format(date);
    }

    private static String clean(CharSequence text) {
        return text == null ? "" : text.toString().trim();
    }

    private static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ library picker

    private interface ItemSelection {
        void select(Item item);
    }

    private static final class Item {
        final String id;
        final String name;
        final String type;

        Item(String id, String name) { this(id,name,""); }
        Item(String id, String name, String type) {
            this.id = id;
            this.name = name;
            this.type = type == null ? "" : type;
        }
    }

    private static void showPicker(Context context, Server server, View returnFocus, ItemSelection selection) {
        if (!server.signedIn() || clean(server.userId).isEmpty()) {
            toast(context, "请先登录此服务器，或手填项目 ID");
            return;
        }
        Server snapshot = Server.fromJson(server.toJson());
        Dialog sheet = new Dialog(context);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = vertical(context);
        int pad = Ui.dp(context, 18);
        box.setPadding(pad, Ui.dp(context, 16), pad, Ui.dp(context, 14));
        box.setBackground(Ui.round(Ui.CARD, Ui.dp(context, 24)));
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(context, "选择影片", 19, Ui.TEXT, true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = pill(context, "返回", false);
        close.setContentDescription("返回保号设置");
        close.setOnClickListener(v -> sheet.dismiss());
        head.addView(close, new LinearLayout.LayoutParams(Ui.dp(context, 96), Ui.dp(context, 48)));
        box.addView(head);
        final ArrayList<View[]> pickerFocus = new ArrayList<>();
        pickerFocus.add(new View[]{close});

        EditText query = numberlessField(context);
        query.setHint("搜索电影、单集或剧集标题");
        query.setContentDescription("搜索影片关键词");
        query.setFocusable(true);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        LinearLayout.LayoutParams qp = full();
        qp.topMargin = Ui.dp(context, 12);
        box.addView(query, qp);
        pickerFocus.add(new View[]{query});
        TextView searchButton = pill(context, "搜索", true);
        LinearLayout.LayoutParams sp = full();
        sp.topMargin = Ui.dp(context, 8);
        box.addView(searchButton, sp);
        pickerFocus.add(new View[]{searchButton});
        TextView message = text(context, "搜索不到时，回到上一层手填项目 ID。", 11, Ui.TEXT_MUTE, false);
        message.setPadding(Ui.dp(context, 2), Ui.dp(context, 10), 0, Ui.dp(context, 6));
        box.addView(message);
        ListView results = new ListView(context);
        results.setDivider(null);
        results.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        results.setFocusable(true);
        int pickerRowsDp = !TvUi.isTv(context) ? 250
                : context.getResources().getDisplayMetrics().heightPixels <= Ui.dp(context, 800) ? 110 : 220;
        box.addView(results, new LinearLayout.LayoutParams(-1, Ui.dp(context, pickerRowsDp)));
        pickerFocus.add(new View[]{results});

        final List<Item> matches = new ArrayList<>();
        final ArrayAdapter<Item> adapter = new ArrayAdapter<Item>(context, android.R.layout.simple_list_item_1, matches) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, recycled, parent);
                Item item = getItem(position);
                row.setText(item == null ? "" : item.name);
                row.setTextColor(Ui.TEXT);
                row.setTextSize(14);
                row.setSingleLine(true);
                row.setEllipsize(TextUtils.TruncateAt.END);
                row.setMinHeight(Ui.dp(context, 44));
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(context, 12), Ui.dp(context, 10), Ui.dp(context, 12), Ui.dp(context, 10));
                return row;
            }
        };
        results.setAdapter(adapter);
        results.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= matches.size()) return;
            selection.select(matches.get(position));
            sheet.dismiss();
        });

        Runnable search = () -> {
            String term = clean(query.getText());
            if (term.isEmpty()) {
                query.setError("请输入关键词");
                query.requestFocus();
                return;
            }
            query.setError(null);
            InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(query.getWindowToken(), 0);
            searchButton.setEnabled(false);
            query.setEnabled(false);
            matches.clear();
            adapter.notifyDataSetChanged();
            message.setText("正在搜索此服务器的媒体库…");
            new Thread(() -> {
                JSONObject response = EmbyApi.items(snapshot, null, "Movie,Episode,Series", SEARCH_LIMIT,
                        0, "SortName", term, "Type,ProductionYear,SeriesName,IndexNumber,ParentIndexNumber",
                        true, "Ascending");
                JSONObject data = response.optBoolean("ok") ? response.optJSONObject("json") : null;
                JSONArray rows = data == null ? null : data.optJSONArray("Items");
                List<Item> found = parseItems(rows);
                results.post(() -> {
                    if (!sheet.isShowing()) return;
                    searchButton.setEnabled(true);
                    query.setEnabled(true);
                    if (rows == null) {
                        message.setText("搜索失败，请检查连接或登录状态。");
                        return;
                    }
                    if (found.isEmpty()) {
                        message.setText("没有找到电影或单集，换个关键词试试。");
                        return;
                    }
                    matches.clear();
                    matches.addAll(found);
                    adapter.notifyDataSetChanged();
                    message.setText(rows.length() >= SEARCH_LIMIT ? "结果较多，缩小关键词更准。" : "点选后自动填入。");
                    if (TvUi.isTv(context)) {
                        results.requestFocus();
                        results.setSelection(0);
                        android.graphics.Rect rect=new android.graphics.Rect(0,0,results.getWidth(),Math.min(results.getHeight(),Ui.dp(context,60)));
                        results.requestRectangleOnScreen(rect,true);
                    }
                });
            }, "keep-alive-library-search").start();
        };
        searchButton.setOnClickListener(v -> search.run());
        query.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search.run();
            return true;
        });

        linkTvFocus(context,pickerFocus);
        sheet.setOnDismissListener(d -> {
            if (returnFocus != null && returnFocus.isShown() && returnFocus.isEnabled()) returnFocus.requestFocus();
        });
        sheet.setContentView(box);
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(TvUi.isTv(context)?Gravity.CENTER:Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        sheet.show();
        if (window != null) {
            int[] bounds=TvUi.isTv(context)
                    ?KeepAliveTvLayout.bounds(context.getResources().getDisplayMetrics().widthPixels,
                    context.getResources().getDisplayMetrics().heightPixels,context.getResources().getDisplayMetrics().density,true)
                    :new int[]{Math.min(Ui.dp(context,480),context.getResources().getDisplayMetrics().widthPixels-Ui.dp(context,20)),
                    Math.min(Ui.dp(context,560),Math.round(context.getResources().getDisplayMetrics().heightPixels*.8f))};
            window.setLayout(bounds[0],bounds[1]);
        }
        if (TvUi.isTv(context)) sheet.getWindow().getDecorView().post(()->{
            if(!sheet.isShowing())return;
            (matches.isEmpty()?query:results).requestFocus();
            View first=matches.isEmpty()?query:results;
            first.requestRectangleOnScreen(new android.graphics.Rect(0,0,first.getWidth(),Math.min(first.getHeight(),Ui.dp(context,60))),true);
        });
    }

    private static List<Item> parseItems(JSONArray rows) {
        List<Item> items = new ArrayList<>();
        if (rows == null) return items;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = clean(row.optString("Id"));
            String type = row.optString("Type");
            if (id.isEmpty() || row.isNull("Id") || !("Movie".equals(type) || "Episode".equals(type) || "Series".equals(type))) continue;
            String name = row.isNull("Name") ? id : row.optString("Name", id);
            if ("Episode".equals(type)) {
                String series = row.isNull("SeriesName") ? "" : clean(row.optString("SeriesName"));
                int season = row.optInt("ParentIndexNumber", -1);
                int episode = row.optInt("IndexNumber", -1);
                String number = season >= 0 && episode >= 0
                        ? String.format(Locale.ROOT, "S%02dE%02d · ", season, episode) : "";
                name = "单集 · " + (series.isEmpty() ? "" : series + " · ") + number + name;
            } else if("Movie".equals(type)) {
                int year = row.optInt("ProductionYear", 0);
                name = "电影 · " + name + (year > 0 ? "（" + year + "）" : "");
            } else name="剧集 · "+name;
            items.add(new Item(id, name, type));
        }
        return items;
    }
}