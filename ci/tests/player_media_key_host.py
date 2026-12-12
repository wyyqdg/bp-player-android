#!/usr/bin/env python3
"""Source wiring contract: media keys ignore auto-repeat on the initial toggle/step keys."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
src = (ROOT / "src/com/yamada/embypocket/PlayerActivity.java").read_text(encoding="utf-8")
start = src.index("public boolean onKeyDown(int keyCode, KeyEvent e)")
end = src.index("return super.onKeyDown(keyCode, e);", start)
block = src[start:end]

checks = []
def check(ok, msg):
    checks.append((ok, msg))

check("if(e.getRepeatCount()==0) togglePlay();" in block,
      "play/pause toggles only on the first press (no long-press flapping)")
check("if(e.getRepeatCount()==0&&!nextItemId.isEmpty()) playNext();" in block,
      "media NEXT skips only once per press")
check("if(e.getRepeatCount()==0&&!previousItemId.isEmpty()) playPrevious();" in block,
      "media PREVIOUS steps only once per press")
check("togglePlay(); return true;" not in block.replace("if(e.getRepeatCount()==0) togglePlay();", ""),
      "no unguarded bare togglePlay remains")
# Fast-forward / rewind intentionally keep repeat stepping.
check("case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:" in block and "nudge(10); return true;" in block,
      "fast-forward retains repeat stepping")
check("case KeyEvent.KEYCODE_MEDIA_REWIND:" in block and "nudge(-10); return true;" in block,
      "rewind retains repeat stepping")

failed = [m for ok, m in checks if not ok]
for ok, m in checks:
    print(("PASS " if ok else "FAIL ") + m)
check("case KeyEvent.KEYCODE_MENU:" in src, "remote MENU opens 播放选项")
check("case KeyEvent.KEYCODE_INFO:" in src, "remote INFO opens 播放信息")

check("case KeyEvent.KEYCODE_CHANNEL_UP:" in src, "remote CH+ maps to next episode")
check("case KeyEvent.KEYCODE_CHANNEL_DOWN:" in src, "remote CH- maps to previous episode")

print(f"Player media-key repeat guard: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
