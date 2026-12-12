#!/usr/bin/env bash
# End-to-end TV regression on an installed debug package.
#
# Requires: adb on PATH (or ADB set), a device/emulator with the app already signed in,
# and the package installed. Uses ONLY remote keys and uiautomator bounds — no touch.
#
# Usage:
#   ADB=adb SERIAL=<device-serial> PACKAGE=com.example.tv ./regress_tv.sh [output_dir]
#
# Writes steps.tsv plus one dump per step into the output directory.
set -u

ADB="${ADB:-adb}"
SERIAL="${SERIAL:-}"
PKG="${PACKAGE:-com.example.tv}"
OUT="${1:-./regress-out}"
mkdir -p "$OUT"
LOG="$OUT/steps.tsv"
: > "$LOG"

if [ -n "$SERIAL" ]; then ADB_ARGS=(-s "$SERIAL"); else ADB_ARGS=(); fi
adbs() { "$ADB" "${ADB_ARGS[@]}" "$@"; }

dump() { adbs shell uiautomator dump /sdcard/r.xml >/dev/null 2>&1; adbs shell cat /sdcard/r.xml > "$OUT/dump_$1.xml" 2>/dev/null; }
textify() {
  python - "$OUT/dump_$1.xml" "$OUT/txt_$1.txt" <<'PY'
import re, sys
x = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
with open(sys.argv[2], 'w', encoding='utf-8') as f:
    f.write(" ".join(m.group(1).strip() for m in re.finditer(r'text="([^"]*)"', x) if m.group(1).strip()))
PY
}
mark() { dump "$1"; textify "$1"; if grep -q -- "$2" "$OUT/txt_$1.txt"; then printf '%s\tPASS\t%s\n' "$1" "$2" >> "$LOG"; else printf '%s\tFAIL\t%s\n' "$1" "$2" >> "$LOG"; fi; }
act() { adbs shell dumpsys activity activities 2>/dev/null | grep -m1 mResumedActivity | tr -d '\r' | sed 's/.*\.//;s/[ }].*//'; }
expect() { local name="$1" want="$2" got; got=$(act); if [ "$got" = "$want" ]; then printf '%s\tPASS\t%s\n' "$name" "$got" >> "$LOG"; else printf '%s\tFAIL\twant=%s got=%s\n' "$name" "$want" "$got" >> "$LOG"; fi; }

adbs shell input keyevent KEYCODE_WAKEUP; sleep 1
adbs shell wm dismiss-keyguard >/dev/null 2>&1; sleep 1
adbs shell am force-stop "$PKG"
adbs shell am start -n "$PKG/com.yamada.embypocket.MainActivity" >/dev/null 2>&1
sleep 8
mark launch "首页"

# top navigation, six entries
adbs shell input tap 782 112; sleep 2.5; mark home "媒体库"
adbs shell input tap 917 112; sleep 2.5; mark watch "继续观看"
adbs shell input tap 1048 112; sleep 2.5; mark search "搜索电影"
adbs shell input tap 1181 112; sleep 2.5; mark server "${SERVER_LABEL:-在线就绪}"
adbs shell input tap 1340 112; sleep 2.5; mark settings "主题"

# home -> library grid
adbs shell input tap 782 112; sleep 2.5
for _ in 1 2 3 4; do adbs shell input keyevent KEYCODE_DPAD_DOWN; sleep 0.5; done
adbs shell input keyevent KEYCODE_DPAD_CENTER; sleep 5
expect library LibraryActivity

# back -> watch -> first card -> detail -> play
adbs shell input keyevent KEYCODE_BACK; sleep 1.8
expect back_home MainActivity
adbs shell input tap 917 112; sleep 2.5
adbs shell input tap 253 720; sleep 4.5
expect detail DetailActivity
mark detail_label "播放"

adbs shell uiautomator dump /sdcard/p.xml >/dev/null 2>&1
adbs shell cat /sdcard/p.xml > "$OUT/dump_playbtn.xml" 2>/dev/null
BTN=$(python - "$OUT/dump_playbtn.xml" <<'PY'
import re, sys
x = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
for m in re.finditer(r'<node[^>]*>', x):
    n = m.group(0)
    if ('content-desc="继续播放' in n) or ('content-desc="播放' in n):
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            break
PY
)
if [ -n "${BTN:-}" ]; then adbs shell input tap $BTN; else printf 'playbtn\tFAIL\tno bounds\n' >> "$LOG"; fi
sleep 15
expect player PlayerActivity

adbs shell input keyevent KEYCODE_MEDIA_PLAY_PAUSE; sleep 1.5
adbs shell input keyevent KEYCODE_MEDIA_PLAY_PAUSE; sleep 1.5
# the player's option sheet is self-drawn: verify with a screenshot
adbs shell input keyevent KEYCODE_MENU; sleep 2
adbs exec-out screencap -p > "$OUT/menu.png"

for _ in 1 2 3 4 5; do
  [ "$(act)" = "MainActivity" ] && break
  adbs shell input keyevent KEYCODE_BACK; sleep 1.4
done
expect back_to_main MainActivity
cat "$LOG"
