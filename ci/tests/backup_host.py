#!/usr/bin/env python3
"""Offline backup round-trip contracts, compiled from current production Java sources.

No Gradle, ADB, downloads, Android data, production credentials, or production edits.
The Android/JSON host adapters and their limits are documented in backup-host/README.md.
"""
from pathlib import Path
import argparse
import datetime
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]
TEST = ROOT / "ci" / "tests" / "backup-host"
PRODUCTION = ["BackupManager", "BackupCrypto", "HillsBackup", "CapyBackup", "YambyBackup", "Server", "Store", "ServerBlock"]


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jdk", help="JDK home, otherwise JAVA_HOME or PATH (JDK 17 recommended)")
    parser.add_argument("--android-jar", help="Optional local Android API stub jar on the compile classpath")
    parser.add_argument("--out", type=Path, default=ROOT / ".tmp" / "backup-host", help="Parent directory for isolated run evidence")
    args = parser.parse_args()
    jdk = args.jdk or os.environ.get("JAVA_HOME")
    suffix = ".exe" if os.name == "nt" else ""
    java = str(Path(jdk) / "bin" / ("java" + suffix)) if jdk else shutil.which("java")
    javac = str(Path(jdk) / "bin" / ("javac" + suffix)) if jdk else shutil.which("javac")
    if not java or not javac:
        parser.error("Pass --jdk or set JAVA_HOME to a local JDK")
    runtime = ROOT / "libs" / "nanojson.jar"
    sources = [ROOT / "src" / "com" / "yamada" / "embypocket" / (name + ".java") for name in PRODUCTION]
    sources += sorted(TEST.rglob("*.java"))
    required = sources + [runtime] + ([Path(args.android_jar)] if args.android_jar else [])
    for path in required:
        if not path.is_file():
            parser.error("Missing local contract input: " + str(path))
    args.out.mkdir(parents=True, exist_ok=True)
    out = Path(tempfile.mkdtemp(prefix="run-", dir=args.out.resolve()))
    classes = out / "classes"
    classes.mkdir()
    metadata = {
        "started_utc": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "mode": "offline-synthetic-production-source",
        "jdk": jdk or "PATH",
        "inputs_sha256": {str(p.relative_to(ROOT)) if p.is_relative_to(ROOT) else str(p): digest(p) for p in required},
        "production_sources": ["src/com/yamada/embypocket/" + name + ".java" for name in PRODUCTION],
        "boundaries": ["Context/SharedPreferences/AssetManager/AtomicFile/Base64/Build host adapters", "org.json facade over bundled nanojson", "PocketApp singleton", "EmbyApi no-network failed-login stub", "WebDav synthetic preference accessors"],
        "device_picker_and_other_apps": "not exercised",
    }
    (out / "inputs.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    cp = os.pathsep.join([str(runtime)] + ([args.android_jar] if args.android_jar else []))
    compile_command = [javac, "--release", "8", "-encoding", "UTF-8", "-cp", cp, "-d", str(classes), *map(str, sources)]
    compiled = subprocess.run(compile_command, cwd=ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=120)
    (out / "compile.log").write_text(compiled.stdout + compiled.stderr, encoding="utf-8")
    if compiled.returncode:
        print(compiled.stdout + compiled.stderr)
        print("COMPILE FAILED; evidence: " + str(out))
        return compiled.returncode
    command = [java, "-Dfile.encoding=UTF-8", "-cp", str(classes) + os.pathsep + str(runtime), "com.yamada.embypocket.BackupHostContract", str(out)]
    executed = subprocess.run(command, cwd=ROOT, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=120)
    (out / "run.log").write_text(executed.stdout + executed.stderr, encoding="utf-8")
    changed = [str(p) for p in required if digest(p) != metadata["inputs_sha256"][str(p.relative_to(ROOT)) if p.is_relative_to(ROOT) else str(p)]]
    metadata.update({"compile_exit": compiled.returncode, "run_exit": executed.returncode, "inputs_changed_during_run": changed})
    (out / "inputs.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    print(executed.stdout, end="")
    if executed.stderr:
        print(executed.stderr, file=sys.stderr, end="")
    print("Evidence: " + str(out))
    if changed:
        print("Source changed during run; rerun before accepting this evidence: " + ", ".join(changed))
        return 2
    return executed.returncode


if __name__ == "__main__":
    raise SystemExit(main())
