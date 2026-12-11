package com.yamada.embypocket;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;

/**
 * What this device can actually decode.
 *
 * The upstream profile advertises every codec and a 120 Mbps ceiling, so a 4K HEVC file is
 * handed to a decoder that cannot take it and the player shows a black frame while the clock
 * runs. This class reads MediaCodec's own VideoCapabilities and reports the codecs and the
 * largest frame the device really supports, so Emby can direct-play what works and transcode
 * the rest instead.
 */
final class VideoCaps {

    private static String cachedCodecs;
    private static int[] cachedSize;

    private VideoCaps() {}

    /** Comma-joined Emby codec names this device can decode, e.g. "h264,hevc". */
    static synchronized String directPlayCodecs() {
        if (cachedCodecs == null) cachedCodecs = buildCodecList();
        return cachedCodecs;
    }

    /** Largest decodable frame as {width, height}; falls back to 1080p when unknown. */
    static synchronized int[] maxFrame() {
        if (cachedSize == null) cachedSize = buildMaxFrame();
        return copy(cachedSize);
    }

    private static final String[][] MIME_TO_EMBY = {
            {MediaFormat.MIMETYPE_VIDEO_AVC, "h264"},
            {MediaFormat.MIMETYPE_VIDEO_HEVC, "hevc"},
            {MediaFormat.MIMETYPE_VIDEO_VP9, "vp9"},
            {MediaFormat.MIMETYPE_VIDEO_AV1, "av1"},
            {MediaFormat.MIMETYPE_VIDEO_VP8, "vp8"},
            {MediaFormat.MIMETYPE_VIDEO_MPEG4, "mpeg4"},
            {MediaFormat.MIMETYPE_VIDEO_MPEG2, "mpeg2video"},
    };

    private static String buildCodecList() {
        StringBuilder out = new StringBuilder();
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info == null || info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    for (String[] pair : MIME_TO_EMBY) {
                        if (pair[0].equalsIgnoreCase(type)) names.add(pair[1]);
                    }
                }
            }
            for (String name : names) {
                if (out.length() > 0) out.append(',');
                out.append(name);
            }
        } catch (Throwable ignored) {}
        // h264 is mandatory on every Android device since API 8.
        return out.length() > 0 ? out.toString() : "h264";
    }

    /** Largest frame this device can decode for one Emby codec name, e.g. "hevc". */
    static synchronized int[] maxFrameFor(String embyCodec) {
        String key = embyCodec == null ? "" : embyCodec.trim().toLowerCase();
        if (key.isEmpty()) return maxFrame();
        int[] size = cachedPerCodec.get(key);
        if (size == null) {
            size = buildMaxFrameFor(key);
            if (size == null) size = buildMaxFrame();
            cachedPerCodec.put(key, size);
        }
        return copy(size);
    }

    /**
     * Decode capability, never display capability.
     *
     * A 1080p television can still decode 4096x2160: the decoder writes frames the scaler
     * then fits to the panel. Capping the profile at the panel makes the server transcode
     * 4K sources the device could decode, so the probed decoder size is preserved as-is.
     */
    private static int[] copy(int[] size) {
        return size == null ? null : size.clone();
    }

    private static final java.util.HashMap<String, int[]> cachedPerCodec = new java.util.HashMap<>();

    private static int[] buildMaxFrameFor(String embyCodec) {
        String mime = null;
        for (String[] pair : MIME_TO_EMBY) {
            if (pair[1].equals(embyCodec)) { mime = pair[0]; break; }
        }
        if (mime == null) return null;
        int bestW = 0, bestH = 0;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info == null || info.isEncoder()) continue;
                boolean supports = false;
                for (String type : info.getSupportedTypes()) {
                    if (mime.equalsIgnoreCase(type)) { supports = true; break; }
                }
                if (!supports) continue;
                MediaCodecInfo.VideoCapabilities vc;
                try {
                    vc = info.getCapabilitiesForType(mime).getVideoCapabilities();
                } catch (Throwable t) {
                    continue;
                }
                if (vc == null) continue;
                for (int[] c : CANDIDATES) {
                    boolean ok;
                    try {
                        // getSupportedWidths().getUpper() lies on several boxes: it advertises
                        // 4096 while the decoder refuses a 3840x2076 frame at playback time.
                        // isSizeSupported is the same question the framework asks when the
                        // codec is configured, so the profile has to be built from it.
                        ok = vc.isSizeSupported(c[0], c[1]);
                    } catch (Throwable t) {
                        ok = false;
                    }
                    if (ok && (long) c[0] * c[1] > (long) bestW * bestH) {
                        bestW = c[0];
                        bestH = c[1];
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (bestW <= 0 || bestH <= 0) return null;
        return new int[] { bestW, bestH };
    }

    /** Resolutions worth advertising, largest first. */
    private static final int[][] CANDIDATES = {
            {4096, 2160}, {3840, 2160}, {2560, 1440}, {1920, 1088}, {1280, 720}, {854, 480}
    };

    /** Emby codec name of the source's video stream, or "" when the server did not say. */
    static String sourceVideoCodec(org.json.JSONObject source) {
        if (source == null) return "";
        org.json.JSONArray streams = source.optJSONArray("MediaStreams");
        if (streams != null) {
            for (int i = 0; i < streams.length(); i++) {
                org.json.JSONObject st = streams.optJSONObject(i);
                if (st == null || !"Video".equals(st.optString("Type"))) continue;
                return st.optString("Codec", "");
            }
        }
        return source.optString("VideoCodec", "");
    }

    /**
     * True when a MediaSources entry's video is larger than this device can decode, so the
     * caller must take the server's transcode instead of the original file.
     */
    static boolean exceedsDevice(org.json.JSONObject source) {
        if (source == null) return false;
        int w = source.optInt("Width", 0);
        int h = source.optInt("Height", 0);
        String codec = "";
        org.json.JSONArray streams = source.optJSONArray("MediaStreams");
        if (streams != null) {
            for (int i = 0; i < streams.length(); i++) {
                org.json.JSONObject st = streams.optJSONObject(i);
                if (st == null || !"Video".equals(st.optString("Type"))) continue;
                if (w <= 0) w = st.optInt("Width", 0);
                if (h <= 0) h = st.optInt("Height", 0);
                codec = st.optString("Codec", "");
                break;
            }
        }
        if (w <= 0 || h <= 0) return false;
        int[] max = maxFrameFor(codec);
        return w > max[0] || h > max[1];
    }

    private static int[] buildMaxFrame() {
        int bestW = 0, bestH = 0;
        for (String codec : directPlayCodecs().split(",")) {
            int[] cap = buildMaxFrameFor(codec.trim());
            if (cap == null) continue;
            if ((long) cap[0] * cap[1] > (long) bestW * bestH) { bestW = cap[0]; bestH = cap[1]; }
        }
        if (bestW <= 0 || bestH <= 0) return new int[] { 1920, 1080 };
        return new int[] { bestW, bestH };
    }
}