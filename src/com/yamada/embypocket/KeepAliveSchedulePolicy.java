package com.yamada.embypocket;

/** Time decisions shared with the host contract; playback and persistence remain in Jobs. */
final class KeepAliveSchedulePolicy {
    private KeepAliveSchedulePolicy() {}

    /** Preserve a future plan; an overdue/absent plan waits for the existing retry interval. */
    static long afterManualStop(long nextDue, long now, long retry) {
        if (nextDue > now) return nextDue;
        return now + retry;
    }
}
