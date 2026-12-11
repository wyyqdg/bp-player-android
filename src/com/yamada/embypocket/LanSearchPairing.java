package com.yamada.embypocket;

import java.util.UUID;

/** Search-only pairing contract; no Android or configuration storage dependency. */
final class LanSearchPairing {
    static final int MAX_QUERY_CHARS = 80;

    private LanSearchPairing() {}

    static String query(String raw) {
        String value = raw == null ? "" : raw;
        StringBuilder out = new StringBuilder(Math.min(value.length(), MAX_QUERY_CHARS));
        boolean space = false;
        for (int index = 0; index < value.length();) {
            int point = value.codePointAt(index);
            index += Character.charCount(point);
            if (Character.isWhitespace(point) || Character.isSpaceChar(point)) {
                space = out.length() > 0;
                continue;
            }
            if (Character.isISOControl(point) || point >= 0xd800 && point <= 0xdfff)
                throw new IllegalArgumentException("搜索词包含无效字符");
            if (space) out.append(' ');
            space = false;
            out.appendCodePoint(point);
            if (out.length() > MAX_QUERY_CHARS)
                throw new IllegalArgumentException("搜索词最多 80 个字符");
        }
        if (out.length() == 0) throw new IllegalArgumentException("请填写搜索词");
        return out.toString();
    }

    /** A result belongs to exactly the panel that launched it, and is consumed once. */
    static final class Attempt {
        private String session = "";

        String begin() {
            session = UUID.randomUUID().toString();
            return session;
        }

        boolean pending() { return !session.isEmpty(); }

        String consume(String returnedSession, String rawQuery) {
            if (session.isEmpty() || !session.equals(returnedSession)) return null;
            cancel();
            return query(rawQuery);
        }

        void cancel() { session = ""; }
    }
}
