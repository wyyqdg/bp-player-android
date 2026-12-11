package com.yamada.embypocket;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Host-side contract for VideoCaps: decode input capability is independent of the display.
 *
 * The fixture declares a 4096x2160 HEVC decoder and a 1920 panel, then checks that the
 * advertised decode size stays 4096/4K and a 4096x2160 source is not flagged tooLarge.
 * A second decoder capped at 1920 must still report a 3840x2160 source as over the limit,
 * so removing the panel clamp does not turn into advertising everything.
 *
 * Run twice in fresh JVMs: default = capability fixture, "unknown" = empty codec list.
 */
public final class VideoCapsContract {
    private static int checks;
    private static int failures;

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) {
            failures++;
            System.err.println("FAIL: " + message);
        }
    }

    public static void main(String[] args) {
        String mode = args.length > 0 ? args[0] : "capability";
        if ("unknown".equals(mode)) {
            runUnknownFallback();
        } else {
            runCapability();
        }
        System.out.println("VideoCaps contract[" + mode + "]: "
                + checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }

    private static void runCapability() {
        // UI output is 1080p; the decoder inventory below is what VideoCaps must trust.
        int[] panel = {PocketApp.ctx().getResources().getDisplayMetrics().widthPixels,
                PocketApp.ctx().getResources().getDisplayMetrics().heightPixels};
        check(panel[0] == 1920 && panel[1] == 1080,
                "fixture panel is not 1920x1080: " + panel[0] + "x" + panel[1]);

        MediaCodecList.install(
                decoder(4096, 2160, "video/hevc"),
                decoder(1920, 1088, "video/avc"));

        int[] hevc = VideoCaps.maxFrameFor("hevc");
        check(is(hevc, 4096, 2160), "hevc decode cap clamped to panel? got " + show(hevc));

        int[] all = VideoCaps.maxFrame();
        check(is(all, 4096, 2160), "global decode cap clamped to panel? got " + show(all));

        check(!VideoCaps.exceedsDevice(videoSource("hevc", 4096, 2160)),
                "4096x2160 hevc source falsely reported tooLarge");
        check(!VideoCaps.exceedsDevice(videoSource("hevc", 3840, 2160)),
                "3840x2160 hevc source falsely reported tooLarge");

        int[] avc = VideoCaps.maxFrameFor("h264");
        check(is(avc, 1920, 1088), "h264 real ceiling mishandled: " + show(avc));
        check(VideoCaps.exceedsDevice(videoSource("h264", 3840, 2160)),
                "3840x2160 h264 source not reported over the 1920 ceiling");
        check(!VideoCaps.exceedsDevice(videoSource("h264", 1920, 1080)),
                "1920x1080 h264 source falsely reported tooLarge");

        // Callers must not be able to mutate the per-codec cache through a returned array.
        hevc[0] = 1;
        hevc[1] = 1;
        check(is(VideoCaps.maxFrameFor("hevc"), 4096, 2160),
                "maxFrameFor leaked mutable cache state");
        all[0] = 1;
        all[1] = 1;
        check(is(VideoCaps.maxFrame(), 4096, 2160),
                "maxFrame leaked mutable cache state");
        avc[0] = 1;
        check(is(VideoCaps.maxFrameFor("h264"), 1920, 1088),
                "h264 cache leaked mutable state");
    }

    private static void runUnknownFallback() {
        MediaCodecList.install();
        check(is(VideoCaps.maxFrame(), 1920, 1080),
                "unknown device did not fall back to 1080p: " + show(VideoCaps.maxFrame()));
        check(is(VideoCaps.maxFrameFor("hevc"), 1920, 1080),
                "unknown hevc did not fall back to 1080p");
    }

    private static MediaCodecInfo decoder(int maxWidth, int maxHeight, String... types) {
        MediaCodecInfo.VideoCapabilities cap =
                new MediaCodecInfo.VideoCapabilities(maxWidth, maxHeight);
        MediaCodecInfo.VideoCapabilities[] caps =
                new MediaCodecInfo.VideoCapabilities[types.length];
        for (int i = 0; i < caps.length; i++) caps[i] = cap;
        return new MediaCodecInfo(types, caps);
    }

    private static JSONObject videoSource(String codec, int width, int height) {
        return new JSONObject(
                "Width", width,
                "Height", height,
                "MediaStreams", new JSONArray(new JSONObject(
                        "Type", "Video",
                        "Codec", codec,
                        "Width", width,
                        "Height", height)));
    }

    private static boolean is(int[] size, int width, int height) {
        return size != null && size.length == 2 && size[0] == width && size[1] == height;
    }

    private static String show(int[] size) {
        return size == null ? "null" : size[0] + "x" + size[1];
    }
}
