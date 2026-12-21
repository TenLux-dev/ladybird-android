#!/usr/bin/env python3
# Copyright (c) 2026, TenLux.
#
# Build-time ICU data trimmer for the Android build.
#
# It reads the static ICU data archive built by vcpkg (libicudata.a, which contains
# icudt<version>l_dat.o with the raw ICU .dat package in .rodata), drops the locale
# data that is not needed by the Android browser and writes:
#   * a trimmed ICU .dat package, and
#   * a small C translation unit that embeds that package via .incbin as icudt78_dat.
#
# The resulting object is compiled into liblagom-unicode.so instead of the ~27 MiB
# archive from vcpkg. Only the locale data is filtered: root/en/ru (and en_GB/en_US/
# en_001/ru_RU) display names, formatting, time zone names, collation and RBNF data
# are kept, along with all non-locale data (Unicode properties, normalizers, brkitr
# rules/dictionaries, transliterators, converters, etc.).
#
# Usage: trim_icu_data.py <libicudata.a> <out.dat> <out.c> [--list]

import re
import struct
import sys

KEEP_LOCALES = {"root", "en", "en_US", "en_GB", "en_001", "ru", "ru_RU"}
# Root-level resource bundles that are not locale bundles but whose names look like locale ids.
CORE_ROOT_RES = {
    "pool", "res_index", "numberingSystems", "pluralRanges", "likelySubtags",
    "supplementalData", "zoneinfo64", "langInfo", "metaZones", "metadata",
    "keyTypeData", "currencyNumericCodes", "bcp47", "calendarData", "dayPeriods",
    "measureUnit", "unitQuantities", "postalCodeData", "windowsZones", "uts46",
}
KEEP_LOCALE_DIRS = {"unit", "lang", "curr", "region", "zone", "rbnf", "coll"}
KEEP_DIR_FILES = {"pool.res", "res_index.res", "root.res", "en.res", "en_US.res", "en_GB.res", "en_001.res", "ru.res", "ru_RU.res"}

LOCALE_RE = re.compile(r"^(?:[a-z]{2,3}(?:_[A-Za-z0-9]+)*|[A-Z][a-z]{3}(?:_[A-Za-z0-9]+)*)$")


def read_ar_member(archive_path):
    """Return the single .o member of a GNU ar archive."""
    buf = open(archive_path, "rb").read()
    if buf[:8] != b"!<arch>\n":
        raise SystemExit(f"{archive_path}: not an ar archive")
    pos = 8
    long_names = b""
    objects = []
    while pos + 60 <= len(buf):
        hdr = buf[pos:pos + 60]
        if hdr[58:60] != b"`\n":
            break
        name = hdr[:16].decode("latin1").strip()
        size = int(hdr[48:58].decode("ascii").strip())
        data = buf[pos + 60:pos + 60 + size]
        pos += 60 + size + (size & 1)
        if name == "//":
            long_names = data
            continue
        if name in ("/", "/SYM64/", "__.SYMDEF", "__.SYMDEF SORTED"):
            continue
        if name.startswith("/") and name[1:].isdigit():
            off = int(name[1:])
            name = long_names[off:].split(b"/", 1)[0].decode("latin1")
        if name.endswith("/"):
            name = name[:-1]
        if name.endswith(".o"):
            objects.append((name, data))
    if len(objects) != 1:
        raise SystemExit(f"{archive_path}: expected exactly one object member, found {[n for n, _ in objects]}")
    return objects[0]


def elf_section(obj, wanted):
    if obj[:4] != b"\x7fELF" or obj[4] != 2 or obj[5] != 1:
        raise SystemExit("ICU data object is not ELF64 little-endian")
    shoff = struct.unpack_from("<Q", obj, 0x28)[0]
    shentsize, shnum, shstrndx = struct.unpack_from("<HHH", obj, 0x3A)
    def section(i):
        return struct.unpack_from("<IIQQQQIIQQ", obj, shoff + i * shentsize)
    strsec = section(shstrndx)
    strtab = obj[strsec[4]:strsec[4] + strsec[5]]
    for i in range(shnum):
        s = section(i)
        name = strtab[s[0]:].split(b"\0", 1)[0].decode("latin1")
        if name == wanted:
            return obj[s[4]:s[4] + s[5]]
    raise SystemExit(f"ELF section {wanted} not found")


def parse_package(dat):
    if dat[2:4] != b"\xda\x27":
        raise SystemExit("not an ICU .dat package (bad magic)")
    header_size = struct.unpack_from("<H", dat, 0)[0]
    if dat[8:12] != b"\x00\x00\x02\x00" and dat[12:16] != b"CmnD":
        pass
    count = struct.unpack_from("<I", dat, header_size)[0]
    toc = header_size + 4
    entries = []
    for i in range(count):
        name_off, data_off = struct.unpack_from("<II", dat, toc + 8 * i)
        p = header_size + name_off
        end = dat.index(b"\0", p)
        name = dat[p:end].decode("latin1")
        entries.append((name, header_size + data_off))
    if count == 0:
        return dat[:header_size], []
    first_data_off = entries[0][1]
    items = []
    for i, (name, off) in enumerate(entries):
        end = entries[i + 1][1] if i + 1 < count else len(dat)
        if off % 16 != 0 or end < off:
            raise SystemExit(f"bad ICU package offset for {name}")
        items.append((name, dat[off:end]))
    if first_data_off % 16 != 0:
        raise SystemExit("bad ICU package data alignment")
    return dat[:header_size], items


