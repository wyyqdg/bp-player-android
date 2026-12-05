#!/usr/bin/env python3
"""API 23 静态门禁：等价 Lint NewApi，方法级扫描。

两层检查：
1. android.* 框架 API：用 Google 官方 api-versions.xml 建立 (class, method, since) 索引，
   扫描 dex 的 Method/Field ref，输出 since > MIN_API 的违规项。
2. java.* 高版本类：Android 6 不存在的 JDK 类（Base64/time/stream/function/Optional/nio.file），
   这些是运行时 NoClassDefFoundError 的主要来源，desugar 覆盖后不应再出现在 dex 中。

只作为静态门禁，运行时证据以真机/模拟器为准。
"""
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

MIN_API = 23
DEX = sys.argv[1] if len(sys.argv) > 1 else "out/dex/classes.dex"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
XML = sys.argv[2] if len(sys.argv) > 2 else os.path.join(
    os.path.dirname(ROOT), "toolchain/sdk/platforms/android-34/data/api-versions.xml")

# Android 6 不存在的 java.* 类（API 24+ / 26+）
JAVA_HIGH_CLASSES = {
    "Ljava/util/Base64;",
    "Ljava/time/",
    "Ljava/nio/file/",
    "Ljava/util/stream/",
    "Ljava/util/function/",
    "Ljava/util/Optional;",
    "Ljava/util/List$",
    "Ljava/util/Map$",
    "Ljava/util/Set$",
}


def build_index(xml_path):
    idx = {}
    tree = ET.parse(xml_path)
    for cl in tree.getroot():
        if cl.tag != "class":
            continue
        cn = cl.get("name")
        c_since = cl.get("since")
        if not c_since:
            continue
        for m in cl.findall("method"):
            ms = m.get("since") or c_since
            if ms:
                idx[(cn, "m", m.get("name"), m.get("params") or "")] = int(ms)
        for f in cl.findall("field"):
            fs = f.get("since")
            if fs:
                idx[(cn, "f", f.get("name"), "")] = int(fs)
    return idx


def scan_dex(dex_path):
    out = subprocess.run(
        ["D:/dsh/toolchain/sdk/build-tools/34.0.0/dexdump.exe", "-d", dex_path],
        capture_output=True, text=True, errors="replace",
    ).stdout
    refs = []
    for line in out.splitlines():
        m = re.search(r"Method ref:\s*'([^']+)'\.([^ ]+) (.*)", line)
        if m:
            refs.append((m.group(1), "m", m.group(2), m.group(3).strip()))
            continue
        m = re.search(r"Field ref:\s*'([^']+)'\.([^ ]+)", line)
        if m:
            refs.append((m.group(1), "f", m.group(2), ""))
    return refs


def main():
    idx = build_index(XML)
    refs = scan_dex(DEX)
    bad_api = []
    seen_api = set()
    for cn, kind, name, params in refs:
        key = (cn, kind, name, params)
        if key in idx:
            since = idx[key]
            if since > MIN_API and key not in seen_api:
                seen_api.add(key)
                bad_api.append((since, cn, kind, name, params))

    bad_java = []
    seen_java = set()
    for cn, kind, name, params in refs:
        for pat in JAVA_HIGH_CLASSES:
            if cn.startswith(pat) or cn == pat:
                if cn not in seen_java:
                    seen_java.add(cn)
                    bad_java.append((cn, name))

    if bad_api or bad_java:
        if bad_api:
            print(f"FAIL: {len(bad_api)} android API>{MIN_API} 调用")
            for since, cn, kind, n, p in sorted(bad_api):
                print(f"  api={since} {cn}.{n} {p}")
        if bad_java:
            print(f"FAIL: {len(bad_java)} java.* 高版本类引用（Android 6 不存在）")
            for cn, n in sorted(bad_java):
                print(f"  {cn} (used by {n})")
        sys.exit(1)
    print(f"PASS: 无 API>{MIN_API} 框架调用，无 java.* 高版本类引用（扫描 {len(refs)} 个引用）")
    sys.exit(0)


if __name__ == "__main__":
    main()
