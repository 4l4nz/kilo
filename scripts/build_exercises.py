#!/usr/bin/env python3
"""Builds Kilo's preset exercise library from a local openGym checkout.

    python3 -I scripts/build_exercises.py ~/Projects/openGym shared/src/commonMain/composeResources/files/exercises.json

Reads catalogue/exercises/*.json, catalogue/i18n/zh.json and the zh UI locale (for muscle,
equipment and category names), and writes one compact JSON file:

    {"version": N, "labels": {"<english term>": "<中文>"}, "aliases": {"<variant id>": "<base id>"}, "exercises": [{...}]}

Each exercise: id, zh (name), en, py (pinyin initials of the Chinese name), bp (body part),
t (target muscle), s (secondary muscles), eq (equipment), c (category), i (Chinese steps), ie (English steps).
Entries without a name are openGym's female-variant media records and are skipped.
openGym is AGPL-3.0 (exercisedb texts MIT); Kilo is for personal use (PRD §9).
"""
import json
import re
import sys
from pathlib import Path

VERSION = 3  # 2: sled machine relabelled 滑车器械, 3: English steps (ie)

# GB2312 level-1 hanzi are ordered by pinyin, so the first letter falls out of the code point.
_GB_TABLE = [
    (-20319, "a"), (-20283, "b"), (-19775, "c"), (-19218, "d"), (-18710, "e"), (-18526, "f"),
    (-18239, "g"), (-17922, "h"), (-17417, "j"), (-16474, "k"), (-16212, "l"), (-15640, "m"),
    (-15165, "n"), (-14922, "o"), (-14914, "p"), (-14630, "q"), (-14149, "r"), (-14090, "s"),
    (-13318, "t"), (-12838, "w"), (-12556, "x"), (-11847, "y"), (-11055, "z"),
]
# Level-2 hanzi (outside the ordered block) that show up in exercise names.
_EXTRA = {
    "髋": "k", "肱": "g", "腘": "g", "踝": "h", "胛": "j", "腓": "f", "髂": "q", "骶": "d",
    "颈": "j", "趾": "z", "膑": "b", "蹬": "d", "铃": "l", "哑": "y", "杠": "g", "臀": "t",
    "绳": "s", "壶": "h", "屈": "q", "悬": "x", "蹲": "d", "躯": "q", "扭": "n", "袋": "d",
    "棍": "g", "锤": "h", "瑜": "y", "伽": "j", "垫": "d", "拱": "g", "斜": "x", "俯": "f",
    "卧": "w", "撑": "c", "腱": "j", "腕": "w", "蝶": "d", "鸟": "n", "猫": "m", "鹤": "h",
    "蛙": "w", "蟹": "x", "熊": "x", "犬": "q", "凳": "d", "肘": "z", "脊": "j", "膝": "x",
    "胫": "j", "髌": "b", "趴": "p", "仑": "l", "缆": "l", "绕": "r", "蚌": "b", "鸽": "g",
    "蜷": "q", "跷": "q", "踮": "d", "撅": "j", "挺": "t", "跪": "g", "蹦": "b", "跨": "k",
}
_missing: set = set()



LABEL_OVERRIDES = {"sled machine": "滑车器械"}

def initial(ch: str) -> str:
    if ch.isascii():
        return ch.lower() if ch.isalnum() else ""
    if ch in _EXTRA:
        return _EXTRA[ch]
    try:
        b = ch.encode("gb2312")
    except UnicodeEncodeError:
        _missing.add(ch)
        return ""
    if len(b) != 2:
        return ""
    code = b[0] * 256 + b[1] - 65536
    if code < _GB_TABLE[0][0] or code > -10247:
        _missing.add(ch)
        return ""
    letter = ""
    for start, l in _GB_TABLE:
        if code >= start:
            letter = l
    return letter


def initials(text: str) -> str:
    return "".join(initial(ch) for ch in text)


def load_locale(path: Path) -> dict:
    text = path.read_text(encoding="utf-8")
    out = {}
    for key, value in re.findall(r"'([^'\n]+)':\s*'([^'\n]*)'", text):
        out.setdefault(key, value)
    for key, value in re.findall(r'"([^"\n]+)":\s*"([^"\n]*)"', text):
        out.setdefault(key, value)
    return out


def main(open_gym: Path, out: Path) -> None:
    catalogue = open_gym / "catalogue"
    zh = json.loads((catalogue / "i18n" / "zh.json").read_text(encoding="utf-8"))
    locale = load_locale(open_gym / "frontend" / "src" / "locales" / "zh.js")

    exercises = []
    aliases = {}
    terms = set()
    for f in sorted((catalogue / "exercises").glob("*.json")):
        d = json.loads(f.read_text(encoding="utf-8"))
        if not d.get("name"):
            # A female-variant media record: workouts that name it are the base exercise.
            if d.get("variantOf"):
                aliases[d["id"]] = d["variantOf"]
            continue
        t = zh.get(d["id"], {})
        name_zh = (t.get("name") or d["name"]).strip()
        steps = t.get("instructions") or d.get("instructions") or []
        e = {
            "id": d["id"],
            "zh": name_zh,
            "en": d["name"],
            "py": initials(name_zh),
            "bp": d.get("bodyPart") or "",
            "t": d.get("target") or "",
            "s": d.get("secondaryMuscles") or [],
            "eq": d.get("equipment") or "",
            "c": d.get("category") or "",
            "i": steps,
            "ie": d.get("instructions") or [],
        }
        terms.update([e["bp"], e["t"], e["eq"], e["c"], *e["s"]])
        exercises.append(e)

    terms.discard("")
    labels = {term: locale[term] for term in sorted(terms) if term in locale}
    # openGym calls the leg press / hack squat sled 雪橇; the exercise names already say 滑车.
    labels.update({term: zh for term, zh in LABEL_OVERRIDES.items() if term in labels})
    unlabeled = sorted(terms - labels.keys())

    out.parent.mkdir(parents=True, exist_ok=True)
    payload = {"version": VERSION, "labels": labels, "aliases": aliases, "exercises": exercises}
    out.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{len(exercises)} exercises, {len(labels)} labels, {out.stat().st_size // 1024} KB -> {out}")
    if unlabeled:
        print("no zh label:", ", ".join(unlabeled))
    if _missing:
        print("no pinyin initial:", "".join(sorted(_missing)))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(Path(sys.argv[1]).expanduser(), Path(sys.argv[2]))
