#!/usr/bin/env python3
"""Wiring contract: disabling KeepAlive must stop a worker for that server, not just unschedule."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
source = (ROOT / "src/com/yamada/embypocket/KeepAliveJobs.java").read_text(encoding="utf-8")
save = source[source.index("static void save(Context c,Server s,Config a,boolean startIfDue)"):]
save = save[:save.index("static boolean runNow")]

checks = [
    ("if(!a.enabled){" in save, "disabled branch is explicit"),
    ("Run running=active;" in save and "k.equals(running.key)" in save,
     "disabled branch selects only this server's active worker"),
    ("stopRun(running,k,false,0)" in save, "disabled branch cancels the running worker"),
    ("cancelScheduled(c,a.jobId);\n        if(!a.enabled)return;" not in save,
     "old unschedule-only path is gone"),
]
failed = [m for ok, m in checks if not ok]
for ok, message in checks:
    print(("PASS " if ok else "FAIL ") + message)
print(f"KeepAlive disable wiring: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
