package android.content;

import android.content.res.AssetManager;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A fresh per-case directory and in-memory typed preferences, all synthetic. */
public final class Context {
    public static final int MODE_PRIVATE = 0;
    private final File files;
    private final AssetManager assets;
    private final Map<String, SharedPreferences> prefs = new LinkedHashMap<>();
    public Context(File files, String capyTemplate) { this.files = files; assets = new AssetManager(capyTemplate); }
    public Context getApplicationContext() { return this; }
    public File getFilesDir() { return files; }
    public AssetManager getAssets() { return assets; }
    public synchronized SharedPreferences getSharedPreferences(String name, int mode) {
        SharedPreferences result = prefs.get(name);
        if (result == null) { result = new MemoryPrefs(); prefs.put(name, result); }
        return result;
    }
    private static final class MemoryPrefs implements SharedPreferences {
        private final Map<String, Object> values = new LinkedHashMap<>();
        public synchronized Map<String, ?> getAll() { return new LinkedHashMap<>(values); }
        public synchronized String getString(String key, String fallback) { Object value = values.get(key); return value instanceof String ? (String) value : fallback; }
        public SharedPreferences.Editor edit() {
            return new SharedPreferences.Editor() {
                final Map<String, Object> pending = new LinkedHashMap<>();
                boolean clear;
                public SharedPreferences.Editor putBoolean(String key, boolean value) { pending.put(key, value); return this; }
                public SharedPreferences.Editor putInt(String key, int value) { pending.put(key, value); return this; }
                public SharedPreferences.Editor putLong(String key, long value) { pending.put(key, value); return this; }
                public SharedPreferences.Editor putFloat(String key, float value) { pending.put(key, value); return this; }
                public SharedPreferences.Editor putString(String key, String value) { pending.put(key, value); return this; }
                public SharedPreferences.Editor putStringSet(String key, Set<String> value) { pending.put(key, new HashSet<>(value)); return this; }
                public SharedPreferences.Editor clear() { clear = true; return this; }
                public void apply() { commit(); }
                public boolean commit() { synchronized (MemoryPrefs.this) { if (clear) values.clear(); values.putAll(pending); } return true; }
            };
        }
    }
}
