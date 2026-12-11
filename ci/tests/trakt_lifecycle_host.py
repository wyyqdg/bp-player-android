#!/usr/bin/env python3
"""Run production Trakt authorization method bodies with synthetic, offline dependencies."""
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
    depth = 0
    # Ignore braces inside Java strings and comments.
    tokens = re.finditer(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*[\s\S]*?\*/|[{}]', source[opening:])
    for token in tokens:
        if token.group() == "{":
            depth += 1
        elif token.group() == "}":
            depth -= 1
            if depth == 0:
                return source[start:opening + token.end()]
    raise ValueError("Unclosed production method: " + signature)

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--jdk", required=True, help="Absolute path to an existing local JDK")
parser.add_argument("--regression-probes", action="store_true", help="Verify the contract rejects both original failure modes")
args = parser.parse_args()
suffix = ".exe" if os.name == "nt" else ""
javac, java = [Path(args.jdk) / "bin" / (name + suffix) for name in ("javac", "java")]
if not all(p.is_absolute() and p.is_file() for p in (javac, java)):
    parser.error("--jdk must identify an existing local JDK")
source = (ROOT / "src/com/yamada/embypocket/TraktSync.java").read_text(encoding="utf-8")
signatures = [
    "public boolean isConnected()", "private boolean valid(", "private void require(",
    "private synchronized void invalidate()", "private void invalidateWork()",
    "public synchronized void cancelAuthorization()", "public synchronized void disconnect()",
    "public synchronized void close()", "private synchronized void fail(", "private void submit(",
    "public synchronized void authorize(Activity activity,boolean openBrowser)",
    "private synchronized void schedulePoll(", "private void poll(",
    "private void finishAuthorization(", "private void completeAuthorization(",
    "private synchronized void retryAuthorization(", "private synchronized void saveSession(",
    "private static String safe(", "private static final class ApiException",
]
methods = "\n".join(extract(source, signature) for signature in signatures)
template = (ROOT / "ci/tests/TraktLifecycleContract.java").read_text(encoding="utf-8")
assert template.count("/* PRODUCTION_METHODS */") == 1
with tempfile.TemporaryDirectory(prefix="trakt-lifecycle-") as directory:
    generated = Path(directory) / "TraktLifecycleContract.java"
    def run(body, expected_failure=None):
        generated.write_text(template.replace("/* PRODUCTION_METHODS */", body), encoding="utf-8")
        subprocess.run([str(javac), "--release", "8", "-encoding", "UTF-8", "-d", directory,
                        str(generated), str(ROOT / "src/com/yamada/embypocket/TraktAuthUrl.java")], check=True)
        result = subprocess.run([str(java), "-cp", directory, "com.yamada.embypocket.TraktLifecycleContract"],
                                capture_output=True, text=True, encoding="utf-8")
        if expected_failure:
            if result.returncode == 0 or expected_failure not in result.stderr:
                raise AssertionError("Regression probe did not fail at expected assertion: " + result.stdout + result.stderr)
        else:
            print(result.stdout, end="")
            if result.returncode:
                raise RuntimeError(result.stderr)
    run(methods)
    if args.regression_probes:
        browser_fixed = 'catch(Exception e){synchronized(this){if(valid(g)&&state==State.AUTHORIZING){error="无法打开系统浏览器，请扫描二维码或手动访问 "+url+" 并输入设备码";changed();}}}});'
        browser_broken = 'catch(Exception e){fail(g,"无法打开系统浏览器，请手动访问 "+url+" 并输入设备码");}});'
        assert methods.count(browser_fixed) == 1
        run(methods.replace(browser_fixed, browser_broken), "browser failure remains authorizing with guidance")
        print("PASS regression probe: original browser failure rejected")
        poll_fixed = 'try {finishAuthorization(token,false,g);}catch(Exception e){fail(g,safe(e));}'
        poll_broken = 'try {finishAuthorization(token,false,g);}catch(ApiException e){if(e.status==400||e.status==429){schedulePoll(device,interval,deadline,g);return;}fail(g,safe(e));}catch(Exception e){fail(g,safe(e));}'
        assert methods.count(poll_fixed) == 1
        run(methods.replace(poll_fixed, poll_broken), "device code exchanged exactly once")
        print("PASS regression probe: account HTTP error re-poll rejected")

