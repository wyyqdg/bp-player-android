package android.content;

import java.util.HashMap;
import java.util.Map;

/** In-memory preferences only; tests must never reach a user's Android profile. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    private final Map<String, SharedPreferences> stores = new HashMap<>();
    public SharedPreferences getSharedPreferences(String name, int mode) {
        SharedPreferences value = stores.get(name);
        if (value == null) { value = new MemoryPreferences(); stores.put(name, value); }
        return value;
    }
    private static final class MemoryPreferences implements SharedPreferences {
        private final Map<String, String> values = new HashMap<>();
        public String getString(String key, String fallback) {
            String value = values.get(key); return value == null ? fallback : value;
        }
        public Editor edit() { return new MemoryEditor(); }
        private final class MemoryEditor implements Editor {
            private final Map<String, String> pending = new HashMap<>();
            public Editor putString(String key, String value) { pending.put(key, value); return this; }
            public void apply() { commit(); }
            public boolean commit() { values.putAll(pending); return true; }
        }
    }
}
