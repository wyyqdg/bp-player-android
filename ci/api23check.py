#!/usr/bin/env python3
"""api23check.py - DEX/APK API-level reference inventory (stdlib only).

Accepts an APK (all top-level classes*.dex) or a single .dex file. It parses the
real DEX string/type/proto/field/method tables directly (no dexdump, no regex,
no external tools) and cross-references android.* references against the Google
api-versions.xml (class-level `since` is inherited by members that omit it;
lookups walk the `extends` chain).

Purpose: report the list of framework API references with api > --min-api and
of java.* classes that are absent on older Android releases. A reference with a
high `since` is a *static candidate*: a Build.VERSION.SDK_INT guard is not
proven or disproven here. Default mode reports and exits 0; --strict keeps the
old fail-on-any-candidate gate. This tool is NOT a NewApi static equivalent and
a clean run is NOT proof that the APK runs on API 23.

Exit codes:
  0  scan completed (candidates, if any, were reported)
  1  --strict gate hit (candidate references present)
  2  invalid input / unreadable or truncated DEX / unknown dex version /
     zero parsed references / API XML missing or malformed

Output contains only code symbols, api levels and counts. String-table contents
other than class/member identifiers are never printed.
"""

import argparse
import json
import os
import struct
import sys
import zipfile
import xml.etree.ElementTree as ET

HEADER_SIZE = 0x70
ENDIAN_CONSTANT = 0x12345678
SUPPORTED_VERSIONS = {b"035", b"037", b"038", b"039", b"040", b"041"}

# java.* facilities introduced after API 23 (Android 6). Static heuristic list,
# intentionally conservative; matched references are reported as candidates.
JAVA_HIGH_PREFIXES = (
    "java/util/Base64",
    "java/util/Optional",
    "java/util/StringJoiner",
    "java/util/Spliterator$OfPrimitive",
    "java/util/function/",
    "java/util/stream/",
    "java/time/",
    "java/nio/file/",
    "java/util/concurrent/CompletableFuture",
    "java/util/concurrent/Flow",
    "java/util/concurrent/SubmissionPublisher",
    "java/lang/invoke/",
)

LIMITATIONS = [
    "static inventory only: references are not proven reachable or unguarded",
    "SDK_INT guards are not evaluated; every api>min reference is a candidate",
    "java.* list is a fixed heuristic, not an api-versions.xml query",
    "dex definitions and references share the same id tables; both are listed",
    "not a NewApi equivalent; a clean run does not certify API 23 runtime support",
]


class ScanError(Exception):
    """Input or parsing failure; maps to exit code 2."""


def u16(buf, off):
    return struct.unpack_from("<H", buf, off)[0]


def u32(buf, off):
    return struct.unpack_from("<I", buf, off)[0]


def read_uleb128(buf, off):
    result = 0
    shift = 0
    for _ in range(5):
        if off >= len(buf):
            raise ScanError("truncated uleb128")
        byte = buf[off]
        off += 1
        result |= (byte & 0x7F) << shift
        if not byte & 0x80:
            return result, off
        shift += 7
    raise ScanError("overlong uleb128")


