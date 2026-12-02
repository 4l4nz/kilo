#!/usr/bin/env python3
"""Validate food-lib deliverables against every requirement in docs/handoff/food-library.md §7."""

from __future__ import annotations

import argparse
import json
import pathlib
import re
import struct
import subprocess
import sys
from typing import Any

from PIL import Image

from build import APP_FOODS_PATH, CATEGORIES, CATEGORY_RANK, compute_recipe_per100
from index_usda import get_by_fdc_id, get_connection
from pinyin_util import detect_polyphones, load_pinyin_table, name_to_pinyin

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
FOODS_PATH = ROOT_DIR / "foods.json"
SOURCES_PATH = ROOT_DIR / "sources.json"
CREDITS_PATH = ROOT_DIR / "credits.json"
IMAGES_DIR = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "food_images"  # images live in the app's resources (one copy)
REPORT_PATH = ROOT_DIR / "validation_report.txt"
DEFAULT_V2_BASELINE = ROOT_DIR / "raw" / "foods_v2_baseline.json"

KEY_RE = re.compile(r"^[a-z0-9_]+$")
ASCII_LOWER_RE = re.compile(r"^[a-z]+$")
NOTE_INTERNAL_TERM_RE = re.compile(
    r"(USDA|FDC|SR Legacy|FNDDS|Foundation|出品率|估算|配方)",
    re.IGNORECASE,
)
EN_FORBIDDEN_CHAR_RE = re.compile(
    r"[\u4e00-\u9fff\u3000-\u303f\uff00-\uffef\u2018-\u201f\u2013\u2014]"
)
EN_SINGLE_UNIT_RE = re.compile(r"^1 (\S+)$")
# Words that FoodDialogs.kt's simple englishPlural() would pluralize awkwardly (e.g. "2 tomatos", "2 gs")
EN_AWKWARD_PLURAL_WORDS = {
    "tomato", "potato", "leaf", "loaf", "half", "knife", "shelf",
    "fish", "shrimp", "deer", "sheep", "g", "kg", "ml", "l", "oz", "lb",
    "tbsp", "tsp", "pc", "pcs",
}
V2_INVARIANT_FIELDS = (
    "key", "name", "aliases", "pinyin", "initials", "category",
    "liquid", "per100", "units", "popularity", "image", "note",
)

EXISTING_64_KEYS = [
    "rice", "brown_rice", "congee", "mantou", "noodles", "wholewheat_bread",
    "white_bread", "oats", "corn", "sweet_potato", "potato", "youtiao",
    "baozi_pork", "jiaozi_pork", "guotie", "egg", "milk", "milk_skim",
    "soy_milk", "yogurt", "greek_yogurt", "tofu", "whey", "chicken_breast",
    "chicken_leg", "beef_lean", "pork_tenderloin", "salmon", "shrimp",
    "fish_white", "broccoli", "spinach", "tomato", "cucumber", "lettuce",
    "stir_fry_greens", "salad", "apple", "banana", "orange", "grape",
    "watermelon", "strawberry", "blueberry", "kiwi", "avocado", "almond",
    "walnut", "peanut", "dark_chocolate", "americano", "latte", "cola",
    "cola_zero", "orange_juice", "beer", "kungpao_chicken", "tomato_egg",
    "pepper_pork", "mapo_tofu", "braised_pork", "yuxiang_pork",
    "egg_fried_rice", "beef_noodle",
]

ALLOWED_PHOTO_LICENSES = {
    "CC0",
    "CC0 1.0",
    "Public Domain",
    "CC BY 2.0",
    "CC BY 3.0",
    "CC BY 4.0",
    "CC BY-SA 2.0",
    "CC BY-SA 3.0",
    "CC BY-SA 4.0",
}

MAX_IMAGE_BYTES = 40 * 1024
MAX_TOTAL_IMAGE_BYTES = 20 * 1024 * 1024