def keep_item(full_name):
    prefix, _, rel = full_name.partition("/")
    if not rel:
        return True
    if "/" in rel:
        top, base = rel.split("/", 1)
    else:
        top, base = None, rel

    if top is None:
        if not rel.endswith(".res"):
            return True
        stem = rel[:-4]
        if stem in CORE_ROOT_RES:
            return True
        if not LOCALE_RE.match(stem):
            return True
        return stem in KEEP_LOCALES

    if top in KEEP_LOCALE_DIRS:
        if base.endswith(".res"):
            stem = base[:-4]
            if stem in KEEP_DIR_FILES:
                return True
            if stem in KEEP_LOCALES:
                return True
            if not LOCALE_RE.match(stem):
                return True
            return False
        # non-resource data in these dirs (e.g. coll/ucadata.icu) is required
        return True

    if top == "brkitr" and base.endswith(".dict"):
        # Dictionaries for dictionary-based word segmentation of zh/ja/khmer/burmese/lao/thai
        # (~2.8 MiB). The rule-based break data (line/word/sentence rules) is kept.
        return False

    # translit and everything else: keep.
    return True


def build_package(header, items):
    count = len(items)
    base = 4 + 8 * count
    strings = b""
    name_offsets = []
    for name, _ in items:
        name_offsets.append(base + len(strings))
        strings += name.encode("latin1") + b"\0"
    off = base + len(strings)
    pad = (16 - (off % 16)) % 16
    strings += b"\xaa" * pad
    off += pad
    toc_entries = bytearray()
    data = bytearray()
    for i, (name, blob) in enumerate(items):
        toc_entries += struct.pack("<II", name_offsets[i], off)
        data += blob
        off += len(blob)
        if len(blob) % 16:
            raise SystemExit(f"item {name} length {len(blob)} is not 16-aligned")
    toc = struct.pack("<I", count) + bytes(toc_entries) + strings + bytes(data)
    return header + toc


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    listing = "--list" in sys.argv
    if len(args) < 1:
        raise SystemExit(__doc__)
    archive = args[0]
    obj_name, obj = read_ar_member(archive)
    dat = elf_section(obj, ".rodata")
    header, items = parse_package(dat)
    if listing:
        root_names = sorted(n for n, _ in items if "/" in n and n.count("/") == 1)
        print("root .res:", ", ".join(n.split("/", 1)[1] for n in root_names if n.endswith(".res") and not LOCALE_RE.match(n.split("/", 1)[1][:-4])))
        print("all root .res count", sum(1 for n in root_names if n.endswith(".res")))
    kept = [(n, b) for n, b in items if keep_item(n)]
    if listing:
        print(f"items {len(items)} -> {len(kept)}; bytes {sum(len(b) for _, b in items)} -> {sum(len(b) for _, b in kept)}")
        by = {}
        for n, b in items:
            if not keep_item(n):
                top = n.split("/", 1)[1].split("/", 1)[0] if n.count("/") > 1 else "(root locales)"
                by[top] = by.get(top, 0) + len(b)
        for k, v in sorted(by.items()):
            print(f"  dropped {k}: {v} bytes")
        return
    if len(args) != 3:
        raise SystemExit(__doc__)
    out_dat, out_c = args[1], args[2]
    package = build_package(header, kept)
    # self-check
    _, check = parse_package(package)
    if [(n, b) for n, b in check] != kept:
        raise SystemExit("internal error: rebuilt ICU package does not round-trip")
    open(out_dat, "wb").write(package)
    def cstr(s):
        return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'
    lines = [
        "/* Generated by Libraries/LibUnicode/trim_icu_data.py. Do not edit. */",
        "__asm__(",
        '    ".section .rodata\\n"',
        '    ".balign 16\\n"',
        '    ".globl icudt78_dat\\n"',
        '    ".hidden icudt78_dat\\n"',
        '    ".type icudt78_dat,%object\\n"',
        '    "icudt78_dat:\\n"',
        '    ".incbin \\"' + out_dat.replace("\\", "\\\\").replace('"', '\\"') + '\\"\\n"',
        '    ".size icudt78_dat, .-icudt78_dat\\n"',
        '    ".section .note.GNU-stack,\\"\\",%progbits\\n"',
        ");",
        "",
    ]
    open(out_c, "w").write("\n".join(lines))
    print(f"ICU data trimmed: {len(items)} -> {len(kept)} items, {len(dat)} -> {len(package)} bytes")


if __name__ == "__main__":
    main()
