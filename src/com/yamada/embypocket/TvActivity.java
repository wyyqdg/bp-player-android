package com.yamada.embypocket;

import android.content.res.Configuration;
import android.util.DisplayMetrics;

/**
 * Base activity for the TV build: on a television/box it raises the effective
 * density and font scale so the phone layout becomes readable from the couch
 * (a 10-foot scale), while phones keep the exact original metrics.
 */
public class TvActivity extends android.app.Activity {

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(scale(base));
    }

    static android.content.Context scale(android.content.Context base) {
        if (base == null || !TvUi.isTv(base)) return base;
        try {
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            DisplayMetrics dm = base.getResources().getDisplayMetrics();
            int dpi = cfg.densityDpi > 0 ? cfg.densityDpi : dm.densityDpi;
            // 1080p boxes usually report 160dpi: bump to 240 so dp-sized cards grow ~1.5x.
            // 4K sets already report >= 320dpi and are left alone.
            if (dpi < 240) cfg.densityDpi = 240;
            cfg.fontScale = Math.max(cfg.fontScale, 1.25f);
            return base.createConfigurationContext(cfg);
        } catch (Throwable t) {
            return base;
        }
    }
}
