package com.yamada.embypocket;

import android.content.Context;

/** Geometry shared by the TV home shelves and watch rails, in the page's own pixels. */
final class TvHomeLayout {
    private TvHomeLayout() {}

    static int pageWidth(Context c, int measured) {
        // Before the first measure use a modest placeholder; the layout callback reflows it.
        return measured > 0 ? measured : Ui.dp(c, 640);
    }

    static int padding(Context c, int width) {
        return TvLayout.pagePadding(c, pageWidth(c, width));
    }

    static int contentWidth(Context c, int width) {
        int page = pageWidth(c, width);
        return Math.max(1, page - 2 * padding(c, page));
    }

    static int resumeWidth(Context c, int available) {
        // Keep the 16:9 picture readable without letting two cards consume the whole shelf.
        // Text sizes stay in the presenters; this changes only the picture/card footprint.
        return cardWidth(c, available, 190, 230, 215);
    }

    static int posterWidth(Context c, int available) {
        return cardWidth(c, available, 116, 144, 128);
    }

    /**
     * Fixed spacing for the four-card Featured row: three equally sized 16:9 title cards
     * and a fourth "view all" tile. For density 1.75, 1820px content gives 441px cards
     * with 18px gaps; 1182px content gives 282px cards with the same gap.
     */
    static int homeFeaturedGap(Context c) {
        return Math.max(1, Ui.dp(c, 10));
    }

    /** Card width when all four Featured slots, including View All, share one row. */
    static int homeFeaturedWidth(Context c, int available) {
        int width = Math.max(1, available);
        long gaps = 3L * homeFeaturedGap(c);
        int fitted = (int) Math.max(1L, ((long) width - gaps) / 4L);
        return Math.min(width, fitted);
    }

    /**
     * Window-adaptive picture hero: grows toward 54% on large TV windows and stays shorter
     * on 720p so the 16:9 choice row and the next shelf heading can enter the first screen.
     * Height is always clamped to the real available viewport, including very short windows.
     * At 1920x1080 this is 583px; at 1280x720 it is 331px (density 1.75).
     */
    static int homeFeaturedHeight(Context c, int viewportHeight) {
        if (viewportHeight <= 0) return 1;
        float ratio;
        if (viewportHeight <= 720) ratio = .46f;
        else if (viewportHeight >= 960) ratio = .54f;
        else ratio = .46f + .08f * (viewportHeight - 720) / 240f;
        int desired = Math.round(viewportHeight * ratio);
        int minimum = Ui.dp(c, 160);
        return Math.max(1, Math.min(viewportHeight, Math.max(minimum, desired)));
    }

    static int cardWidth(Context c, int available, int minDp, int maxDp, int targetDp) {
        int gap = Ui.dp(c, 16);
        int width = Math.max(1, available);
        int slots = Math.max(1, (width + gap) / (Ui.dp(c, targetDp) + gap));
        int fitted = (width - (slots - 1) * gap) / slots;
        return Math.min(width, Math.max(Ui.dp(c, minDp), Math.min(Ui.dp(c, maxDp), fitted)));
    }

}
