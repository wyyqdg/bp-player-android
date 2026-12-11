package android.util;

/** DEFAULT/NO_WRAP inputs used by backup codecs; Android URL_SAFE flags are not used. */
public final class Base64 {
    public static final int DEFAULT = 0;
    public static final int NO_WRAP = 2;
    public static String encodeToString(byte[] bytes, int flags) {
        return java.util.Base64.getEncoder().encodeToString(bytes);
    }
    public static byte[] decode(String text, int flags) {
        return java.util.Base64.getDecoder().decode(text.replaceAll("[\\t\\n\\r ]", ""));
    }
}
