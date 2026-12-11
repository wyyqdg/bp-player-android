package com.yamada.embypocket;

import android.content.Context;

/** Only the four preference accessors CapyBackup reads; no DAV client or endpoint exists. */
final class WebDav {
    static String url(Context c) { return "https://dav.backup.invalid/synthetic"; }
    static String user(Context c) { return "fixture-dav-user"; }
    static String pass(Context c) { return "fixture-dav-secret"; }
    static String dir(Context c) { return "/Synthetic BP/"; }
}
