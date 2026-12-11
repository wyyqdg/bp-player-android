package com.yamada.embypocket;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Pure policy for device-local monthly viewing and deterministic media rotation. */
final class KeepAliveCalendar {
    static final int DEFAULT_GOAL_HOURS = 20;
    static final int MIN_GOAL_HOURS = 1;
    static final int MAX_GOAL_HOURS = 744;
    static final long HOUR_MS = 3_600_000L;

    private KeepAliveCalendar() {}

    static String monthKey(long epochMillis, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone == null ? TimeZone.getDefault() : zone, Locale.ROOT);
        c.setTimeInMillis(epochMillis);
        return String.format(Locale.ROOT, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1);
    }

    static int clampGoalHours(int hours) {
        return Math.max(MIN_GOAL_HOURS, Math.min(MAX_GOAL_HOURS, hours));
    }

    static long resetForMonth(String storedMonth, long totalMs, String nowMonth) {
        return nowMonth != null && nowMonth.equals(storedMonth) ? Math.max(0L, totalMs) : 0L;
    }

    static long addProgress(long totalMs, long deltaMs) {
        if (deltaMs <= 0) return Math.max(0L, totalMs);
        long base = Math.max(0L, totalMs);
        return Long.MAX_VALUE - base < deltaMs ? Long.MAX_VALUE : base + deltaMs;
    }

    static boolean goalReached(long totalMs, int goalHours) {
        return Math.max(0L, totalMs) >= clampGoalHours(goalHours) * HOUR_MS;
    }

    static long nextMonthStart(long epochMillis, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone == null ? TimeZone.getDefault() : zone, Locale.ROOT);
        c.setTimeInMillis(epochMillis);
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.MONTH, 1);
        return c.getTimeInMillis();
    }

    static boolean playableType(String type) {
        return "Movie".equals(type) || "Episode".equals(type);
    }

    static final class Entry {
        final String id, type;
        final int season, episode;
        Entry(String id, String type, int season, int episode) {
            this.id = id == null ? "" : id;
            this.type = type == null ? "" : type;
            this.season = season;
            this.episode = episode;
        }
    }

    static List<Entry> playableOnly(List<Entry> source) {
        ArrayList<Entry> result = new ArrayList<>();
        if (source != null) for (Entry e : source)
            if (e != null && !e.id.isEmpty() && playableType(e.type)) result.add(e);
        return result;
    }

    static List<Entry> orderedEpisodes(List<Entry> source) {
        ArrayList<Entry> result = new ArrayList<>();
        if (source != null) for (Entry e : source)
            if (e != null && !e.id.isEmpty() && "Episode".equals(e.type)) result.add(e);
        Collections.sort(result, new Comparator<Entry>() {
            private int cmp(int a,int b){return a<b?-1:a==b?0:1;}
            @Override public int compare(Entry a, Entry b) {
                int c = cmp(a.season,b.season);
                if (c != 0) return c;
                c = cmp(a.episode,b.episode);
                if (c != 0) return c;
                return a.id.compareTo(b.id);
            }
        });
        return result;
    }

    static Entry nextDifferent(List<Entry> source, String currentId) {
        List<Entry> rows = playableOnly(source);
        if (rows.size() < 2) return null;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id.equals(currentId)) return rows.get((i + 1) % rows.size());
        }
        return rows.get(0);
    }

    static Entry nextEpisode(List<Entry> source, String currentEpisodeId) {
        List<Entry> rows = orderedEpisodes(source);
        if (rows.isEmpty()) return null;
        for (int i = 0; i < rows.size(); i++)
            if (rows.get(i).id.equals(currentEpisodeId)) return rows.get((i + 1) % rows.size());
        return rows.get(0);
    }
}
