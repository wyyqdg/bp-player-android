package com.yamada.embypocket;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Host contract for audio/subtitle identity, matching and remembered-choice semantics. */
public final class PlayerTrackMemoryContract {
    private static int checks;
    private static int failures;

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) { failures++; System.err.println("FAIL: " + message); }
    }

    private static JSONObject stream(String type, String lang, String codec, String layout,
                                     String title, String display, int index) {
        JSONObject s = new JSONObject();
        s.put("Type", type);
        s.put("Language", lang);
        s.put("Codec", codec);
        s.put("ChannelLayout", layout);
        s.put("Title", title);
        s.put("DisplayTitle", display);
        s.put("Index", index);
        s.put("Channels", 6);
        return s;
    }

    private static JSONObject source(String id, JSONObject... streams) {
        JSONObject src = new JSONObject();
        src.put("Id", id);
        JSONArray arr = new JSONArray();
        for (JSONObject s : streams) arr.add(s);
        src.put("MediaStreams", arr);
        return src;
    }

    private static JSONObject detail(JSONObject... sources) {
        JSONObject d = new JSONObject();
        JSONArray arr = new JSONArray();
        for (JSONObject s : sources) arr.add(s);
        d.put("MediaSources", arr);
        return d;
    }

    public static void main(String[] args) {
        runAudioParse();
        runAudioMatch();
        runAudioPrefs();
        runSubtitleParse();
        runSubtitleMatch();
        runSubtitlePrefs();
        System.out.println("Player track memory contract: " + checks + " checks, " + failures + " failures");
        if (failures != 0) System.exit(1);
    }

    private static void runAudioParse() {
        JSONObject a = source("A", stream("Audio", "eng", "aac", "2.0", "Stereo", "English AAC 2.0", 1));
        JSONObject b = source("B",
                stream("Audio", "jpn", "eac3", "5.1", "Main", "Japanese EAC3 5.1", 3),
                stream("Video", "", "hevc", "", "", "", 4),
                stream("Audio", "eng", "aac", "2.0", "Commentary", "English AAC 2.0", 5),
                stream("Subtitle", "chi", "pgs", "", "Simplified", "", 6));
        JSONObject d = detail(a, b);

        List<AudioTracks.Track> picked = AudioTracks.parse(d, "B");
        check(picked.size() == 2, "audio parse keeps only B's two audio streams");
        check(picked.get(0).ordinal == 0 && picked.get(1).ordinal == 1,
                "audio ordinals are zero-based among audio streams, not container indices");
        check(picked.get(0).streamIndex == 3, "audio streamIndex keeps the container index");
        check("jpn|eac3|5.1|main".equals(picked.get(0).key), "audio key is language|codec|layout|title");
        check(AudioTracks.parse(d).size() == 1, "unknown source id falls back to the first media source");
        check(AudioTracks.parse(null, "B").isEmpty(), "null detail yields no audio tracks");
    }

    private static void runAudioMatch() {
        JSONObject src = source("S",
                stream("Audio", "eng", "aac", "5.1", "Main", "", 1),
                stream("Audio", "eng", "eac3", "5.1", "Main", "", 2),
                stream("Audio", "jpn", "aac", "2.0", "Main", "", 3));
        List<AudioTracks.Track> tracks = AudioTracks.parse(detail(src), "S");

        check(AudioTracks.match(tracks, "jpn|aac|2.0|main") == 2, "exact audio key match");
        check(AudioTracks.match(tracks, "eng|eac3|5.1|main") == 1, "same language+codec match");
        check(AudioTracks.match(tracks, "eng|opus|7.1|main") == 0, "same language fallback when codec changed");
        check(AudioTracks.match(tracks, "fra|aac|2.0|main") == -1, "missing language does not match");
        check(AudioTracks.match(tracks, "") == -1 && AudioTracks.match(tracks, "bad") == -1,
                "empty or malformed remembered key is ignored");
        check(AudioTracks.isKey("eng|aac|5.1|main") && !AudioTracks.isKey("eng|aac|5.1"),
                "audio key shape requires four slots");
    }

    private static void runAudioPrefs() {
        android.content.Context ctx = new android.content.Context();
        check(!AudioPrefs.remember(ctx), "audio remember is off by default");
        AudioPrefs.setRemember(ctx, true);
        check(AudioPrefs.remember(ctx), "audio remember flag persists");

        AudioPrefs.setLast(ctx, "eng|eac3|5.1|main", "English EAC3 5.1");
        check("eng|eac3|5.1|main".equals(AudioPrefs.lastKey(ctx)), "valid audio key stored");
        check("English EAC3 5.1".equals(AudioPrefs.lastLabel(ctx)), "audio label stored with key");

        AudioPrefs.setLast(ctx, "not-a-key", "Broken");
        check("".equals(AudioPrefs.lastKey(ctx)) && "".equals(AudioPrefs.lastLabel(ctx)),
                "invalid audio key clears both key and label");

        AudioPrefs.setLast(ctx, "eng|aac|2.0|stereo", "English AAC 2.0");
        AudioPrefs.clear(ctx);
        check("".equals(AudioPrefs.lastKey(ctx)) && "".equals(AudioPrefs.lastLabel(ctx)),
                "clear removes audio memory");
        check(AudioPrefs.remember(ctx), "clear does not reset the remember switch");
    }

    private static void runSubtitleParse() {
        JSONObject a = source("A", stream("Subtitle", "chi", "pgs", "", "A", "", 1));
        JSONObject b = source("B",
                stream("Subtitle", "chi", "pgs", "", "Simplified", "", 3),
                stream("Audio", "eng", "aac", "", "", "", 4),
                stream("Subtitle", "eng", "srt", "", "Forced", "", 5));
        List<Subtitles.Track> subs = Subtitles.parse(detail(a, b), "B");
        check(subs.size() == 2, "subtitle parse keeps only B's subtitle streams");
        check(subs.get(0).ordinal == 0 && subs.get(1).ordinal == 1, "subtitle ordinals are zero-based among subtitles");
        check("chi|simplified|pgs".equals(subs.get(0).key), "subtitle key is language|title|codec");
    }

    private static void runSubtitleMatch() {
        JSONObject src = source("S",
                stream("Subtitle", "chi", "pgs", "", "Simplified", "", 1),
                stream("Subtitle", "chi", "srt", "", "Simplified", "", 2),
                stream("Subtitle", "eng", "srt", "", "Forced", "", 3));
        List<Subtitles.Track> subs = Subtitles.parse(detail(src), "S");
        check(Subtitles.match(subs, "chi|simplified|srt") == 1, "exact subtitle key match");
        check(Subtitles.match(subs, "chi|simplified|ass") == 0, "same language+title survives codec change");
        check(Subtitles.match(subs, "chi|other|ass") == 0, "same language fallback");
        check(Subtitles.match(subs, "jpn|x|srt") == -1, "missing subtitle language does not match");
        check("und||".equals(Subtitles.key("", "", "")), "blank subtitle fields get und so they never equal the OFF sentinel");
        check(Subtitles.isKey("chi|simplified|pgs") && !Subtitles.isKey("chi|simplified"),
                "subtitle key shape requires three slots");
    }

    private static void runSubtitlePrefs() {
        android.content.Context ctx = new android.content.Context();
        check(!SubtitlePrefs.remember(ctx), "subtitle remember is off by default");
        SubtitlePrefs.setRemember(ctx, true);
        SubtitlePrefs.setOff(ctx);
        check(SubtitlePrefs.OFF_KEY.equals(SubtitlePrefs.lastKey(ctx)), "OFF is stored as the explicit || sentinel");
        check("关闭字幕".equals(SubtitlePrefs.lastLabel(ctx)), "OFF label is recorded");

        SubtitlePrefs.setLast(ctx, "chi|simplified|pgs", "简体中文");
        check("chi|simplified|pgs".equals(SubtitlePrefs.lastKey(ctx)), "valid subtitle key replaces OFF");
        SubtitlePrefs.clear(ctx);
        check("".equals(SubtitlePrefs.lastKey(ctx)), "clear removes subtitle memory");
        check(SubtitlePrefs.remember(ctx), "clear does not reset the subtitle remember switch");
    }
}