class DexFile:
    """Minimal DEX reader exposing string/type/proto/field/method tables."""

    def __init__(self, name, data):
        self.name = name
        self.data = data
        if len(data) < HEADER_SIZE:
            raise ScanError("%s: truncated DEX header (%d bytes)" % (name, len(data)))
        if data[:4] != b"dex\n" or data[7] != 0:
            raise ScanError("%s: bad DEX magic" % name)
        version = data[4:7]
        if version not in SUPPORTED_VERSIONS:
            raise ScanError("%s: unsupported DEX version %r" % (name, version))
        self.version = version.decode("ascii")
        file_size = u32(data, 32)
        header_size = u32(data, 36)
        endian = u32(data, 40)
        if header_size != HEADER_SIZE:
            raise ScanError("%s: unsupported header_size 0x%x" % (name, header_size))
        if endian != ENDIAN_CONSTANT:
            raise ScanError("%s: unsupported endian tag 0x%08x" % (name, endian))
        if file_size < HEADER_SIZE or file_size > len(data):
            raise ScanError(
                "%s: declared file_size %d outside %d-byte input"
                % (name, file_size, len(data))
            )
        self.file_size = file_size
        self.string_ids_size = u32(data, 56)
        self._string_ids_off = self._table(name, "string_ids", 56, 60, 4)
        self.type_ids_size = u32(data, 64)
        self._type_ids_off = self._table(name, "type_ids", 64, 68, 4)
        self._proto_ids_off = self._table(name, "proto_ids", 72, 76, 12)
        self.field_ids_size = u32(data, 80)
        self._field_ids_off = self._table(name, "field_ids", 80, 84, 8)
        self.method_ids_size = u32(data, 88)
        self._method_ids_off = self._table(name, "method_ids", 88, 92, 8)
        self._strings = {}
        self._types = {}
        self._protos = {}

    def _table(self, name, label, size_field_off, off_field_off, item_size):
        size = u32(self.data, size_field_off)
        off = u32(self.data, off_field_off)
        if size == 0:
            return 0
        if off < HEADER_SIZE or off + size * item_size > self.file_size:
            raise ScanError(
                "%s: %s table (size=%d off=0x%x) outside DEX"
                % (name, label, size, off)
            )
        return off

    def string(self, idx):
        cached = self._strings.get(idx)
        if cached is not None:
            return cached
        if self._string_ids_off == 0 or idx >= self.string_ids_size:
            raise ScanError("%s: string index %d out of range" % (self.name, idx))
        data_off = u32(self.data, self._string_ids_off + idx * 4)
        if data_off >= self.file_size:
            raise ScanError("%s: string_data offset outside DEX" % self.name)
        _, body = read_uleb128(self.data, data_off)
        end = self.data.find(b"\x00", body)
        if end < 0 or end > self.file_size:
            raise ScanError("%s: unterminated string_data_item" % self.name)
        raw = self.data[body:end]
        try:
            text = raw.decode("utf-8")
        except UnicodeDecodeError:
            text = raw.decode("utf-8", "replace")
        self._strings[idx] = text
        return text

    def type_descriptor(self, idx):
        cached = self._types.get(idx)
        if cached is not None:
            return cached
        if idx >= self.type_ids_size:
            raise ScanError("%s: type index %d out of range" % (self.name, idx))
        desc = self.string(u32(self.data, self._type_ids_off + idx * 4))
        self._types[idx] = desc
        return desc

    def proto_descriptor(self, idx):
        cached = self._protos.get(idx)
        if cached is not None:
            return cached
        size = u32(self.data, 72)
        if idx >= size:
            raise ScanError("%s: proto index %d out of range" % (self.name, idx))
        shorty_idx, return_idx, params_off = struct.unpack_from(
            "<III", self.data, self._proto_ids_off + idx * 12
        )
        params = []
        if params_off:
            if params_off + 4 > self.file_size:
                raise ScanError("%s: type_list offset outside DEX" % self.name)
            count = u32(self.data, params_off)
            if params_off + 4 + count * 2 > self.file_size:
                raise ScanError("%s: truncated type_list" % self.name)
            for i in range(count):
                params.append(self.type_descriptor(u16(self.data, params_off + 4 + i * 2)))
        desc = "(" + "".join(params) + ")" + self.type_descriptor(return_idx)
        self._protos[idx] = desc
        return desc

    def method_refs(self):
        for i in range(self.method_ids_size):
            off = self._method_ids_off + i * 8
            class_idx, proto_idx, name_idx = struct.unpack_from("<HHI", self.data, off)
            desc = self.type_descriptor(class_idx)
            cls = desc[1:-1] if desc.startswith("L") and desc.endswith(";") else None
            yield cls, self.string(name_idx) + self.proto_descriptor(proto_idx)

    def field_refs(self):
        for i in range(self.field_ids_size):
            off = self._field_ids_off + i * 8
            class_idx, _type_idx, name_idx = struct.unpack_from("<HHI", self.data, off)
            desc = self.type_descriptor(class_idx)
            cls = desc[1:-1] if desc.startswith("L") and desc.endswith(";") else None
            yield cls, self.string(name_idx)


class ApiIndex:
    """api-versions.xml index: class since, superclass, declared members."""

    def __init__(self, path):
        try:
            root = ET.parse(path).getroot()
        except (ET.ParseError, OSError) as exc:
            raise ScanError("cannot load API XML %s: %s" % (path, exc))
        self.classes = {}
        self.method_since_by_sig = {}
        for node in root:
            if node.tag != "class":
                continue
            name = node.get("name")
            since = node.get("since")
            if not name or not since:
                continue
            ext = node.find("extends")
            members = {}
            for m in node.findall("method"):
                mname = m.get("name")
                if mname:
                    m_since = int(m.get("since") or since)
                    members[("m", mname)] = m_since
                    self.method_since_by_sig.setdefault(mname, set()).add(m_since)
            for f in node.findall("field"):
                fname = f.get("name")
                if fname:
                    members[("f", fname)] = int(f.get("since") or since)
            self.classes[name] = (int(since), ext.get("name") if ext is not None else None, members)
        if not self.classes:
            raise ScanError("API XML %s contains no class entries" % path)

    def member_since(self, cls, kind, member, max_depth=64):
        cur = cls
        seen = set()
        while cur is not None and cur not in seen and len(seen) < max_depth:
            seen.add(cur)
            entry = self.classes.get(cur)
            if entry is None:
                return None
            since, parent, members = entry
            found = members.get((kind, member))
            if found is not None:
                return found
            cur = parent
        return None

    def class_since(self, cls):
        entry = self.classes.get(cls)
        return entry[0] if entry else None

    def resolve(self, cls, kind, member):
        """Resolve a member to (since, basis) via hierarchy, then unique signature.

        Interfaces are not recorded by api-versions.xml, so a member inherited
        through an interface can be absent from the extends chain. When exactly
        one api level exists across the XML for that exact method signature, use
        it and mark the basis; ambiguous signatures stay unresolved.
        """
        since = self.member_since(cls, kind, member)
        if since is not None:
            return since, "chain"
        if kind == "m":
            levels = self.method_since_by_sig.get(member)
            if levels and len(levels) == 1:
                return next(iter(levels)), "signature-unique"
        return None, None


