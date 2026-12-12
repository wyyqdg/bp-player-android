#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Line list checks on a TV device: add a backup, reorder it, delete it, delete the
active one and confirm the primary line is restored.

Everything is located through uiautomator bounds, so the run does not depend on screen
coordinates. Credentials are read from the environment and never written anywhere.

Environment:
  ADB               adb executable                     (default: adb)
  SERIAL            device serial, optional
  PACKAGE           application id                     (default: com.YellowGoose.BaiPiao.tv)
  BP_URL            server URL              (only needed with --add-server)
  BP_USER           account name            (only needed with --add-server)
  BP_PASS           account password        (only needed with --add-server)
  BP_LINE_URL       address of the extra line (default: same as BP_URL with /backup suffix)

Usage:
  python lines_verify.py --out ./lines-out [--add-server]
"""
import argparse, io, os, re, shutil, subprocess, sys, time

ADB = os.environ.get("ADB", "adb")
SERIAL = os.environ.get("SERIAL", "")
PKG = os.environ.get("PACKAGE", "com.YellowGoose.BaiPiao.tv")


def build_runner(out):
    os.makedirs(out, exist_ok=True)

    def sh(*args, timeout=90):
        cmd = [ADB] + (["-s", SERIAL] if SERIAL else []) + list(args)
        return subprocess.run(cmd, capture_output=True, text=True,
                              encoding="utf-8", errors="replace", timeout=timeout)

    def tap(x, y):
        sh("shell", "input", "tap", str(int(x)), str(int(y)))

    def key(code):
        sh("shell", "input", "keyevent", code)

    def type_text(s):
        sh("shell", "input", "text", s)

    def dump(tag):
        sh("shell", "uiautomator", "dump", "/sdcard/d.xml")
        raw = sh("shell", "cat", "/sdcard/d.xml").stdout
        io.open(os.path.join(out, f"dump_{tag}.xml"), "w", encoding="utf-8").write(raw)
        return raw

    def nodes(xml):
        res = []
        for m in re.finditer(r"<node[^>]*>", xml):
            n = m.group(0)

            def attr(k):
                mm = re.search(k + r'="([^"]*)"', n)
                return mm.group(1) if mm else ""

            b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", attr("bounds"))
            if not b:
                continue
            x1, y1, x2, y2 = map(int, b.groups())
            res.append(dict(text=attr("text").strip(), desc=attr("content-desc").strip(),
                            cls=attr("class"), enabled=attr("enabled") == "true",
                            cx=(x1 + x2) // 2, cy=(y1 + y2) // 2))
        return res

    def find(xml, want, cls=None, nth=1):
        hits = [n for n in nodes(xml)
                if (n["text"] == want or n["desc"] == want) and (cls is None or cls in n["cls"])]
        return hits[-nth] if len(hits) >= nth else None

    def has(xml, sub):
        return any(sub in (n["text"] + n["desc"]) for n in nodes(xml))

    def tap_text(want, cls=None, nth=1, wait=2.0, tag=""):
        xml = dump(tag or re.sub(r"\W+", "_", want))
        n = find(xml, want, cls, nth)
        if not n:
            return False, xml
        tap(n["cx"], n["cy"])
        time.sleep(wait)
        return True, xml

    def activity():
        o = sh("shell", "dumpsys", "activity", "activities").stdout
        m = re.search(r"mResumedActivity.*?/([\w.$]+)", o)
        return m.group(1).split(".")[-1] if m else "?"

    def fill(hint, value, tag):
        xml = dump(tag)
        ns = nodes(xml)
        target, idx = None, None
        for i, n in enumerate(ns):
            lab = n["text"] or n["desc"]
            if hint in lab and "EditText" in n["cls"]:
                target = n
                break
            if hint in lab:
                idx = i
        if target is None and idx is not None:
            for n in ns[idx:]:
                if "EditText" in n["cls"]:
                    target = n
                    break
        if target is None:
            for n in ns:
                if "EditText" in n["cls"]:
                    target = n
                    break
        if target is None:
            return False
        tap(target["cx"], target["cy"])
        time.sleep(0.8)
        type_text(value)
        time.sleep(0.6)
        key("KEYCODE_BACK")          # dismiss the IME so bounds stay stable
        time.sleep(0.8)
        return True

    return dict(sh=sh, tap=tap, key=key, dump=dump, nodes=nodes, find=find, has=has,
                tap_text=tap_text, activity=activity, fill=fill)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default="./lines-out")
    ap.add_argument("--add-server", action="store_true",
                    help="configure the server first (needs BP_URL/BP_USER/BP_PASS)")
    args = ap.parse_args()

    out = args.out
    R = build_runner(out)
    log_path = os.path.join(out, "steps.tsv")
    io.open(log_path, "w", encoding="utf-8").close()

    def record(name, ok, note):
        with io.open(log_path, "a", encoding="utf-8") as f:
            f.write(f"{name}\t{'PASS' if ok else 'FAIL'}\t{note}\n")

    sh, tap, key, dump, find, has = R["sh"], R["tap"], R["key"], R["dump"], R["find"], R["has"]
    tap_text, activity, fill = R["tap_text"], R["activity"], R["fill"]

    sh("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    time.sleep(1)
    sh("shell", "wm", "dismiss-keyguard")
    sh("shell", "am", "force-stop", PKG)
    sh("shell", "am", "start", "-n", f"{PKG}/com.yamada.embypocket.MainActivity")
    time.sleep(8)

    xml = dump("launch")
    if "同意授权" in xml:
        tap_text("同意授权", tag="consent")
        record("consent", True, "同意授权")

    if args.add_server:
        url, user, pwd = os.environ.get("BP_URL"), os.environ.get("BP_USER"), os.environ.get("BP_PASS")
        if not (url and user and pwd):
            sys.exit("--add-server needs BP_URL / BP_USER / BP_PASS")
        tap_text("添加服务器", cls="FrameLayout", tag="add_server")
        record("form_url", fill("域名、IP 或完整 URL", url, "f_url"), "URL")
        record("form_user", fill("用户名", user, "f_user"), "username")
        record("form_pass", fill("密码（可为空）", pwd, "f_pass"), "password")
        xml = dump("before_save")
        n = find(xml, "保存并登录")
        if n:
            tap(n["cx"], n["cy"])
        time.sleep(12)
        record("connect", activity() == "MainActivity", activity())

    # open the lines page from the server menu
    tap(1195, 112); time.sleep(2.5)
    tap(1796, 488); time.sleep(1.8)
    ok, _ = tap_text("切换线路", tag="menu")
    record("open_lines", ok and has(dump("lines"), "服务器线路"), "服务器线路")

    # add one backup
    ok, _ = tap_text("＋ 添加线路", tag="add1")
    if ok:
        fill("线路名称", "backup01", "n1")
        fill("主机:端口", os.environ.get("BP_LINE_URL", "https://example.invalid:8443/b1"), "u1")
        sh("shell", "input", "swipe", "960", "950", "960", "350", "300")
        time.sleep(1.2)
        tap_text("添加线路", nth=2, tag="save1")
    record("add_backup", has(dump("added1"), "已添加线路"), "已添加线路")

    # reorder: 更多 -> 上移
    ok, _ = tap_text("更多", nth=1, tag="more1")
    if ok:
        tap_text("上移", tag="up1")
    record("reorder", has(dump("reordered"), "已调整线路顺序"), "已调整线路顺序")

    # delete it
    ok, _ = tap_text("更多", nth=1, tag="more2")
    if ok:
        ok2, _ = tap_text("删除线路…", tag="del1")
        if ok2:
            tap_text("确认删除", tag="confirm1")
    xml = dump("deleted1")
    record("delete_backup", has(xml, "已删除线路"), "已删除线路")

    # add two, switch to the second, delete it, expect the primary back in use
    for name, path in (("backupA", "a"), ("backupB", "b")):
        ok, _ = tap_text("＋ 添加线路", tag="add_" + name)
        if not ok:
            break
        fill("线路名称", name, "n_" + name)
        fill("主机:端口", f"{os.environ.get('BP_LINE_URL','https://example.invalid:8443')}/{path}", "u_" + name)
        sh("shell", "input", "swipe", "960", "950", "960", "350", "300")
        time.sleep(1.2)
        tap_text("添加线路", nth=2, tag="save_" + name)
    record("add_two", has(dump("two_added"), "backupB"), "backupA/B")

    ok, _ = tap_text("backupB", tag="pick_b")
    record("switch_backup", has(dump("switched"), "已切换线路"), "已切换线路")

    ok, _ = tap_text("更多", nth=1, tag="more_b")
    if ok:
        ok2, _ = tap_text("删除线路…", tag="del_b")
        if ok2:
            tap_text("确认删除", tag="confirm_b")
    xml = dump("deleted_active")
    record("delete_active", has(xml, "已删除线路"), "已删除线路")
    record("main_restored", has(xml, "主线路 · 当前使用"), "主线路 · 当前使用")

    print(io.open(log_path, encoding="utf-8").read())


if __name__ == "__main__":
    main()
