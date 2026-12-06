package com.yamada.embypocket;

import android.content.Context;
import android.content.res.Configuration;

/** 手机 / 平板共用的版式开关：平板上限制内容宽度、增加列数。 */
final class LayoutConfig {
    private LayoutConfig() {}

    static boolean isTablet(Context c) {
        if (c == null) return false;
        Configuration cfg = c.getResources().getConfiguration();
        return cfg.smallestScreenWidthDp >= 600;
    }

    /** 内容最大宽度（px）；手机上不限制。 */
    static int contentMaxWidth(Context c) {
        // A television is not a tablet: 820dp leaves two dead margins on a 1080p set.
        // Give TV pages a wider column so the poster, the play row and the episode rail
        // actually use the screen.
        if (TvUi.isTv(c)) return Ui.dp(c, 1100);
        return isTablet(c) ? Ui.dp(c, 820) : Integer.MAX_VALUE;
    }

    /** 把内容居中：返回左右应额外增加的留白。 */
    static int sideInset(Context c, int width) {
        int max = contentMaxWidth(c);
        if (max == Integer.MAX_VALUE || width <= max) return 0;
        return (width - max) / 2;
    }

    /** 网格列数：按可用宽度算，手机 3~4 列，平板自动铺开。 */
    static int gridColumns(Context c, int availableWidth, int minCellDp, int fallback) {
        if (availableWidth <= 0) return fallback;
        int cell = Math.max(1, Ui.dp(c, minCellDp));
        int count = Math.max(2, availableWidth / cell);
        int columns = Math.max(fallback, count);
        // Ten-foot: 8 columns on a 1080p set shrinks every poster to a stamp. Six keeps the
        // grid readable from the couch without wasting the width.
        if (TvUi.isTv(c)) return Math.max(3, Math.min(6, columns));
        return Math.min(8, columns);
    }
}
