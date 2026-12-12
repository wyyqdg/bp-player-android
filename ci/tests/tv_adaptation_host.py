#!/usr/bin/env python3
"""TV adaptation contract for non-player pages.

Locks the second TV pass: the Trakt device code keeps its large size, watch/trakt cards
use ten-foot typography, the server-icon picker uses a TV grid with focusable group rows,
and the unused phone-era HistoryPage stays deleted.
"""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
S = lambda p: (ROOT / p).read_text(encoding="utf-8")

settings = S("src/com/yamada/embypocket/SettingsPage.java")
watch = S("src/com/yamada/embypocket/WatchViews.java")
icons = S("src/com/yamada/embypocket/ServerIconsActivity.java")
detail = S("src/com/yamada/embypocket/DetailActivity.java")

checks = []
def check(ok, msg): checks.append((ok, msg))

# 1) Trakt device code must not be clamped down to 28sp
check("size>=32?size:size>=24?28" in settings,
      "large explicit type (Trakt 40sp code) survives the couch clamp")

# 2) Watch/Trakt cards are ten-foot on TV
check("boolean tv = TvUi.isTv(c);" in watch, "card computes a tv flag")
check("tv?19:14" in watch and "tv?15:11.5f" in watch and "tv?14:10.5f" in watch,
      "watch card scales name/meta/origin on TV")

# 3) Server icon picker is a TV grid with reachable group rows
check("grid.setNumColumns(tv?6:3)" in icons, "icon grid widens to 6 columns on TV")
check("tv?96:64" in icons, "icon tiles enlarge on TV")
check("TvUi.decorate(box)" in icons, "group sheet decorated for TV focus")
check("row.setFocusable(true)" in icons, "group rows are D-pad focusable")

# 3b) Detail gallery paging and independent dialogs are remote-reachable
check("prev.setFocusable(true);next.setFocusable(true)" in detail,
      "gallery prev/next are D-pad focusable")
check("TvUi.decorate(gallery.getWindow().getDecorView())" in detail,
      "gallery dialog decorated for TV focus")
check("TvUi.decorate(window.getDecorView())" in detail,
      "resource sheet dialog decorated for TV focus")
check("focusFirstIn(sheetRows)" in detail and "private void focusFirstIn(" in detail,
      "resource sheet restores focus to a reachable control after rebuild")

check("linkTvDetailFocus();" in detail, "detail focus linker is invoked from the build path")
check("buildActionRow(content,tv);" in detail, "action row is built before the linker runs")
# 3c) Icon-only detail actions must expose a label for remote/accessibility readers
check("cell.setContentDescription(label);" in detail, "detail action capsules announce their label")
check('favAction.setContentDescription(favOn?"已收藏":"收藏")' in detail, "favourite description tracks state")
check('followAction.setContentDescription(on?"已追更":"追更")' in detail, "follow description tracks state")


# 4) Phone-era HistoryPage removed
check(not (ROOT / "src/com/yamada/embypocket/HistoryPage.java").exists(),
      "unused HistoryPage stays deleted")

failed = [m for ok, m in checks if not ok]
for ok, m in checks:
    print(("PASS " if ok else "FAIL ") + m)
print(f"TV adaptation contract: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
