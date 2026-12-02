#!/usr/bin/env python3
"""Auto-populate missing CJK characters in food-lib/data/pinyin_table.json using macOS CoreFoundation.

Existing entries, curated food polyphone overrides, and polyphone lists are preserved untouched.
The resulting JSON file is fully static and portable across OSes.
"""

from __future__ import annotations

import ctypes
import json
import pathlib
import re

from build import load_catalog_items
from pinyin_util import strip_parentheses

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
PINYIN_TABLE_PATH = ROOT_DIR / "data" / "pinyin_table.json"
CJK_RE = re.compile(r"[\u4e00-\u9fff]")


def make_cf_converter():
    cf = ctypes.CDLL("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation")
    kCFStringEncodingUTF8 = 0x08000100
    cf.CFStringCreateWithCString.argtypes = [ctypes.c_void_p, ctypes.c_char_p, ctypes.c_uint32]
    cf.CFStringCreateWithCString.restype = ctypes.c_void_p
    cf.CFStringCreateMutableCopy.argtypes = [ctypes.c_void_p, ctypes.c_long, ctypes.c_void_p]
    cf.CFStringCreateMutableCopy.restype = ctypes.c_void_p
    cf.CFStringTransform.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_bool]
    cf.CFStringTransform.restype = ctypes.c_bool
    cf.CFStringGetCString.argtypes = [ctypes.c_void_p, ctypes.c_char_p, ctypes.c_long, ctypes.c_uint32]
    cf.CFStringGetCString.restype = ctypes.c_bool
    cf.CFRelease.argtypes = [ctypes.c_void_p]

    t_ml = ctypes.c_void_p.in_dll(cf, "kCFStringTransformMandarinLatin")
    t_sd = ctypes.c_void_p.in_dll(cf, "kCFStringTransformStripDiacritics")

    def convert(ch: str) -> str:
        s = cf.CFStringCreateWithCString(None, ch.encode("utf-8"), kCFStringEncodingUTF8)
        m = cf.CFStringCreateMutableCopy(None, 0, s)
        cf.CFStringTransform(m, None, t_ml, False)
        cf.CFStringTransform(m, None, t_sd, False)
        buf = ctypes.create_string_buffer(128)
        cf.CFStringGetCString(m, buf, 128, kCFStringEncodingUTF8)
        cf.CFRelease(m)
        cf.CFRelease(s)
        out = buf.value.decode("utf-8").strip().lower()
        out = re.sub(r"[^a-z]", "", out)
        if not out:
            raise ValueError(f"Failed to convert '{ch}' to ASCII pinyin")
        return out

    return convert


def main() -> None:
    table = json.loads(PINYIN_TABLE_PATH.read_text(encoding="utf-8"))
    chars: dict[str, str] = table["chars"]
    items, _ = load_catalog_items()

    missing: set[str] = set()
    for it in items:
        base = strip_parentheses(it["name"])
        for ch in base:
            if CJK_RE.match(ch) and ch not in chars:
                missing.add(ch)

    if not missing:
        print(f"pinyin_table.json already covers all characters ({len(chars)} chars).")
        return

    conv = make_cf_converter()
    for ch in sorted(missing):
        chars[ch] = conv(ch)

    table["chars"] = dict(sorted(chars.items()))
    PINYIN_TABLE_PATH.write_text(json.dumps(table, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Added {len(missing)} characters to {PINYIN_TABLE_PATH} (total {len(chars)} chars).")


if __name__ == "__main__":
    main()