def inspect_webp_chunks(data: bytes) -> list[str]:
    """Parse top-level RIFF WebP chunks to verify absence of EXIF/XMP/ICCP metadata."""
    if len(data) < 12 or data[:4] != b"RIFF" or data[8:12] != b"WEBP":
        raise ValueError("Not a valid RIFF WEBP file")
    chunks: list[str] = []
    pos = 12
    while pos + 8 <= len(data):
        fourcc = data[pos : pos + 4].decode("ascii", errors="replace")
        chunk_size = struct.unpack("<I", data[pos + 4 : pos + 8])[0]
        chunks.append(fourcc)
        pos += 8 + chunk_size + (chunk_size % 2)
    return chunks


def _is_int(val: Any) -> bool:
    return isinstance(val, int) and not isinstance(val, bool)


def _is_num(val: Any) -> bool:
    return isinstance(val, (int, float)) and not isinstance(val, bool)


def _has_at_most_one_decimal(val: float | int) -> bool:
    return abs(round(val, 1) - float(val)) < 1e-6


def load_v2_baseline(baseline_path: pathlib.Path | None = None) -> tuple[dict[str, Any] | None, str]:
    """Load previous v2 foods.json for invariance checking."""
    if baseline_path is not None:
        return json.loads(baseline_path.read_text(encoding="utf-8")), str(baseline_path)
    if DEFAULT_V2_BASELINE.exists():
        return json.loads(DEFAULT_V2_BASELINE.read_text(encoding="utf-8")), str(DEFAULT_V2_BASELINE.relative_to(ROOT_DIR.parent))
    try:
        raw = subprocess.check_output(
            ["git", "show", "HEAD:food-lib/foods.json"],
            cwd=str(ROOT_DIR.parent),
            text=True,
            stderr=subprocess.DEVNULL,
        )
        doc = json.loads(raw)
        if doc.get("version") == 2:
            return doc, "git:HEAD:food-lib/foods.json"
    except Exception:
        pass
    return None, "none"


