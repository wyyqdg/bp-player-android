package com.yamada.embypocket;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** Applies an appearance choice in one main-thread transaction before the next rendered frame. */
final class ThemeUiDispatcher {
    interface Target {
        void applyThemeSnapshot(Theme snapshot, long revision);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ThemeUiDispatcher() {}

    static void setLumenDay(Context context, boolean day) {
        dispatch(context, day, null);
    }

    static void setPreset(Context context, String preset) {
        dispatch(context, null, Theme.validPreset(preset));
    }

    private static void dispatch(Context context, Boolean requestedDay, String requestedPreset) {
        if (context == null) return;
        Context application = context.getApplicationContext();
        final Context app = application == null ? context : application;
        Runnable transaction = () -> {
            // Resolve the untouched dimension at execution time, rather than capturing a stale
            // day or preset in a switch animation or worker callback.
            Theme previous = Theme.load(app);
            long previousRevision = Theme.revision();
            boolean day = requestedDay == null ? previous.day : requestedDay;
            String preset = requestedPreset == null ? previous.preset : requestedPreset;
            Theme snapshot = Theme.commitAppearance(app, day, preset);
            long revision = Theme.revision();
            if (revision == previousRevision) return;

            UiStyle.refreshForTheme(() -> {
                for (Activity activity : UiStyle.observedActivities()) {
                    if (activity == null || activity.isFinishing() || activity.isDestroyed()) continue;
                    if (activity instanceof Target) {
                        ((Target) activity).applyThemeSnapshot(snapshot, revision);
                    }
                }
            });
        };
        // Immediate main-thread commits keep the switch's visual handoff in the same stack as
        // the settings rebuild. Posting it would lose that phase and permit a half-themed frame.
        if (Looper.myLooper() == Looper.getMainLooper()) transaction.run();
        else MAIN.post(transaction);
    }
}
