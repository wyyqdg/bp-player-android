package com.yamada.embypocket;

/** App singleton boundary; the Store implementation itself is real production code. */
final class PocketApp {
    private static Store value;
    static Store store() { if (value == null) throw new AssertionError("Host store not installed"); return value; }
    static void install(Store store) { value = store; }
}
