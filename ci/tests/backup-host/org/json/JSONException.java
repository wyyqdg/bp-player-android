package org.json;

/** Host API bridge exception; parsing itself is supplied by bundled nanojson. */
public class JSONException extends Exception {
    public JSONException(String message) { super(message); }
    public JSONException(String message, Throwable cause) { super(message, cause); }
}
