#!/usr/bin/env python3
"""Offline production-source contracts with synthetic preferences; no network or Android build."""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
STUBS = {
    "android/content/SharedPreferences.java": """package android.content;
import java.util.Map;
public interface SharedPreferences {
 Map<String,?> getAll(); String getString(String key,String fallback);
 boolean getBoolean(String key,boolean fallback); Editor edit();
 interface Editor {
  Editor putString(String key,String value); Editor putBoolean(String key,boolean value);
  Editor remove(String key); boolean commit(); void apply();
 }
}""",
    "android/content/Context.java": """package android.content;
public abstract class Context {
 public static final int MODE_PRIVATE=0;
 public Context getApplicationContext(){return this;}
 public abstract SharedPreferences getSharedPreferences(String name,int mode);
}""",
    "android/os/Looper.java": """package android.os;
public final class Looper { public static Looper getMainLooper(){return new Looper();} }""",
    "android/os/Handler.java": """package android.os;
public final class Handler {
 public Handler(Looper looper){}
 public boolean post(Runnable action){action.run();return true;}
}""",
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", required=True)
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    binary = Path(args.jdk) / "bin"
    runtime = ROOT / "libs/nanojson.jar"
    work = ROOT / ".tmp/danmaku-sources-host"
    work.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="run-", dir=work) as directory:
        run = Path(directory)
        sources = []
        for name, content in STUBS.items():
            path = run / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding="utf-8")
            sources.append(path)
        sources += sorted((ROOT / "ci/tests/backup-host/org/json").glob("*.java"))
        sources += [ROOT / ("src/com/yamada/embypocket/" + name + ".java")
                    for name in ("DanmakuSources", "DanmakuSourceBatch")]
        sources += [ROOT / "ci/tests/DanmakuSourcesHostContract.java"]
        classes = run / "classes"
        classes.mkdir()
        subprocess.run([str(binary / ("javac" + suffix)), "--release", "8", "-encoding", "UTF-8",
                        "-cp", str(runtime), "-d", str(classes), *map(str, sources)], check=True)
        subprocess.run([str(binary / ("java" + suffix)), "-cp",
                        os.pathsep.join((str(classes), str(runtime))),
                        "com.yamada.embypocket.DanmakuSourcesHostContract"], check=True)

if __name__ == "__main__":
    main()
