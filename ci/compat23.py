#!/usr/bin/env python3
"""API 23 compatibility patches for the upstream sources.

The upstream project targets API 26 and uses a few API 24+ Java/Android APIs.
This script rewrites those call sites in place before javac runs. It is
idempotent: already-patched sources are left alone.

Run from build.sh or CI:  python3 ci/compat23.py
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "src" / "com" / "yamada" / "embypocket"


def patch(name, old, new):
    path = SRC / name
    if not path.exists():
        print("skip missing", name, file=sys.stderr)
        return False
    text = path.read_text(encoding="utf-8")
    if new in text:
        return False
    if old not in text:
        print("warn: pattern not found in", name, file=sys.stderr)
        return False
    path.write_text(text.replace(old, new, 1), encoding="utf-8")
    print("patched", name)
    return True


# java.util.stream (API 24) -> plain loop
patch(
    "StreamProxy.java",
    'if(e.headers.keySet().stream().noneMatch(k->k!=null&&k.equalsIgnoreCase("User-Agent")))'
    'c.setRequestProperty("User-Agent",PlaybackUa.current());',
    'boolean hasUa=false;\n'
    '                for(String hk:e.headers.keySet()){if(hk!=null&&hk.equalsIgnoreCase("User-Agent"))'
    '{hasUa=true;break;}}\n'
    '                if(!hasUa)c.setRequestProperty("User-Agent",PlaybackUa.current());',
)

# java.util.List.of (Java 9 / API 30) -> Collections.emptyList
patch("YouTubeStream.java", "java.util.List.of()", "java.util.Collections.emptyList()")

# List.sort default method (API 24) -> Collections.sort
patch(
    "DanmakuTimeline.java",
    "entries.sort((a,b)->Long.compare(a.timeMs,b.timeMs));",
    "Collections.sort(entries,(a,b)->Long.compare(a.timeMs,b.timeMs));",
)
patch(
    "DetailActivity.java",
    "entries.sort((a,b)->DetailResourceQuality.compare(a.source,b.source,order));",
    "java.util.Collections.sort(entries,(a,b)->DetailResourceQuality.compare(a.source,b.source,order));",
)

# TV build: route every activity through the TV metrics base class.
patch(
    "MainActivity.java",
    "public class MainActivity extends android.app.Activity",
    "public class MainActivity extends TvActivity",
)
patch(
    "PlayerActivity.java",
    "public class PlayerActivity extends Activity implements PlaybackBackend.Listener {",
    "public class PlayerActivity extends TvActivity implements PlaybackBackend.Listener {",
)
patch(
    "DetailActivity.java",
    "public class DetailActivity extends Activity {",
    "public class DetailActivity extends TvActivity {",
)
patch(
    "LibraryActivity.java",
    "public class LibraryActivity extends Activity {",
    "public class LibraryActivity extends TvActivity {",
)
patch(
    "VaultActivity.java",
    "public class VaultActivity extends Activity {",
    "public class VaultActivity extends TvActivity {",
)
patch(
    "ServerIconsActivity.java",
    "public final class ServerIconsActivity extends Activity{",
    "public final class ServerIconsActivity extends TvActivity{",
)
