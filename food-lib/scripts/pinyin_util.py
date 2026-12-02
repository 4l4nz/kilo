#!/usr/bin/env python3
"""Self-contained Chinese pinyin conversion and polyphone detection for Kilo food library."""

from __future__ import annotations

import json
import pathlib
import re
from typing import Any

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
PINYIN_TABLE_PATH = ROOT_DIR / "data" / "pinyin_table.json"

_PAREN_RE = re.compile(r"\([^)]*\)")
_CJK_RE = re.compile(r"[\u4e00-\u9fff]")


def strip_parentheses(name: str) -> str:
    """Return base food name with halfwidth parenthetical annotations removed."""
    return _PAREN_RE.sub("", name).strip()


def load_pinyin_table(path: pathlib.Path = PINYIN_TABLE_PATH) -> dict[str, Any]:
    with path.open("r", encoding="utf-8") as f:
        return json.load(f)


def name_to_pinyin(name: str, table: dict[str, Any] | None = None) -> tuple[str, str, list[str]]:
    """Convert food name (ignoring parenthetical suffixes) into (pinyin, initials, syllables)."""
    if table is None:
        table = load_pinyin_table()

    chars: dict[str, str] = table["chars"]
    overrides: dict[str, list[str]] = table.get("overrides", {})
    max_override_len = max((len(k) for k in overrides), default=0)

    base = strip_parentheses(name)
    syllables: list[str] = []
    i = 0
    n = len(base)
    while i < n:
        matched = False
        if max_override_len > 0:
            for length in range(min(max_override_len, n - i), 1, -1):
                chunk = base[i : i + length]
                if chunk in overrides:
                    syllables.extend(overrides[chunk])
                    i += length
                    matched = True
                    break
        if matched:
            continue

        ch = base[i]
        if ch.isspace() or ch in "-·/":
            i += 1
            continue
        if ch.isascii() and ch.isalpha():
            syllables.append(ch.lower())
            i += 1
            continue
        if _CJK_RE.match(ch):
            if ch not in chars:
                raise KeyError(f"Character '{ch}' in '{name}' missing from {PINYIN_TABLE_PATH}")
            syllables.append(chars[ch])
            i += 1
            continue
        raise ValueError(f"Unsupported character '{ch}' outside parentheses in food name '{name}'")

    pinyin = "".join(syllables)
    initials = "".join(s[0] for s in syllables)
    return pinyin, initials, syllables


def detect_polyphones(name: str, table: dict[str, Any] | None = None) -> list[dict[str, Any]]:
    """Detect characters outside parentheses that have multiple common Mandarin readings."""
    if table is None:
        table = load_pinyin_table()

    polyphones: dict[str, list[str]] = table.get("polyphones", {})
    base = strip_parentheses(name)
    pinyin, _, _ = name_to_pinyin(name, table)
    hits: list[dict[str, Any]] = []
    seen: set[str] = set()
    for ch in base:
        if ch in polyphones and ch not in seen:
            seen.add(ch)
            hits.append(
                {
                    "char": ch,
                    "readings": polyphones[ch],
                    "resolved_pinyin": pinyin,
                }
            )
    return hits
