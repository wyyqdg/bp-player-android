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
        return Math.max(fallback, Math.min(8, count));
    }
}
