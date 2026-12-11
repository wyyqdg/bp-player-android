#!/usr/bin/env python3
"""Compile the current EXO/MPV audio-selection methods against local Media3 doubles."""
from pathlib import Path
import argparse
import os
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]

def extract(source, signature):
    start = source.index(signature)
    opening = source.index("{", start)
    tokens = re.finditer(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*[\s\S]*?\*/|[{}]', source[opening:])
    depth = 0
    for token in tokens:
        if token.group() == "{":
            depth += 1
        elif token.group() == "}":
            depth -= 1
            if depth == 0:
                return source[start:opening + token.end()]
    raise ValueError("Unclosed method: " + signature)

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--jdk", required=True, help="Absolute path to a local JDK")
args = parser.parse_args()
suffix = ".exe" if os.name == "nt" else ""
bin_dir = Path(args.jdk) / "bin"
javac = bin_dir / ("javac" + suffix)
java = bin_dir / ("java" + suffix)
if not javac.is_file() or not java.is_file():
    parser.error("--jdk must name a local JDK with javac and java")

exo_source = (ROOT / "src/com/yamada/embypocket/play/ExoBackend.java").read_text(encoding="utf-8")
mpv_source = (ROOT / "src/com/yamada/embypocket/play/MpvBackend.java").read_text(encoding="utf-8")
template = (ROOT / "ci/tests/ExoAudioTrackHostContract.java").read_text(encoding="utf-8")
assert template.count("/* EXO_PRODUCTION_METHOD */") == 1
assert template.count("/* MPV_PRODUCTION_METHOD */") == 1
contract = template.replace("/* EXO_PRODUCTION_METHOD */", extract(exo_source, "public void selectAudioTrack(int index)"))
contract = contract.replace("/* MPV_PRODUCTION_METHOD */", extract(mpv_source, "public void selectAudioTrack(int index)"))

stubs = {
    "androidx/media3/common/C.java": '''package androidx.media3.common; public final class C { public static final int TRACK_TYPE_AUDIO=1, TRACK_TYPE_VIDEO=2; }''',
    "androidx/media3/common/TrackGroup.java": '''package androidx.media3.common; public final class TrackGroup { public final String id; public TrackGroup(String id){this.id=id;} }''',
    "androidx/media3/common/TrackSelectionOverride.java": '''package androidx.media3.common; public final class TrackSelectionOverride { public final TrackGroup group; public final int trackIndex; public TrackSelectionOverride(TrackGroup group,int trackIndex){this.group=group;this.trackIndex=trackIndex;} }''',
    "androidx/media3/common/TrackSelectionParameters.java": '''package androidx.media3.common;
public final class TrackSelectionParameters {
 private final boolean audioDisabled; private final TrackSelectionOverride override;
 public TrackSelectionParameters(){this(false,null);} private TrackSelectionParameters(boolean d,TrackSelectionOverride o){audioDisabled=d;override=o;}
 public boolean isTrackTypeDisabled(int type){return type==C.TRACK_TYPE_AUDIO&&audioDisabled;}
 public TrackSelectionOverride getOverride(){return override;}
 public Builder buildUpon(){return new Builder(this);}
 public static final class Builder {
  private boolean audioDisabled; private TrackSelectionOverride override;
  public Builder(TrackSelectionParameters p){audioDisabled=p.audioDisabled;override=p.override;}
  public Builder setTrackTypeDisabled(int type,boolean disabled){if(type==C.TRACK_TYPE_AUDIO)audioDisabled=disabled;return this;}
  public Builder setOverrideForType(TrackSelectionOverride value){override=value;return this;}
  public TrackSelectionParameters build(){return new TrackSelectionParameters(audioDisabled,override);}
 }
}''',
    "androidx/media3/common/Tracks.java": '''package androidx.media3.common;
import java.util.Arrays; import java.util.List;
public final class Tracks {
 private final List<Group> groups; public Tracks(Group... groups){this.groups=Arrays.asList(groups);} public List<Group> getGroups(){return groups;}
 public static final class Group { private final int type; public final int length; private final TrackGroup media; public Group(int type,int length,TrackGroup media){this.type=type;this.length=length;this.media=media;} public int getType(){return type;} public TrackGroup getMediaTrackGroup(){return media;} }
}''',
    "androidx/media3/exoplayer/ExoPlayer.java": '''package androidx.media3.exoplayer;
import androidx.media3.common.TrackSelectionParameters; import androidx.media3.common.Tracks;
public final class ExoPlayer { private TrackSelectionParameters parameters=new TrackSelectionParameters(); private final Tracks tracks; public int writes; public ExoPlayer(Tracks tracks){this.tracks=tracks;} public TrackSelectionParameters getTrackSelectionParameters(){return parameters;} public Tracks getCurrentTracks(){return tracks;} public void setTrackSelectionParameters(TrackSelectionParameters value){parameters=value;writes++;} }
''',
}

with tempfile.TemporaryDirectory(prefix="exo-audio-track-host-") as temp:
    run = Path(temp)
    sources = []
    for rel, text in stubs.items():
        path = run / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
        sources.append(path)
    contract_path = run / "com/yamada/embypocket/play/ExoAudioTrackHostContract.java"
    contract_path.parent.mkdir(parents=True, exist_ok=True)
    contract_path.write_text(contract, encoding="utf-8")
    sources.append(contract_path)
    subprocess.run([str(javac), "--release", "8", "-encoding", "UTF-8", "-d", temp, *map(str, sources)], check=True)
    subprocess.run([str(java), "-cp", temp, "com.yamada.embypocket.play.ExoAudioTrackHostContract"], check=True)
