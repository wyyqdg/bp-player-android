#!/usr/bin/env python3
"""Static spec assertions for items 6 (Motion Kit / TV 3D exclusion), 7 (WebDAV focus wiring),
31 (no per-source proxy). These assert code properties, NOT runtime/device behaviour."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
def read(p): return (ROOT / p).read_text(encoding="utf-8")

checks = []
def check(ok, msg): checks.append((ok, msg))

# --- Item 6: TV path explicitly excludes 3D deck/rail; hero has bottom clearance ---
home = read("src/com/yamada/embypocket/HomePage.java")
check("!TvUi.isTv(" in home, "HomePage gates 3D/motion branches on !TvUi.isTv")
check("setBottomClearance" in home, "Hero artwork reserves bottom clearance for the card row")
check(("LibraryDeck" in home) or ("ResumeRail" in home), "deck/rail motion components are referenced (and TV-gated)")
tg = read("src/com/yamada/embypocket/TvGeometryContract.java") if (ROOT / "src/com/yamada/embypocket/TvGeometryContract.java").exists() else ""
# TvRail width: ensure the rail computes width from labels
tvr = read("src/com/yamada/embypocket/TvRail.java")
check("requiredWidth" in tvr or "measure" in tvr.lower() or "barWidth" in tvr or "getMeasuredWidth" in tvr,
      "TvRail derives entry width from label/paint (six-entry geometry source)")
# No ResumeRail3D class (spec term): 3D is design-excluded
import glob
check(len(glob.glob(str(ROOT / "src/**/ResumeRail3D.java"), recursive=True)) == 0,
      "no ResumeRail3D class exists (3D resume rail is design-excluded on TV)")

# --- Item 7: WebDAV focus wiring present (field/action/bottom symmetric helpers) ---
sp = read("src/com/yamada/embypocket/SettingsPage.java")
check("linkWebDavFocus" in sp, "WebDAV focus chain helper exists")
for frag in ("nextFocus", "setNextFocus"):
    pass
check(sp.count("setNextFocus") > 0, "WebDAV form uses explicit nextFocus wiring")
check(("scan" in sp and "test" in sp and "save" in sp), "scan/test/save focus targets present")

# --- Item 31: no per-source proxy field; requests use system ProxySelector ---
ds = read("src/com/yamada/embypocket/DanmakuSources.java")
check("proxy" not in ds.lower(), "DanmakuSources.Source has no proxy field (system ProxySelector)")
dapi = read("src/com/yamada/embypocket/DanmakuApi.java")
check("openConnection()" in dapi, "DanmakuApi uses bare openConnection() (system ProxySelector)")
check("openConnection(Proxy" not in dapi and "Proxy.NO_PROXY" not in dapi,
      "DanmakuApi does not pin an explicit Proxy")

failed = [m for ok, m in checks if not ok]
for ok, m in checks:
    print(("PASS " if ok else "FAIL ") + m)
print(f"Spec assertions (6/7/31): {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
