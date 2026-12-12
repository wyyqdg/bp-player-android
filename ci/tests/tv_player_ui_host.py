#!/usr/bin/env python3
"""TV-only player UI contract.

Guards the player against re-introducing phone interaction the remote cannot use:
touch side rails, lock chip, swipe gestures, portrait rotation and a speed +/- pill.
It also asserts the TV replacements survive: speed in the playback menu, D-pad scrub
focus, and the audio/subtitle/episode controls.
"""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
src = (ROOT / "src/com/yamada/embypocket/PlayerActivity.java").read_text(encoding="utf-8")
osd = (ROOT / "src/com/yamada/embypocket/PlayerOsdGeometry.java").read_text(encoding="utf-8")

checks = []
def check(ok, msg):
    checks.append((ok, msg))

# --- removed phone interaction -------------------------------------------------
check("onGestureTouch" not in src, "no touch gesture handler")
check("PlayerGestures" not in src, "no touch gesture classifier use")
check("gestureLayer" not in src, "no full-screen touch layer")
check("buildLeftRail" not in src and "buildSpeedPill" not in src,
      "no phone side rails")
check("setLocked" not in src and "lockChip" not in src,
      "no touch-only control lock")
check("captureFrame" not in src, "no phone screenshot button")
check("currentBrightness" not in src and "setBrightness" not in src,
      "no swipe brightness control")
check("audioStreamVolume" not in src, "no swipe volume control")
check("manualPortrait" not in src, "no phone portrait state")
check("SCREEN_ORIENTATION_PORTRAIT" not in src,
      "player never requests portrait")
check("SCREEN_ORIENTATION_LANDSCAPE" in src, "player pins landscape")

# --- TV replacements -----------------------------------------------------------
check("播放速度（当前" in src, "speed is offered from the remote-reachable playback menu")
check("pickSpeed()" in src, "speed picker still present")
check("seek.setFocusable(true)" in src, "scrub bar is D-pad focusable")
check("onSeekKey" in src and "previewSeek" in src and "commitTvSeek" in src,
      "D-pad seek preview/commit path present")
check("KEYCODE_DPAD_LEFT" in src and "KEYCODE_DPAD_RIGHT" in src,
      "left/right seek keys handled")
check("pickAudio()" in src and "pickSubtitle()" in src,
      "audio and subtitle menus remain")
check("showEpisodeQueue()" in src, "episode queue remains")
check("if(e.getRepeatCount()==0) togglePlay();" in src,
      "media play/pause ignores auto-repeat")
check("nextChip.setNextFocusRightId(btnDanmaku.getId())" in src,
      "remote can cross from transport into the option row")
check("queue.setNextFocusLeftId(btnSub.getId())" in src,
      "option row links back to transport")
check("seek.setNextFocusDownId(btnPlay.getId())" in src,
      "scrub bar links down to Play")

# --- geometry contract stays consistent ---------------------------------------
check("tvBox" in osd and "tvScale" in osd, "TV OSD geometry entry points present")

failed = [m for ok, m in checks if not ok]
for ok, m in checks:
    print(("PASS " if ok else "FAIL ") + m)
print(f"TV player UI contract: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
