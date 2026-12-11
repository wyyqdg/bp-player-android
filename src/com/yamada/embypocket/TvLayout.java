package com.yamada.embypocket;

import android.content.Context;

/** Window-relative television geometry; never changes the device density or font scale. */
final class TvLayout {
    private TvLayout() {}

    static int pagePadding(Context context, int pageWidthPx) {
        int minimum = Ui.dp(context, pageWidthPx < Ui.dp(context, 600) ? 18 : 28);
        return Math.max(minimum, (pageWidthPx - Ui.dp(context, 1040)) / 2);
    }
}
