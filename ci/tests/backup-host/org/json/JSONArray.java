package org.json;

import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class JSONArray {
    private final List<Object> values = new ArrayList<>();
    public JSONArray() {}
    public JSONArray(String text) throws JSONException {
        try {
            Object parsed = JsonParser.any().from(text);
            if (!(parsed instanceof Collection)) throw new JSONException("Expected JSON array");
            fill((Collection<?>) parsed);
        } catch (JSONException ex) { throw ex; }
        catch (Exception ex) { throw new JSONException("Malformed JSON array", ex); }
    }
    JSONArray(Collection<?> source) { fill(source); }
    private void fill(Collection<?> source) { for (Object value : source) values.add(JSONObject.wrap(value)); }
    public JSONArray put(Object value) { values.add(JSONObject.wrap(value)); return this; }
    public int length() { return values.size(); }
    public Object opt(int i) { return i < 0 || i >= values.size() ? null : values.get(i); }
    public JSONObject optJSONObject(int i) { Object v = opt(i); return v instanceof JSONObject ? (JSONObject) v : null; }
    public String optString(int i) { Object v = opt(i); return v == null ? "" : String.valueOf(v); }
    List<Object> raw() { List<Object> out = new ArrayList<>(); for (Object v : values) out.add(JSONObject.raw(v)); return out; }
    public String toString() { return JsonWriter.string(raw()); }
}
