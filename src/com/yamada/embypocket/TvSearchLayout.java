package com.yamada.embypocket;

import android.content.Context;

/** Pixel geometry and type scale for the ten-foot search surface. */
final class TvSearchLayout {
    private TvSearchLayout() {}

    static int headerHeight(Context c) { return Ui.dp(c, 64); }
    static int backSize(Context c) { return Ui.dp(c, 60); }
    static int fieldHeight(Context c) { return Ui.dp(c, 64); }
    static int actionWidth(Context c) { return Ui.dp(c, 96); }
    static int horizontalGap(Context c) { return Ui.dp(c, 18); }
    static int verticalGap(Context c) { return Ui.dp(c, 22); }
    static int minCardWidth(Context c) { return Ui.dp(c, 150); }
    static int chipHeight(Context c) { return Ui.dp(c, 46); }
    static int chipMaxWidth(Context c) { return Ui.dp(c, 280); }
    static int historyHeight(Context c) { return Ui.dp(c, 52); }

    static int scopeWidth(Context c, int inner) {
        int available = Math.max(1, inner - Ui.dp(c, 72));
        return Math.max(Ui.dp(c, 140), Math.min(Ui.dp(c, 252), available));
    }

    /** Same cap as the phone grid, but a television card must stay readable from a couch. */
    static int gridColumns(int inner, int gap, int preferred) {
        return Math.max(1, Math.min(6, (Math.max(1, inner) + gap) / Math.max(1, preferred + gap)));
    }

    static float titleSize(Context c) { return 32f; }
    static float inputSize(Context c) { return 18f; }
    static float bodySize(Context c) { return 17f; }
    static float actionSize(Context c) { return 17f; }
    static float historySize(Context c) { return 16f; }
    static float cardNameSize(Context c) { return 17f; }
    static float cardMetaSize(Context c) { return 14f; }
}
