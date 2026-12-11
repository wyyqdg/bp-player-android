package com.yamada.embypocket;

/**
 * Legacy URL helper retained for DetailActivity. The home carousel and its trailer playback
 * views have been removed; this class creates no View, player, network request or timer.
 */
final class HeroPager {
    private HeroPager() {}

    static String youtubeIdOf(String url) {
        if (url == null) return "";
        String u = url;
        int i = u.indexOf("youtu.be/");
        if (i >= 0) {
            String rest = u.substring(i + 9);
            int cut = rest.indexOf('?');
            if (cut < 0) cut = rest.indexOf('&');
            return cut < 0 ? rest : rest.substring(0, cut);
        }
        i = u.indexOf("v=");
        if (i >= 0) {
            String rest = u.substring(i + 2);
            int cut = rest.indexOf('&');
            return cut < 0 ? rest : rest.substring(0, cut);
        }
        i = u.indexOf("/embed/");
        if (i >= 0) {
            String rest = u.substring(i + 7);
            int cut = rest.indexOf('?');
            return cut < 0 ? rest : rest.substring(0, cut);
        }
        return "";
    }

}
