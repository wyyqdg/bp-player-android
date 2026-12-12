#!/usr/bin/env python3
"""Source wiring contract: TV Trakt device-code page shows the code on screen (not clipboard),
above the QR, and never relies on a clipboard copy that a TV cannot paste."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
src = (ROOT / "src/com/yamada/embypocket/SettingsPage.java").read_text(encoding="utf-8")
start = src.index("private void showTraktCode(TraktSync sync)")
end = src.index("private void updateTraktStatus", start) if "private void updateTraktStatus" in src[start:] else src.index("traktDialog.setOnCancelListener", start) + 200
# Bound the method by the next method after the dialog is created.
nxt = src.index("protected void onAttachedToWindow", start)
body = src[start:nxt]

checks = []
def check(ok, msg):
    checks.append((ok, msg))

check("if(!television){" in body and "setPrimaryClip" in body,
      "clipboard copy is skipped on TV (guarded by !television)")
check(body.index("content.addView(code") < body.index("content.addView(qr"),
      "device code is added ABOVE the QR so it cannot be covered")
check("television?40:30" in body and "Ui.ACCENT" in body,
      "device code is large and accent-coloured on TV")
check("television?dp(200):dp(240)" in body,
      "QR shrinks to 200dp on TV to leave room for the code")
check("设备码已复制" not in body,
      "no misleading 'code copied' message on the QR page")
check("sync.userCode()" in body, "the real device code is displayed")

failed = [m for ok, m in checks if not ok]
for ok, m in checks:
    print(("PASS " if ok else "FAIL ") + m)
print(f"Trakt code UI wiring: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
