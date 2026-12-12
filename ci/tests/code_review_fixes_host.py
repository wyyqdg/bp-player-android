#!/usr/bin/env python3
"""Source contracts for the code-review fix batch: KeepAlive timing, server-menu actions,
line-test lock, and danmaku delete index drift. Read-only static checks."""
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
def read(p): return (ROOT / p).read_text(encoding="utf-8")

checks = []
def check(ok, msg): checks.append((ok, msg))

# --- 12 KeepAliveJobs ---
ka = read("src/com/yamada/embypocket/KeepAliveJobs.java")
check("if(a.nextDue>0&&a.nextDue>System.currentTimeMillis()){schedule(this,s,a,a.nextDue);return false;}" in ka,
      "onStartJob refuses an early/requeued job before nextDue")
ostart = ka[ka.index("public boolean onStopJob"):ka.index("public void onDestroy")]
check("creditPlayed(r);" in ostart and "reschedule(r.server,r.config,RETRY" in ostart and "return false;" in ostart,
      "onStopJob keeps credit + reschedules once and returns false (no system double-track)")
check("onDestroy" in ka and "creditPlayed(r);" in ka[ka.index("public void onDestroy"):],
      "onDestroy credits played time so状态不是残留正在播放")

# --- 13 ServerConnections force retry ---
sc = read("src/com/yamada/embypocket/ServerConnections.java")
check("if(!force&&original.token!=null&&!original.token.isEmpty()&&original.userId!=null&&!original.userId.isEmpty()){" in sc,
      "forced re-login bypasses cached-token early return (actually hits AuthenticateByName)")

# --- 13 ServersPage vault add + password ---
sp = read("src/com/yamada/embypocket/ServersPage.java")
check("askNewVaultPassword(server)" in sp,
      "menu passes the server into first-time vault password setup")
check("if(moveIn!=null){Vault.moveToVault(ctx,moveIn);render();" in sp,
      "first-time vault setup actually moves the server in")
check('if(a.isEmpty()){old.setError("请输入当前密码");return;}' in sp,
      "changePassword rejects an empty current password")

# --- 14 ServerLinesPage cancelTests ---
sl = read("src/com/yamada/embypocket/ServerLinesPage.java")
check("private void cancelTests(){testGeneration++;if(worker!=null)worker.interrupt();worker=null;pending.clear();handler.removeCallbacksAndMessages(null);}" in sl,
      "cancelTests clears worker so a stuck latency thread cannot lock测速")

# --- 15 DanmakuSourcesPage delete by URL ---
dp = read("src/com/yamada/embypocket/DanmakuSourcesPage.java")
check("int at=-1;for(int j=0;j<cur.size();j++)" in dp and "u.equals(key)" in dp,
      "danmaku delete matches by URL instead of render index")
check("cur.remove(index)" not in dp, "danmaku delete no longer removes by stale index")

failed = [m for ok, m in checks if not ok]
for ok, m in checks:
    print(("PASS " if ok else "FAIL ") + m)
print(f"Code-review fix batch: {len(checks)-len(failed)}/{len(checks)} passed")
sys.exit(1 if failed else 0)
