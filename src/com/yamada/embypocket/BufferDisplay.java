package com.yamada.embypocket;

import java.util.Locale;

/** Formatting of the player's actual stream throughput, not all-device traffic. */
final class BufferDisplay {
    /** Only the rate: KB/s below one MiB/s, MB/s above. Zero shows as 0.0 KB/s. */
    static String speed(long bytesPerSecond) {
        long value=Math.max(0,bytesPerSecond);
        if(value<1024*1024) return String.format(Locale.US,"%.1f KB/s",value/1024.0);
        return String.format(Locale.US,"%.2f MB/s",value/(1024.0*1024));
    }
    /** Centre hint only; the rate lives in the top bar, so it is never repeated here. */
    static String status(boolean waiting) {
        return waiting?"缓冲中…":"";
    }
}
