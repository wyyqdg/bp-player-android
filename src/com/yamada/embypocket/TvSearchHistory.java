package com.yamada.embypocket;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Local-only recent query list for the TV search field. It never leaves the device. */
final class TvSearchHistory {
    private static final String PREFS = "embypocket_tv_search";
    private static final String KEY = "recent_queries";
    private static final int LIMIT = 8;
    private static final int MAX_CHARS = 80;

    private TvSearchHistory() {}

    static List<String> load(Context context) {
        List<String> result = new ArrayList<>();
        if (context == null) return result;
        try {
            SharedPreferences prefs = prefs(context);
            String raw = prefs.getString(KEY, "");
            if (raw == null || raw.isEmpty()) return result;
            JSONArray values = new JSONArray(raw);
            for (int i = 0; i < values.length() && result.size() < LIMIT; i++) {
                String term = clean(values.optString(i, ""));
                if (!term.isEmpty() && !contains(result, term)) result.add(term);
            }
        } catch (Throwable ignored) {}
        return result;
    }

    static void remember(Context context, String query) {
        String term = clean(query);
        if (context == null || term.isEmpty()) return;
        try {
            List<String> next = load(context);
            remove(next, term);
            next.add(0, term);
            while (next.size() > LIMIT) next.remove(next.size() - 1);
            JSONArray values = new JSONArray();
            for (String item : next) values.put(item);
            prefs(context).edit().putString(KEY, values.toString()).apply();
        } catch (Throwable ignored) {}
    }

    static void clear(Context context) {
        if (context == null) return;
        try {
            prefs(context).edit().remove(KEY).apply();
        } catch (Throwable ignored) {}
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String clean(String raw) {
        if (raw == null) return "";
        String term = raw.trim().replaceAll("\\s+", " ");
        if (term.length() > MAX_CHARS) term = term.substring(0, MAX_CHARS).trim();
        return term;
    }

    private static boolean contains(List<String> values, String term) {
        for (String value : values) if (value.equalsIgnoreCase(term)) return true;
        return false;
    }

    private static void remove(List<String> values, String term) {
        for (int i = values.size() - 1; i >= 0; i--) {
            if (values.get(i).equalsIgnoreCase(term)) values.remove(i);
        }
    }
}
