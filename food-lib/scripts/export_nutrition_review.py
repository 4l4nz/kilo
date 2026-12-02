#!/usr/bin/env python3
"""Export a structured nutrition review table (food-lib/raw/nutrition_review.md) for auditing all foods."""

from __future__ import annotations

import json
import pathlib
import re
from collections import defaultdict

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
FOODS_PATH = ROOT_DIR / "foods.json"
SOURCES_PATH = ROOT_DIR / "sources.json"
BUILTIN_KT = ROOT_DIR.parent / "shared/src/commonMain/kotlin/app/kilo/data/BuiltinFoods.kt"
OUT_MD = ROOT_DIR / "raw" / "nutrition_review.md"


def parse_builtin_64() -> dict[str, dict]:
    if not BUILTIN_KT.exists():
        return {}
    text = BUILTIN_KT.read_text(encoding="utf-8")
    pat = re.compile(
        r'f\("([^"]+)",\s*"([^"]+)",\s*"[^"]+",\s*([\d.]+),\s*([\d.]+),\s*([\d.]+),\s*([\d.]+)'
    )
    out = {}
    for m in pat.finditer(text):
        out[m.group(1)] = {
            "name": m.group(2),
            "kcal": float(m.group(3)),
            "protein": float(m.group(4)),
            "carbs": float(m.group(5)),
            "fat": float(m.group(6)),
        }
    return out


def main() -> None:
    foods = json.loads(FOODS_PATH.read_text(encoding="utf-8"))["foods"]
    sources = json.loads(SOURCES_PATH.read_text(encoding="utf-8"))
    old64 = parse_builtin_64()

    lines = [
        f"# Kilo Food Library Nutrition Review ({len(foods)} items)",
        "",
        "## 1. Comparison vs Existing 64 BuiltinFoods.kt Items",
        "",
        "| key | 名称 | 旧 kcal/P/C/F | 新 kcal/P/C/F | Δkcal | 来源 |",
        "|---|---|---|---|---:|---|",
    ]

    by_key = {f["key"]: f for f in foods}
    for k, old in old64.items():
        new = by_key.get(k)
        if not new:
            lines.append(f"| `{k}` | MISSING | {old['kcal']:.0f}/{old['protein']}/{old['carbs']}/{old['fat']} | — | — | — |")
            continue
        p = new["per100"]
        dk = p["kcal"] - old["kcal"]
        src = sources.get(k, {})
        lines.append(
            f"| `{k}` | {new['name']} | "
            f"{old['kcal']:.0f} / {old['protein']:.1f} / {old['carbs']:.1f} / {old['fat']:.1f} | "
            f"{p['kcal']} / {p['protein']:.1f} / {p['carbs']:.1f} / {p['fat']:.1f} | "
            f"{dk:+.0f} | {src.get('method')} ({src.get('quality')}) |"
        )

    lines.extend(["", "## 2. Full Catalog by Category (per 100 g / 100 ml)", ""])
    by_cat = defaultdict(list)
    for f in foods:
        by_cat[f["category"]].append(f)

    for cat, items in by_cat.items():
        lines.append(f"### `{cat}` ({len(items)} items)")
        lines.append("")
        lines.append("| key | name | kcal | P | C | F | fib | sug | Na | alc | default unit | method |")
        lines.append("|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---|---|")
        for f in items:
            p = f["per100"]
            u0 = f["units"][0]
            uu = "ml" if f["liquid"] else "g"
            src = sources.get(f["key"], {})
            lines.append(
                f"| `{f['key']}` | {f['name']} | {p['kcal']} | {p['protein']:.1f} | {p['carbs']:.1f} | {p['fat']:.1f} | "
                f"{'-' if p['fiber'] is None else p['fiber']} | "
                f"{'-' if p['sugar'] is None else p['sugar']} | "
                f"{'-' if p['sodium'] is None else p['sodium']} | "
                f"{'-' if p['alcohol'] is None else p['alcohol']} | "
                f"{u0['label']}({u0['grams']}{uu}) | {src.get('method')} |"
            )
        lines.append("")

    OUT_MD.parent.mkdir(parents=True, exist_ok=True)
    OUT_MD.write_text("\n".join(lines), encoding="utf-8")
    print(f"Exported nutrition review ({len(foods)} items) -> {OUT_MD}")


if __name__ == "__main__":
    main()
