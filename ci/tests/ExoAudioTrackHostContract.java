package com.yamada.embypocket.play;

import androidx.media3.common.C;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import java.util.ArrayList;
import java.util.List;

public final class ExoAudioTrackHostContract {
    interface AudioSelector { void selectAudioTrack(int index); }

    static final class ExoHarness implements AudioSelector {
        ExoPlayer player;
        /* EXO_PRODUCTION_METHOD */
    }

    static final class FakeTrack { final String id; FakeTrack(String id) { this.id = id; } }
    static final class MpvHarness implements AudioSelector {
        final List<FakeTrack> audioTracks = new ArrayList<>();
        final List<String> commands = new ArrayList<>();
        void cmd(String... args) { commands.add(String.join(" ", args)); }
        /* MPV_PRODUCTION_METHOD */
    }

    private static int checks;
    private static int failures;
    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) { failures++; System.err.println("FAIL: " + message); }
    }

    public static void main(String[] args) {
        runExo();
        runMpv();
        System.out.println("EXO/MPV audio track contract: " + checks + " checks, " + failures + " failures");
        if (failures != 0) System.exit(1);
    }

    private static void runExo() {
        ExoHarness absent = new ExoHarness();
        absent.selectAudioTrack(-1);
        check(true, "null player is a no-op");

        ExoHarness exo = new ExoHarness();
        Tracks.Group video = new Tracks.Group(C.TRACK_TYPE_VIDEO, 1, new TrackGroup("video"));
        Tracks.Group audioA = new Tracks.Group(C.TRACK_TYPE_AUDIO, 2, new TrackGroup("audio-a"));
        Tracks.Group audioB = new Tracks.Group(C.TRACK_TYPE_AUDIO, 1, new TrackGroup("audio-b"));
        exo.player = new ExoPlayer(new Tracks(video, audioA, audioB));

        exo.selectAudioTrack(-1);
        check(exo.player.getTrackSelectionParameters().isTrackTypeDisabled(C.TRACK_TYPE_AUDIO),
                "negative ordinal disables EXO audio tracks");

        exo.selectAudioTrack(2);
        TrackSelectionParameters restored = exo.player.getTrackSelectionParameters();
        check(!restored.isTrackTypeDisabled(C.TRACK_TYPE_AUDIO),
                "nonnegative ordinal re-enables EXO audio after off");
        check(restored.getOverride() != null
                        && "audio-b".equals(restored.getOverride().group.id)
                        && restored.getOverride().trackIndex == 0,
                "flattened ordinal maps to the matching audio group and local index");

        exo.selectAudioTrack(99);
        check(exo.player.getTrackSelectionParameters().getOverride() == restored.getOverride(),
                "out-of-range ordinal leaves the last valid override untouched");
    }

    private static void runMpv() {
        MpvHarness mpv = new MpvHarness();
        mpv.audioTracks.add(new FakeTrack("3"));
        mpv.audioTracks.add(new FakeTrack("7"));
        mpv.selectAudioTrack(-1);
        check(mpv.commands.size() == 1 && "set aid no".equals(mpv.commands.get(0)),
                "negative ordinal disables MPV audio track");
        mpv.selectAudioTrack(1);
        check(mpv.commands.size() == 2 && "set aid 7".equals(mpv.commands.get(1)),
                "valid ordinal selects the corresponding MPV track id");
        mpv.selectAudioTrack(2);
        check(mpv.commands.size() == 2, "out-of-range ordinal sends no MPV command");
    }
}
