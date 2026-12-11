#!/usr/bin/env python3
"""Compile pure KeepAlive monthly policy and run its offline host contract."""
from pathlib import Path
import argparse
import os
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--jdk", help="JDK home (defaults to JAVA_HOME, then PATH)")
args = parser.parse_args()
home = args.jdk or os.environ.get("JAVA_HOME", "")
if home:
    bin_dir = Path(home) / "bin"
    javac = bin_dir / ("javac.exe" if os.name == "nt" else "javac")
    java = bin_dir / ("java.exe" if os.name == "nt" else "java")
else:
    javac, java = shutil.which("javac"), shutil.which("java")
if not javac or not java or not Path(javac).is_file() or not Path(java).is_file():
    raise SystemExit("Set JAVA_HOME or pass --jdk to run the KeepAlive monthly host contract")
classes = ROOT / ".tmp" / "keepalive-monthly-host-classes"
classes.mkdir(parents=True, exist_ok=True)
sources = [
    ROOT / "src/com/yamada/embypocket/KeepAliveCalendar.java",
    ROOT / "src/com/yamada/embypocket/KeepAliveSchedulePolicy.java",
    ROOT / "ci/tests/KeepAliveMonthlyContract.java",
]
subprocess.run([str(javac), "-source", "8", "-target", "8", "-encoding", "UTF-8",
                "-d", str(classes), *map(str, sources)], check=True)
subprocess.run([str(java), "-cp", str(classes), "com.yamada.embypocket.KeepAliveMonthlyContract"], check=True)