def validate(
    sample_mode: bool = False,
    data_only: bool = False,
    baseline_path: pathlib.Path | None = None,
) -> tuple[list[str], list[str], dict[str, Any]]:
    errors: list[str] = []
    warnings: list[str] = []
    stats: dict[str, Any] = {}

    # 1. Load JSON files
    try:
        foods_doc = json.loads(FOODS_PATH.read_text(encoding="utf-8"))
    except Exception as e:
        return [f"foods.json failed to parse: {e}"], [], {}

    try:
        sources_doc = json.loads(SOURCES_PATH.read_text(encoding="utf-8"))
    except Exception as e:
        return [f"sources.json failed to parse: {e}"], [], {}

    credits_doc: dict[str, Any] = {}
    if not data_only:
        try:
            credits_doc = json.loads(CREDITS_PATH.read_text(encoding="utf-8"))
        except Exception as e:
            return [f"credits.json failed to parse: {e}"], [], {}

    if foods_doc.get("version") != 3:
        errors.append(f"foods.json version must be 3, got {foods_doc.get('version')!r}")
    if not isinstance(foods_doc.get("generated"), str) or not foods_doc["generated"]:
        errors.append("foods.json missing valid 'generated' date string")

    foods = foods_doc.get("foods")
    if not isinstance(foods, list) or not foods:
        return errors + ["foods.json 'foods' must be a non-empty list"], warnings, stats

    pinyin_table = load_pinyin_table()

    seen_keys: set[str] = set()
    seen_names: set[str] = set()
    alias_owner: dict[str, str] = {}
    seen_en_names: dict[str, str] = {}
    en_alias_owner: dict[str, str] = {}
    foods_by_key: dict[str, dict[str, Any]] = {}
    first_image_owner: dict[str, str] = {}
    cat_counts: dict[str, int] = {c: 0 for c in CATEGORIES}
    quality_counts: dict[str, int] = {"measured": 0, "calculated": 0, "estimated": 0}

    prev_sort_tuple: tuple[int, int] | None = None

    for idx, item in enumerate(foods):
        if not isinstance(item, dict):
            errors.append(f"foods[{idx}] is not an object")
            continue

        key = item.get("key")
        prefix = f"[{key or f'index:{idx}'}]"

        # Required fields presence
        required_fields = [
            "key", "name", "aliases", "pinyin", "initials", "category",
            "liquid", "per100", "units", "popularity", "image", "en",
        ]
        for field in required_fields:
            if field not in item:
                errors.append(f"{prefix} missing required field '{field}'")

        # key
        if not isinstance(key, str) or not KEY_RE.match(key):
            errors.append(f"{prefix} invalid key format (must match ^[a-z0-9_]+$)")
        elif key in seen_keys:
            errors.append(f"{prefix} duplicate key")
        else:
            seen_keys.add(key)
            foods_by_key[key] = item

        # name
        name = item.get("name")
        if not isinstance(name, str) or not name.strip():
            errors.append(f"{prefix} invalid empty name")
        else:
            if "（" in name or "）" in name:
                errors.append(f"{prefix} name contains fullwidth parentheses: '{name}'")
            if name in seen_names:
                errors.append(f"{prefix} duplicate name: '{name}'")
            seen_names.add(name)

        # aliases
        aliases = item.get("aliases")
        if not isinstance(aliases, list) or not all(isinstance(a, str) and a.strip() for a in aliases):
            errors.append(f"{prefix} aliases must be a list of non-empty strings")
        else:
            for a in aliases:
                if "（" in a or "）" in a:
                    warnings.append(f"{prefix} alias contains fullwidth parentheses: '{a}'")
                if a in alias_owner:
                    errors.append(f"{prefix} duplicate alias '{a}' (already used by '{alias_owner[a]}')")
                else:
                    alias_owner[a] = str(key)

        # category & popularity & sort order
        category = item.get("category")
        popularity = item.get("popularity")
        if category not in CATEGORY_RANK:
            errors.append(f"{prefix} invalid category '{category}'")
        else:
            cat_counts[category] += 1
        if not _is_int(popularity) or not (1 <= popularity <= 5):
            errors.append(f"{prefix} popularity must be integer 1..5, got {popularity!r}")
        elif category in CATEGORY_RANK:
            cur_tuple = (CATEGORY_RANK[category], -popularity)
            if prev_sort_tuple is not None and cur_tuple < prev_sort_tuple:
                errors.append(f"{prefix} out of sort order (category order then popularity desc)")
            prev_sort_tuple = cur_tuple

        # liquid & note
        if not isinstance(item.get("liquid"), bool):
            errors.append(f"{prefix} liquid must be boolean")
        note = item.get("note")
        if note is not None and not isinstance(note, str):
            errors.append(f"{prefix} note must be string or null")
        elif isinstance(note, str) and NOTE_INTERNAL_TERM_RE.search(note):
            m = NOTE_INTERNAL_TERM_RE.search(note)
            errors.append(
                f"{prefix} user-facing note contains internal term '{m.group(0)}': '{note}'"
            )

        # pinyin & initials
        pinyin = item.get("pinyin")
        initials = item.get("initials")
        if not isinstance(pinyin, str) or not ASCII_LOWER_RE.match(pinyin):
            errors.append(f"{prefix} pinyin must be lowercase ASCII letters only, got {pinyin!r}")
        if not isinstance(initials, str) or not ASCII_LOWER_RE.match(initials):
            errors.append(f"{prefix} initials must be lowercase ASCII letters only, got {initials!r}")
        if isinstance(name, str) and name.strip():
            try:
                exp_pinyin, exp_initials, _ = name_to_pinyin(name, pinyin_table)
                if pinyin != exp_pinyin:
                    errors.append(f"{prefix} pinyin mismatch: got '{pinyin}', expected '{exp_pinyin}'")
                if initials != exp_initials:
                    errors.append(f"{prefix} initials mismatch: got '{initials}', expected '{exp_initials}'")
                poly_hits = detect_polyphones(name, pinyin_table)
                if poly_hits:
                    hit_desc = ", ".join(f"{h['char']}({'/'.join(h['readings'])})" for h in poly_hits)
                    warnings.append(f"[polyphone] {key} ({name}) -> {pinyin}: contains {hit_desc}")
            except Exception as e:
                errors.append(f"{prefix} pinyin check error: {e}")

        # per100 nutrition
        per100 = item.get("per100")
        if not isinstance(per100, dict):
            errors.append(f"{prefix} per100 must be an object")
        else:
            kcal = per100.get("kcal")
            protein = per100.get("protein")
            carbs = per100.get("carbs")
            fat = per100.get("fat")
            fiber = per100.get("fiber")
            sugar = per100.get("sugar")
            sodium = per100.get("sodium")
            alcohol = per100.get("alcohol")

            if not _is_int(kcal) or not (0 <= kcal <= 900):
                errors.append(f"{prefix} kcal must be integer 0..900, got {kcal!r}")
            for fname, fval in [("protein", protein), ("carbs", carbs), ("fat", fat)]:
                if not _is_num(fval) or fval < 0 or not _has_at_most_one_decimal(fval):
                    errors.append(f"{prefix} {fname} must be non-negative number (<=1 decimal), got {fval!r}")
            for fname, fval in [("fiber", fiber), ("sugar", sugar), ("alcohol", alcohol)]:
                if fval is not None and (not _is_num(fval) or fval < 0 or not _has_at_most_one_decimal(fval)):
                    errors.append(f"{prefix} {fname} must be null or non-negative number (<=1 decimal), got {fval!r}")
            if sodium is not None and (not _is_int(sodium) or sodium < 0):
                errors.append(f"{prefix} sodium must be null or non-negative integer, got {sodium!r}")

            if all(_is_num(x) for x in (protein, carbs, fat)):
                alc_v = float(alcohol) if _is_num(alcohol) else 0.0
                macro_sum = float(protein) + float(carbs) + float(fat) + alc_v
                if macro_sum > 100.0 + 1e-6:
                    errors.append(f"{prefix} protein+carbs+fat+alcohol = {macro_sum:.1f} > 100")
                if fiber is not None and _is_num(fiber) and float(fiber) > float(carbs) + 1e-6:
                    errors.append(f"{prefix} fiber ({fiber}) > carbs ({carbs})")
                if sugar is not None and _is_num(sugar) and float(sugar) > float(carbs) + 1e-6:
                    errors.append(f"{prefix} sugar ({sugar}) > carbs ({carbs})")

                # Warning: energy consistency (Atwater 4/4/9/7)
                if _is_int(kcal):
                    atwater = 4.0 * float(protein) + 4.0 * float(carbs) + 9.0 * float(fat) + 7.0 * alc_v
                    diff = abs(atwater - kcal)
                    pct = (diff / kcal) if kcal > 0 else (1.0 if diff > 0 else 0.0)
                    if diff > 15.0 and pct > 0.15:
                        warnings.append(
                            f"[energy] {key} ({name}): reported {kcal} kcal vs 4P+4C+9F+7A={atwater:.1f} kcal "
                            f"(diff={diff:.1f}, {pct * 100:.1f}%)"
                        )

                # Warning: sugar-free / zero-sugar naming claim vs actual sugar > 0.5 g/100g
                if sugar is not None and _is_num(sugar) and float(sugar) > 0.5:
                    claim_texts = [t for t in ([name] + (aliases if isinstance(aliases, list) else [])) if isinstance(t, str)]
                    sugar_free_hits = [t for t in claim_texts if ("无糖" in t or "零糖" in t)]
                    if sugar_free_hits:
                        warnings.append(
                            f"[sugar-claim] {key} ({name}): sugar={sugar}g/100g (>0.5) with claim {sugar_free_hits}"
                        )

        # units
        units = item.get("units")
        if not isinstance(units, list) or not (1 <= len(units) <= 3):
            errors.append(f"{prefix} units must have 1..3 entries")
        else:
            for u in units:
                if not isinstance(u, dict):
                    errors.append(f"{prefix} unit entry is not an object")
                    continue
                lbl = u.get("label")
                g = u.get("grams")
                if not isinstance(lbl, str) or not lbl.strip():
                    errors.append(f"{prefix} unit label must be non-empty string")
                elif lbl.replace(" ", "").lower() in ("100g", "100ml"):
                    errors.append(f"{prefix} unit should not be '{lbl}' (App already supports grams)")
                if not _is_int(g) or g <= 0:
                    errors.append(f"{prefix} unit grams must be positive integer, got {g!r}")
                elif isinstance(lbl, str):
                    # Portion sanity warnings (§7)
                    if "碗" in lbl and g > 700:
                        warnings.append(f"[portion] {key} ({name}): '{lbl}' = {g}g > 700g")
                    if category == "fruit" and "个" in lbl and g > 500:
                        warnings.append(f"[portion] {key} ({name}): fruit '{lbl}' = {g}g > 500g")
                    if "杯" in lbl and g > 800:
                        warnings.append(f"[portion] {key} ({name}): '{lbl}' = {g}ml/g > 800")
                    if "片" in lbl and g > 150:
                        warnings.append(f"[portion] {key} ({name}): '{lbl}' = {g}g > 150g")

            # Unit semantic consistency: disallow mixing broth-included and drained/net-meat units on the same per100
            unit_labels = [u.get("label", "") for u in units if isinstance(u, dict) and isinstance(u.get("label"), str)]
            has_broth_unit = any(("含汤" in lbl or "连汤" in lbl) for lbl in unit_labels)
            has_net_unit = any(("净肉" in lbl or "不含汤" in lbl or "纯肉" in lbl) for lbl in unit_labels)
            if has_broth_unit and has_net_unit:
                errors.append(
                    f"{prefix} conflicting unit semantics (mixing broth-included and drained/net-meat units on one per100): {unit_labels}"
                )

        # image naming & first-owner tracking
        img_name = item.get("image")
        if not isinstance(img_name, str) or not img_name.endswith(".webp"):
            errors.append(f"{prefix} image must be a '<key>.webp' filename, got {img_name!r}")
        elif img_name not in first_image_owner:
            first_image_owner[img_name] = str(key)
            if img_name != f"{key}.webp":
                errors.append(
                    f"{prefix} first occurrence of image '{img_name}' must be named '{key}.webp'"
                )

        # English localization (en) validation (§4 of docs/handoff/food-library-en.md)
        en = item.get("en")
        if not isinstance(en, dict):
            errors.append(f"{prefix} missing or invalid 'en' object")
        else:
            en_name = en.get("name")
            if not isinstance(en_name, str) or not en_name.strip():
                errors.append(f"{prefix} en.name must be non-empty string")
            else:
                if EN_FORBIDDEN_CHAR_RE.search(en_name):
                    errors.append(f"{prefix} en.name contains Chinese/fullwidth char: '{en_name}'")
                en_name_low = en_name.strip().lower()
                if en_name_low in seen_en_names:
                    errors.append(
                        f"{prefix} duplicate en.name '{en_name}' (already used by '{seen_en_names[en_name_low]}')"
                    )
                else:
                    seen_en_names[en_name_low] = str(key)

            en_aliases = en.get("aliases")
            if (
                not isinstance(en_aliases, list)
                or len(en_aliases) > 4
                or not all(isinstance(a, str) and a.strip() for a in en_aliases)
            ):
                errors.append(f"{prefix} en.aliases must be a list of 0..4 non-empty strings")
            else:
                for ea in en_aliases:
                    if EN_FORBIDDEN_CHAR_RE.search(ea):
                        errors.append(f"{prefix} en.alias contains Chinese/fullwidth char: '{ea}'")
                    ea_low = ea.strip().lower()
                    if ea_low in en_alias_owner:
                        errors.append(
                            f"{prefix} duplicate en.alias '{ea}' (already used by '{en_alias_owner[ea_low]}')"
                        )
                    else:
                        en_alias_owner[ea_low] = str(key)

            en_units = en.get("units")
            if (
                not isinstance(en_units, list)
                or not all(isinstance(u, str) and u.strip() for u in en_units)
            ):
                errors.append(f"{prefix} en.units must be a list of non-empty strings")
            else:
                if isinstance(units, list) and len(en_units) != len(units):
                    errors.append(
                        f"{prefix} en.units length ({len(en_units)}) != units length ({len(units)})"
                    )
                for eu in en_units:
                    if EN_FORBIDDEN_CHAR_RE.search(eu):
                        errors.append(f"{prefix} en.unit contains Chinese/fullwidth char: '{eu}'")
                if en_units:
                    m_u = EN_SINGLE_UNIT_RE.match(en_units[0])
                    if m_u and m_u.group(1).lower() in EN_AWKWARD_PLURAL_WORDS:
                        errors.append(
                            f"{prefix} en.units[0] '{en_units[0]}' triggers awkward plural in FoodDialogs.englishPlural()"
                        )

            en_note = en.get("note")
            if (note is None) != (en_note is None):
                errors.append(
                    f"{prefix} en.note nullability mismatch with Chinese note (zh={note is not None}, en={en_note is not None})"
                )
            elif en_note is not None:
                if not isinstance(en_note, str) or not en_note.strip():
                    errors.append(f"{prefix} en.note must be non-empty string when Chinese note is non-null")
                else:
                    if EN_FORBIDDEN_CHAR_RE.search(en_note):
                        errors.append(f"{prefix} en.note contains Chinese/fullwidth char: '{en_note}'")
                    if len(en_note) > 100:
                        errors.append(f"{prefix} en.note exceeds 100 chars ({len(en_note)}): '{en_note}'")

    # Global alias vs name disjointness check (Chinese + English)
    for alias, owner in alias_owner.items():
        if alias in seen_names:
            errors.append(f"[{owner}] alias '{alias}' collides with another food's name")
    for ea_low, owner in en_alias_owner.items():
        if ea_low in seen_en_names:
            errors.append(
                f"[{owner}] en.alias '{ea_low}' collides with en.name of '{seen_en_names[ea_low]}'"
            )

    # Previous v2 baseline invariance check (§4: Chinese fields, nutrition, image, key must be unchanged)
    baseline_doc, baseline_src = load_v2_baseline(baseline_path)
    v2_checked = False
    if baseline_doc is None:
        warnings.append("[v2-baseline] No v2 baseline foods.json found; skipped v2 invariance diff check")
    else:
        v2_checked = True
        v2_foods = baseline_doc.get("foods", [])
        if len(v2_foods) != len(foods):
            errors.append(f"[v2-diff] item count changed: v2={len(v2_foods)} vs current={len(foods)}")
        else:
            for idx, (old_it, new_it) in enumerate(zip(v2_foods, foods)):
                if old_it.get("key") != new_it.get("key"):
                    errors.append(
                        f"[v2-diff] key/order changed at index {idx}: v2={old_it.get('key')} vs current={new_it.get('key')}"
                    )
                    continue
                for fld in V2_INVARIANT_FIELDS:
                    if old_it.get(fld) != new_it.get(fld):
                        errors.append(
                            f"[v2-diff] [{new_it.get('key')}] field '{fld}' changed vs v2: "
                            f"old={old_it.get(fld)!r} != new={new_it.get(fld)!r}"
                        )

    # Check app resource copy matches food-lib/foods.json
    if not data_only:
        if not APP_FOODS_PATH.exists():
            errors.append(f"[app-copy] missing app foods.json at {APP_FOODS_PATH}")
        else:
            try:
                app_doc = json.loads(APP_FOODS_PATH.read_text(encoding="utf-8"))
                if app_doc != foods_doc:
                    errors.append(f"[app-copy] {APP_FOODS_PATH} does not match food-lib/foods.json")
            except Exception as e:
                errors.append(f"[app-copy] failed to parse {APP_FOODS_PATH}: {e}")

    # 64 existing keys presence check
    missing_64 = [k for k in EXISTING_64_KEYS if k not in seen_keys]
    if missing_64 and not sample_mode:
        errors.append(f"Missing {len(missing_64)} required existing BuiltinFoods keys: {', '.join(missing_64)}")

    # Image file & metadata & credits validation
    referenced_images = set(first_image_owner.keys())
    total_img_bytes = 0
    if not data_only:
        for img_name in sorted(referenced_images):
            img_path = IMAGES_DIR / img_name
            if not img_path.exists():
                errors.append(f"[image] missing file: images/{img_name}")
            else:
                raw_bytes = img_path.read_bytes()
                size_b = len(raw_bytes)
                total_img_bytes += size_b
                if size_b > MAX_IMAGE_BYTES:
                    errors.append(f"[image] {img_name} is {size_b / 1024:.1f} KB > 40 KB limit")
                try:
                    chunks = inspect_webp_chunks(raw_bytes)
                    meta_chunks = [c for c in chunks if c in ("EXIF", "XMP ", "ICCP")]
                    if meta_chunks:
                        errors.append(f"[image] {img_name} still contains metadata chunk(s): {meta_chunks}")
                    with Image.open(img_path) as im:
                        if im.format != "WEBP":
                            errors.append(f"[image] {img_name} format is {im.format}, expected WEBP")
                        if im.size != (320, 320):
                            errors.append(f"[image] {img_name} dimensions {im.size}, expected (320, 320)")
                        if im.mode != "RGB":
                            errors.append(f"[image] {img_name} color mode {im.mode}, expected RGB (sRGB)")
                        for bad_key in ("exif", "icc_profile", "xmp"):
                            if bad_key in im.info:
                                errors.append(f"[image] {img_name} Pillow info contains {bad_key}")
                except Exception as e:
                    errors.append(f"[image] {img_name} failed inspection: {e}")

            # credits.json validation
            credit = credits_doc.get(img_name)
            if not isinstance(credit, dict):
                errors.append(f"[credits] missing entry for '{img_name}' in credits.json")
            else:
                origin = credit.get("origin")
                if origin == "photo":
                    for req in ("source_url", "author", "license", "license_url", "changes"):
                        if not isinstance(credit.get(req), str) or not credit[req].strip():
                            errors.append(f"[credits] {img_name} (photo) missing '{req}'")
                    lic = credit.get("license", "")
                    if lic not in ALLOWED_PHOTO_LICENSES:
                        errors.append(f"[credits] {img_name} disallowed photo license: '{lic}'")
                elif origin == "generated":
                    for req in ("generator", "prompt", "terms_url"):
                        if not isinstance(credit.get(req), str) or not credit[req].strip():
                            errors.append(f"[credits] {img_name} (generated) missing '{req}'")
                else:
                    errors.append(f"[credits] {img_name} invalid origin '{origin}'")

        if total_img_bytes > MAX_TOTAL_IMAGE_BYTES:
            errors.append(
                f"[image] total images size {total_img_bytes / (1024 * 1024):.2f} MB > 20 MB limit"
            )

        # Check orphan images in images/
        if IMAGES_DIR.exists():
            for p in sorted(IMAGES_DIR.iterdir()):
                if p.is_file() and p.name not in referenced_images:
                    errors.append(f"[image] unreferenced file in images/: {p.name}")

    # sources.json + recipe independent recomputation
    conn = get_connection()
    usda_cache: dict[int, dict[str, Any]] = {}

    def lookup_fdc(fdc_id: int) -> dict[str, Any]:
        if fdc_id not in usda_cache:
            usda_cache[fdc_id] = get_by_fdc_id(conn, fdc_id)
        return usda_cache[fdc_id]

    for key, item in foods_by_key.items():
        src = sources_doc.get(key)
        if not isinstance(src, dict):
            errors.append(f"[sources] missing record for '{key}' in sources.json")
            continue

        quality = src.get("quality")
        method = src.get("method")
        if quality not in ("measured", "calculated", "estimated"):
            errors.append(f"[sources] {key} invalid quality '{quality}'")
        else:
            quality_counts[quality] += 1
            if quality == "estimated":
                warnings.append(f"[estimated] {key} ({item['name']}): {src.get('notes', '')}")

        if method not in ("usda", "recipe", "label", "estimate"):
            errors.append(f"[sources] {key} invalid method '{method}'")

        if method == "usda":
            refs = src.get("refs")
            if not isinstance(refs, list) or not refs:
                errors.append(f"[sources] {key} (usda) missing refs list")
            else:
                for r in refs:
                    if not _is_int(r.get("fdc_id")):
                        errors.append(f"[sources] {key} invalid fdc_id in refs")
                    else:
                        try:
                            lookup_fdc(int(r["fdc_id"]))
                        except KeyError as e:
                            errors.append(f"[sources] {key}: {e}")
        elif method == "estimate":
            if not isinstance(src.get("notes"), str) or not src["notes"].strip():
                errors.append(f"[sources] {key} (estimate) must document basis in notes")
        elif method == "recipe":
            recipe = src.get("recipe")
            if not isinstance(recipe, dict) or not recipe.get("ingredients"):
                errors.append(f"[sources] {key} (recipe) missing recipe.ingredients")
            else:
                try:
                    is_alcoholic = item["per100"].get("alcohol") is not None
                    recomputed = compute_recipe_per100(
                        recipe=recipe,
                        lookup_ref=lambda ref_key: foods_by_key[ref_key]["per100"],
                        lookup_fdc=lookup_fdc,
                        is_alcoholic=is_alcoholic,
                    )
                    if recomputed != item["per100"]:
                        errors.append(
                            f"[recipe-mismatch] {key} ({item['name']}): "
                            f"foods.json={item['per100']} != recomputed={recomputed}"
                        )
                except Exception as e:
                    errors.append(f"[recipe-error] {key}: {e}")

    conn.close()

    stats = {
        "mode": "sample" if sample_mode else "full",
        "version": foods_doc.get("version"),
        "total_foods": len(foods),
        "en_covered": len(seen_en_names),
        "v2_baseline_checked": v2_checked,
        "v2_baseline_source": baseline_src,
        "unique_images": len(referenced_images),
        "shared_image_entries": len(foods) - len(referenced_images),
        "total_image_bytes": total_img_bytes,
        "existing_64_present": len(EXISTING_64_KEYS) - len(missing_64),
        "category_counts": cat_counts,
        "quality_counts": quality_counts,
        "error_count": len(errors),
        "warning_count": len(warnings),
    }
    return errors, warnings, stats


