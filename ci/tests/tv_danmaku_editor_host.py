#!/usr/bin/env python3
"""Wiring contract for the TV danmaku editor: shared validation plus optimistic version guard.

Behaviour of the validator itself (duplicates, URL normalization, 5-source cap) is covered by
DanmakuSourcesHostContract. This contract proves the TV editor uses the same atomic path and
captures the configuration version when the form opens, so a phone-side sync cannot be
silently overwritten.
"""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
source = (ROOT / "src/com/yamada/embypocket/DanmakuSourcesPage.java").read_text(encoding="utf-8")
editor_start = source.index("private void renderEditor")
editor_head = source[editor_start:editor_start + 400]
save_start = source.index("save.setOnClickListener(v->{")
save_end = source.index("actions.addView(test", save_start)
block = source[save_start:save_end]
del_start = source.index("del.setOnClickListener(v->{")
del_end = source.index("actions.addView(edit", del_start)
del_block = source[del_start:del_end]

checks = []
def check(ok, message):
    checks.append((ok, message))

check("configurationVersion(activity)" in editor_head, "editor captures the configuration version when opened")
check("DanmakuSources.replaceChecked(activity,cur,DanmakuPrefs.enabled(activity),baseVersion)" in block,
      "TV editor saves through replaceChecked with the captured version")
check("catch(IllegalStateException" in block, "TV editor surfaces stale-version conflicts")
check("catch(IllegalArgumentException" in block, "TV editor surfaces invalid/duplicate/5-source errors")
check("DanmakuSources.save(activity,cur)" not in block, "TV editor no longer uses the unvalidated save path")
check("DanmakuPrefs.enabled(activity)" in block, "TV editor preserves the existing danmaku enabled flag")
check("DanmakuSources.replaceChecked(activity,cur,DanmakuPrefs.enabled(activity))" in del_block,
      "TV delete uses the atomic path so a removed active pin is cleared")
check("DanmakuSources.save(activity,cur)" not in del_block, "TV delete no longer uses the unvalidated save path")

failed = [m for ok, m in checks if not ok]
for ok, message in checks:
    print(("PASS " if ok else "FAIL ") + message)
print(f"TV danmaku editor wiring: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