def load_dex_files(path):
    """Return [(entry_name, bytes)] from a .dex file or an APK's classes*.dex."""
    if not os.path.isfile(path):
        raise ScanError("input not found: %s" % path)
    if zipfile.is_zipfile(path):
        dex_entries = []
        try:
            with zipfile.ZipFile(path) as zf:
                for info in zf.infolist():
                    base = info.filename
                    if "/" in base or not base.endswith(".dex"):
                        continue
                    stem = base[: -len(".dex")]
                    if stem == "classes" or (stem.startswith("classes") and stem[7:].isdigit()):
                        dex_entries.append((base, zf.read(info)))
        except (zipfile.BadZipFile, OSError) as exc:
            raise ScanError("cannot read APK %s: %s" % (path, exc))
        dex_entries.sort(key=lambda item: 0 if item[0] == "classes.dex" else int(item[0][7:-4]))
        if not dex_entries:
            raise ScanError("%s: APK contains no top-level classes*.dex" % path)
        return "apk", dex_entries
    with open(path, "rb") as fh:
        return "dex", [(os.path.basename(path), fh.read())]


def find_api_xml(explicit):
    candidates = []
    if explicit:
        candidates.append(explicit)
    else:
        for env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
            root = os.environ.get(env)
            if root:
                candidates.append(os.path.join(root, "platforms", "android-34", "data", "api-versions.xml"))
        here = os.path.dirname(os.path.abspath(__file__))
        ancestors = [here]
        cur = here
        for _ in range(6):
            cur = os.path.dirname(cur)
            if cur in ancestors:
                break
            ancestors.append(cur)
        for base in ancestors:
            candidates.append(os.path.join(base, "toolchain", "sdk", "platforms", "android-34", "data", "api-versions.xml"))
            candidates.append(os.path.join(base, "sdk", "platforms", "android-34", "data", "api-versions.xml"))
    for cand in candidates:
        if os.path.isfile(cand):
            return os.path.abspath(cand)
    raise ScanError(
        "API XML not found; pass --api-xml PATH (looked at: %s)"
        % ", ".join(candidates[:4])
    )


def is_platform_class(cls):
    """AOSP framework namespaces; bundled androidx/android.support are excluded."""
    if cls.startswith("android/support/"):
        return False
    return cls.startswith(("android/", "java/", "javax/", "dalvik/"))


def is_java_high(cls):
    for prefix in JAVA_HIGH_PREFIXES:
        if cls == prefix.rstrip("/") or cls.startswith(prefix):
            return True
    return False