def format_report(errors: list[str], warnings: list[str], stats: dict[str, Any]) -> str:
    lines = [
        "=== Kilo Food Library Validation Report ===",
        f"Mode: {stats.get('mode', 'unknown')} | Schema version: {stats.get('version')}",
        f"Foods: {stats.get('total_foods', 0)} | English covered: {stats.get('en_covered', 0)} / {stats.get('total_foods', 0)} | "
        f"v2 invariance check: {'PASS (' + str(stats.get('v2_baseline_source')) + ')' if stats.get('v2_baseline_checked') else 'SKIPPED'}",
        f"Unique images: {stats.get('unique_images', 0)} "
        f"(shared: {stats.get('shared_image_entries', 0)})",
        f"Images total size: {stats.get('total_image_bytes', 0) / 1024:.1f} KB "
        f"({stats.get('total_image_bytes', 0) / (1024 * 1024):.2f} MB / 20.00 MB limit)",
        f"Existing 64 keys present: {stats.get('existing_64_present', 0)} / 64",
        f"Quality breakdown: {stats.get('quality_counts', {})}",
        f"Category counts: {stats.get('category_counts', {})}",
        f"Errors: {len(errors)} | Warnings: {len(warnings)}",
        "",
    ]
    if errors:
        lines.append("--- ERRORS ---")
        for e in errors:
            lines.append(f"  ERROR: {e}")
        lines.append("")
    if warnings:
        lines.append("--- WARNINGS ---")
        for w in warnings:
            lines.append(f"  WARN:  {w}")
        lines.append("")
    if not errors:
        lines.append("RESULT: PASS (0 errors)")
    else:
        lines.append(f"RESULT: FAIL ({len(errors)} error(s))")
    return "\n".join(lines) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description="Validate Kilo food library deliverables")
    parser.add_argument(
        "--sample",
        action="store_true",
        help="Sample stage mode: relaxes only the all-64-existing-keys check",
    )
    parser.add_argument(
        "--data-only",
        action="store_true",
        help="Validate data, aliases, pinyin, macros, and recipe recomputation before images are generated",
    )
    parser.add_argument("--no-write-report", action="store_true")
    parser.add_argument(
        "--baseline",
        type=pathlib.Path,
        default=None,
        help="Path to previous v2 foods.json for invariance checking (default: raw/foods_v2_baseline.json or git HEAD)",
    )
    args = parser.parse_args()

    errors, warnings, stats = validate(
        sample_mode=args.sample,
        data_only=args.data_only,
        baseline_path=args.baseline,
    )
    report = format_report(errors, warnings, stats)
    print(report, end="")
    if not args.no_write_report:
        REPORT_PATH.write_text(report, encoding="utf-8")
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
