package org.json;

import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonWriter;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collection;

/** Only the Android org.json surface used by the unchanged backup sources.
 * Strict parsing/escaping comes from the already bundled nanojson.jar, not a test parser.
 * Android's lenient grammar and implementation-specific serialization are not modelled.
 */
public final class JSONObject {
    public static final Object NULL = new Object() {
        public boolean equals(Object other) { return other == null || other == this; }
        public int hashCode() { return 0; }
        public String toString() { return "null"; }
    };
    private final Map<String, Object> values = new LinkedHashMap<>();
    public JSONObject() {}
    public JSONObject(String text) throws JSONException {
        try {
            Object parsed = JsonParser.any().from(text);
            if (!(parsed instanceof Map)) throw new JSONException("Expected JSON object");
            fill((Map<?, ?>) parsed);
        } catch (JSONException ex) { throw ex; }
        catch (Exception ex) { throw new JSONException("Malformed JSON object", ex); }
    }
    JSONObject(Map<?, ?> source) { fill(source); }
    private void fill(Map<?, ?> source) {
        for (Map.Entry<?, ?> e : source.entrySet()) values.put(String.valueOf(e.getKey()), wrap(e.getValue()));
    }
    static Object wrap(Object value) {
        if (value == null) return NULL;
        if (value instanceof Map) return new JSONObject((Map<?, ?>) value);
        if (value instanceof Collection) return new JSONArray((Collection<?>) value);
        return value;
    }
    static Object raw(Object value) {
        if (value == NULL || value == null) return null;
        if (value instanceof JSONObject) {
            Map<String, Object> out = new LinkedHashMap<>();
            JSONObject object = (JSONObject) value;
            for (String key : object.values.keySet()) out.put(key, raw(object.values.get(key)));
            return out;
        }
        if (value instanceof JSONArray) return ((JSONArray) value).raw();
        return value;
    }
    public JSONObject put(String key, Object value) throws JSONException {
        if (key == null) throw new JSONException("Null key");
        if (value == null) values.remove(key); else values.put(key, wrap(value));
        return this;
    }
    public Object opt(String key) { return values.get(key); }
    public Object get(String key) throws JSONException {
        if (!values.containsKey(key)) throw new JSONException("Missing key: " + key);
        return values.get(key);
    }
    public boolean has(String key) { return values.containsKey(key); }
    public Object remove(String key) { return values.remove(key); }
    public int length() { return values.size(); }
    public Iterator<String> keys() { return values.keySet().iterator(); }
    public String optString(String key) { return optString(key, ""); }
    public String optString(String key, String fallback) {
        Object value = opt(key);
        return value == null ? fallback : String.valueOf(value);
    }
    public JSONArray optJSONArray(String key) { Object value = opt(key); return value instanceof JSONArray ? (JSONArray) value : null; }
    public JSONObject optJSONObject(String key) { Object value = opt(key); return value instanceof JSONObject ? (JSONObject) value : null; }
    public int optInt(String key) { return optInt(key, 0); }
    public int optInt(String key, int fallback) { Number n = number(opt(key)); return n == null ? fallback : n.intValue(); }
    public long optLong(String key) { return optLong(key, 0L); }
    public long optLong(String key, long fallback) { Number n = number(opt(key)); return n == null ? fallback : n.longValue(); }
    public double optDouble(String key) { return optDouble(key, Double.NaN); }
    public double optDouble(String key, double fallback) { Number n = number(opt(key)); return n == null ? fallback : n.doubleValue(); }
    private static Number number(Object value) {
        if (value instanceof Number) return (Number) value;
        if (value instanceof String) try { return Double.valueOf((String) value); } catch (NumberFormatException ignored) {}
        return null;
    }
    public boolean optBoolean(String key) { return optBoolean(key, false); }
    public boolean optBoolean(String key, boolean fallback) {
        Object value = opt(key);
        if (value instanceof Boolean) return (Boolean) value;
        if ("true".equalsIgnoreCase(String.valueOf(value))) return true;
        if ("false".equalsIgnoreCase(String.valueOf(value))) return false;
        return fallback;
    }
    public String toString() { return JsonWriter.string(raw(this)); }
}
