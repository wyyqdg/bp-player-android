package com.yamada.embypocket;

import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicInteger;

/** Explicit no-network boundary for import-login's background refresh. */
final class EmbyApi {
    static final AtomicInteger calls = new AtomicInteger();
    static JSONObject login(Server server, String user, String secret) throws Exception {
        calls.incrementAndGet();
        return new JSONObject().put("ok", false);
    }
}
