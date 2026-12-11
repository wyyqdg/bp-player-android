#!/usr/bin/env python3
"""Compile production routing/matching methods with offline queued callbacks and API doubles."""
from pathlib import Path
import argparse, os, subprocess, tempfile
ROOT = Path(__file__).resolve().parents[2]
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--jdk", required=True)
args = p.parse_args()
source = (ROOT / "src/com/yamada/embypocket/DanmakuController.java").read_text(encoding="utf8")
def between(start, end):
    a = source.index(start)
    return source[a:source.index(end, a)]
body = between("    private void search(String query", "    private DanmakuApi client(")
body += between("    static String aliasOf(", "    /** Replays the episode")
body += between("    private boolean recalled()", "    private void refresh()")
body += between("    private static String label(", "    private static String error(")
template = (ROOT / "ci/tests/DanmakuRoutingHostContract.java").read_text(encoding="utf8")
assert template.count("/* PRODUCTION_METHODS */") == 1
work = ROOT / ".tmp/danmaku-routing-host"
work.mkdir(parents=True, exist_ok=True)
suffix = ".exe" if os.name == "nt" else ""
with tempfile.TemporaryDirectory(prefix="run-", dir=work) as directory:
    run = Path(directory)
    java = run / "DanmakuRoutingHostContract.java"
    java.write_text(template.replace("/* PRODUCTION_METHODS */", body), encoding="utf8")
    binaries = Path(args.jdk) / "bin"
    subprocess.run([str(binaries / ("javac"+suffix)), "--release", "8", "-encoding", "UTF-8", "-d", directory, str(java)], check=True)
    subprocess.run([str(binaries / ("java"+suffix)), "-cp", directory, "com.yamada.embypocket.DanmakuRoutingHostContract"], check=True)
