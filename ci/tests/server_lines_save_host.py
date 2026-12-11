#!/usr/bin/env python3
"""Source wiring contract for server-line save failure handling."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
source = (ROOT / "src/com/yamada/embypocket/ServerLinesPage.java").read_text(encoding="utf-8")
start = source.index("save.setOnClickListener(v->{")
end = source.index("TextView cancel=action(\"取消\",false)", start)
block = source[start:end]
checks = []

def check(ok, message):
    checks.append((ok, message))

commit = block.find("store.putServerChecked(now,false)")
fail = block.find('error.setText("线路保存失败，请重试")')
close = block.find("closeSheet()", commit)
render = block.find("renderLines()", commit)
status = block.find('setStatus(adding?"已添加线路，点击卡片使用":"已保存线路")', commit)
callback = block.find("done.onChanged()", commit)

check(commit >= 0, "line edits commit through checked atomic Store API")
check(fail > commit, "failed commit reports an inline error")
check("if(!store.putServerChecked(now,false))" in block[:close if close >= 0 else len(block)],
      "failed commit returns before any sheet close")
check(close > commit and render > commit and status > commit,
      "sheet close, rerender, and success status occur only after commit succeeds")
check(callback > commit, "change callbacks are reached only after a successful commit")
check("store.putServer(now)" not in block, "line editor no longer uses the silent legacy save path")

failed = [message for ok, message in checks if not ok]
for ok, message in checks:
    print(("PASS " if ok else "FAIL ") + message)
print(f"Server line save wiring: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
