package android.util;

/** Small host-test stand-in for Android's Base64 helper. */
public final class Base64 {
    public static final int NO_WRAP = 2;
    private Base64() {}
    public static String encodeToString(byte[] value, int flags) {
        return java.util.Base64.getEncoder().withoutPadding().encodeToString(value);
    }
}
