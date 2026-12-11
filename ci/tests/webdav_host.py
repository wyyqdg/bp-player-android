#!/usr/bin/env python3
"""Compile the WebDAV sources against small Android API stubs and run loopback-only contracts."""
from pathlib import Path
import argparse
import os
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]
TEST = ROOT / "ci" / "tests" / "webdav-host"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--jdk", help="JDK home (defaults to JAVA_HOME, then PATH)")
args = parser.parse_args()
JAVA_HOME = args.jdk or os.environ.get("JAVA_HOME", "")
if JAVA_HOME:
    BIN = Path(JAVA_HOME) / "bin"
    JAVAC = BIN / ("javac.exe" if os.name == "nt" else "javac")
    JAVA = BIN / ("java.exe" if os.name == "nt" else "java")
else:
    JAVAC = shutil.which("javac")
    JAVA = shutil.which("java")
if not JAVAC or not JAVA:
    raise SystemExit("Set JAVA_HOME or pass --jdk to run the WebDAV host contract")

sources = [
    TEST / "android" / "util" / "Base64.java",
    TEST / "android" / "content" / "SharedPreferences.java",
    TEST / "android" / "content" / "Context.java",
    TEST / "android" / "os" / "Build.java",
    ROOT / "src" / "com" / "yamada" / "embypocket" / "DavClient.java",
    ROOT / "src" / "com" / "yamada" / "embypocket" / "WebDav.java",
    TEST / "WebDavHostContract.java",
]
classes = ROOT / ".tmp" / "webdav-host-classes"
for package in ("android/util", "android/content", "android/os", "com/yamada/embypocket"):
    (classes / package).mkdir(parents=True, exist_ok=True)
subprocess.run([str(JAVAC), "-source", "8", "-target", "8", "-encoding", "UTF-8",
                "-d", str(classes), *map(str, sources)], check=True)
subprocess.run([str(JAVA), "-cp", str(classes), "com.yamada.embypocket.WebDavHostContract"], check=True)