def scan(input_path, min_api, api_xml_path):
    kind, dex_entries = load_dex_files(input_path)
    index = ApiIndex(api_xml_path)
    dex_report = []
    method_refs = 0
    field_refs = 0
    api_seen = {}
    java_seen = {}
    unmatched = 0
    bases = {}
    sdk_int_ref = False

    for entry_name, data in dex_entries:
        dex = DexFile(entry_name, data)
        dex_methods = dex.method_ids_size
        dex_fields = dex.field_ids_size
        if dex_methods == 0 and dex_fields == 0:
            raise ScanError("%s: DEX has zero method and field ids" % entry_name)
        for cls, symbol in dex.method_refs():
            method_refs += 1
            if cls is None or not is_platform_class(cls):
                continue
            if is_java_high(cls):
                java_seen.setdefault((cls, "method", symbol), None)
            since, basis = index.resolve(cls, "m", symbol)
            if since is None:
                unmatched += 1
                continue
            bases[basis] = bases.get(basis, 0) + 1
            if since > min_api:
                api_seen.setdefault((since, "method", cls, symbol, basis), None)
        for cls, symbol in dex.field_refs():
            field_refs += 1
            if cls is None or not is_platform_class(cls):
                continue
            if cls == "android/os/Build$VERSION" and symbol == "SDK_INT":
                sdk_int_ref = True
            if is_java_high(cls):
                java_seen.setdefault((cls, "field", symbol), None)
            since, basis = index.resolve(cls, "f", symbol)
            if since is None:
                unmatched += 1
                continue
            bases[basis] = bases.get(basis, 0) + 1
            if since > min_api:
                api_seen.setdefault((since, "field", cls, symbol, basis), None)
        dex_report.append(
            {
                "entry": entry_name,
                "version": dex.version,
                "method_ids": dex_methods,
                "field_ids": dex_fields,
            }
        )

    total_refs = method_refs + field_refs
    if total_refs == 0:
        raise ScanError("zero method/field references parsed from %s" % input_path)

    api_refs = [
        {"api": api, "kind": kind, "class": cls, "symbol": symbol, "basis": basis}
        for (api, kind, cls, symbol, basis) in sorted(api_seen)
    ]
    java_refs = [
        {"class": cls, "kind": kind, "symbol": symbol}
        for (cls, kind, symbol) in sorted(java_seen)
    ]
    return {
        "tool": "api23check",
        "schema": 1,
        "input": os.path.abspath(input_path),
        "input_kind": kind,
        "min_api": min_api,
        "api_xml": api_xml_path,
        "dex": dex_report,
        "counts": {
            "dex_files": len(dex_report),
            "method_refs": method_refs,
            "field_refs": field_refs,
            "total_refs": total_refs,
            "api_refs": len(api_refs),
            "java_refs": len(java_refs),
            "unmatched_platform_refs": unmatched,
            "resolution_basis": dict(sorted(bases.items())),
            "sdk_int_reference_present": sdk_int_ref,
        },
        "api_refs": api_refs,
        "java_refs": java_refs,
        "limitations": LIMITATIONS,
    }


def print_report(report, list_limit):
    counts = report["counts"]
    print(
        "input: %s (%s, %d dex)"
        % (os.path.basename(report["input"]), report["input_kind"], counts["dex_files"])
    )
    print(
        "refs: methods=%d fields=%d total=%d"
        % (counts["method_refs"], counts["field_refs"], counts["total_refs"])
    )
    print("min-api: %d" % report["min_api"])
    print(
        "api>min: %d static candidate(s) (guard evaluation not performed)"
        % counts["api_refs"]
    )
    for item in report["api_refs"][:list_limit]:
        print("  [api=%d] %s -> %s" % (item["api"], item["class"], item["symbol"]))
    if counts["api_refs"] > list_limit:
        print("  ... %d more (see --json-out)" % (counts["api_refs"] - list_limit))
    print(
        "java-high (api>23-era classes): %d static candidate(s)"
        % counts["java_refs"]
    )
    for item in report["java_refs"][:list_limit]:
        print("  [java] %s -> %s" % (item["class"], item["symbol"]))
    if counts["java_refs"] > list_limit:
        print("  ... %d more (see --json-out)" % (counts["java_refs"] - list_limit))
    print(
        "unmatched platform refs: %d; SDK_INT reference seen: %s"
        % (counts["unmatched_platform_refs"], str(counts["sdk_int_reference_present"]).lower())
    )
    print("note: not NewApi equivalent; no API 23 runtime certification")


def parse_args(argv):
    parser = argparse.ArgumentParser(
        description="Inventory api>min and java.* references in a DEX or APK (stdlib only)."
    )
    parser.add_argument("input", help="APK (scans classes*.dex) or .dex file")
    parser.add_argument("--min-api", type=int, default=23, help="minimum API level (default 23)")
    parser.add_argument("--api-xml", default=None, help="path to api-versions.xml")
    parser.add_argument("--json-out", default=None, help="write the full report as JSON")
    parser.add_argument(
        "--strict",
        action="store_true",
        help="legacy semantic gate: exit 1 when any candidate reference exists",
    )
    parser.add_argument(
        "--list-limit",
        type=int,
        default=200,
        help="max entries printed per list (JSON keeps all; default 200)",
    )
    return parser.parse_args(argv)


def main(argv=None):
    args = parse_args(sys.argv[1:] if argv is None else argv)
    try:
        api_xml = find_api_xml(args.api_xml)
        report = scan(args.input, args.min_api, api_xml)
    except ScanError as exc:
        print("ERROR: %s" % exc, file=sys.stderr)
        return 2

    if args.json_out:
        try:
            with open(args.json_out, "w", encoding="utf-8") as fh:
                json.dump(report, fh, indent=2, sort_keys=True)
                fh.write("\n")
        except OSError as exc:
            print("ERROR: cannot write JSON report: %s" % exc, file=sys.stderr)
            return 2

    print_report(report, max(0, args.list_limit))
    if args.strict and (report["api_refs"] or report["java_refs"]):
        print(
            "STRICT: %d api>min + %d java-high candidate(s); legacy gate failed"
            % (len(report["api_refs"]), len(report["java_refs"]))
        )
        return 1
    if args.strict:
        print("STRICT: no candidate references found (still not NewApi equivalent)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
