#!/usr/bin/env python3
"""Build food-lib/foods.json and food-lib/sources.json deterministically from categories + USDA raw data.

Reads either modular food-lib/data/categories/*.json (default when directory exists)
or a single --catalog JSON file.
"""

from __future__ import annotations

import argparse
import datetime as dt
import json
import pathlib
from typing import Any, Callable

from index_usda import get_by_fdc_id, get_connection
from pinyin_util import load_pinyin_table, name_to_pinyin

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
CATEGORIES_DIR = ROOT_DIR / "data" / "categories"
CATALOG_PATH = ROOT_DIR / "data" / "catalog.json"
FOODS_OUT_PATH = ROOT_DIR / "foods.json"
SOURCES_OUT_PATH = ROOT_DIR / "sources.json"
APP_FOODS_PATH = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "foods.json"

CATEGORIES = [
    "staple",
    "pastry",
    "meat",
    "seafood",
    "egg_dairy",
    "soy",
    "vegetable",
    "fruit",
    "nut",
    "dish",
    "soup",
    "takeout",
    "snack",
    "drink",
    "condiment",
    "supplement",
]
CATEGORY_RANK = {cat: idx for idx, cat in enumerate(CATEGORIES)}


def load_catalog_items(catalog_path: pathlib.Path | None = None) -> tuple[list[dict[str, Any]], str]:
    """Load items from data/categories/*.json (preferred) or a single catalog file."""
    if catalog_path is not None:
        doc = json.loads(catalog_path.read_text(encoding="utf-8"))
        return doc["items"], doc.get("generated") or dt.date.today().isoformat()

    if CATEGORIES_DIR.exists() and any(CATEGORIES_DIR.glob("*.json")):
        items: list[dict[str, Any]] = []
        for cat in CATEGORIES:
            cat_file = CATEGORIES_DIR / f"{cat}.json"
            if cat_file.exists():
                doc = json.loads(cat_file.read_text(encoding="utf-8"))
                cat_items = doc["items"] if isinstance(doc, dict) else doc
                for it in cat_items:
                    if "category" not in it:
                        it["category"] = cat
                    items.append(it)
        return items, "2026-11-26"

    doc = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))
    return doc["items"], doc.get("generated") or dt.date.today().isoformat()


def _norm_float(val: float | None, decimals: int = 1) -> float | None:
    if val is None:
        return None
    v = round(max(0.0, float(val)), decimals)
    return 0.0 if v == 0.0 else v


def _norm_int(val: float | None) -> int | None:
    if val is None:
        return None
    return int(round(max(0.0, float(val))))


def usda_row_to_per100(row: dict[str, Any], is_alcoholic: bool = False) -> dict[str, Any]:
    """Normalize a USDA row into Kilo per100 dict."""
    kcal = _norm_int(row["kcal"])
    protein = _norm_float(row["protein"], 1)
    carbs = _norm_float(row["carbs"], 1)
    fat = _norm_float(row["fat"], 1)
    if None in (kcal, protein, carbs, fat):
        raise ValueError(f"USDA fdc_id={row['fdc_id']} missing required macro(s): {row}")

    fiber = _norm_float(row["fiber"], 1)
    sugar = _norm_float(row["sugar"], 1)
    sodium = _norm_int(row["sodium"])
    alcohol = _norm_float(row["alcohol"], 1) if is_alcoholic else None

    if fiber is not None and fiber > carbs:
        fiber = carbs
    if sugar is not None and sugar > carbs:
        sugar = carbs

    return {
        "kcal": kcal,
        "protein": protein,
        "carbs": carbs,
        "fat": fat,
        "fiber": fiber,
        "sugar": sugar,
        "sodium": sodium,
        "alcohol": alcohol,
    }


def compute_recipe_per100(
    recipe: dict[str, Any],
    lookup_ref: Callable[[str], dict[str, Any]],
    lookup_fdc: Callable[[int], dict[str, Any]],
    is_alcoholic: bool = False,
) -> dict[str, Any]:
    """Deterministically compute per100 nutrition for a recipe entry.

    Shared by both build.py and validate.py so recomputation is guaranteed identical.
    """
    ingredients = recipe["ingredients"]
    cooked_yield = float(recipe["cooked_yield"])
    if cooked_yield <= 0:
        raise ValueError(f"cooked_yield must be > 0, got {cooked_yield}")

    raw_total_grams = sum(float(ing["grams"]) for ing in ingredients)
    cooked_grams = raw_total_grams * cooked_yield
    if cooked_grams <= 0:
        raise ValueError("Total cooked grams must be > 0")

    totals = {
        "kcal": 0.0,
        "protein": 0.0,
        "carbs": 0.0,
        "fat": 0.0,
        "fiber": 0.0,
        "sugar": 0.0,
        "sodium": 0.0,
        "alcohol": 0.0,
    }
    fiber_missing_significant = False
    sugar_missing_significant = False
    sodium_missing_significant = False

    for ing in ingredients:
        grams = float(ing["grams"])
        if grams <= 0:
            raise ValueError(f"Ingredient grams must be > 0: {ing}")
        if "ref" in ing:
            nut = lookup_ref(ing["ref"])
        elif "fdc_id" in ing:
            row = lookup_fdc(int(ing["fdc_id"]))
            nut = {
                "kcal": max(0.0, float(row["kcal"])),
                "protein": max(0.0, float(row["protein"])),
                "carbs": max(0.0, float(row["carbs"])),
                "fat": max(0.0, float(row["fat"])),
                "fiber": None if row["fiber"] is None else max(0.0, float(row["fiber"])),
                "sugar": None if row["sugar"] is None else max(0.0, float(row["sugar"])),
                "sodium": None if row["sodium"] is None else max(0.0, float(row["sodium"])),
                "alcohol": None if row["alcohol"] is None else max(0.0, float(row["alcohol"])),
            }
        else:
            raise ValueError(f"Ingredient must specify 'ref' or 'fdc_id': {ing}")

        factor = grams / 100.0
        totals["kcal"] += nut["kcal"] * factor
        totals["protein"] += nut["protein"] * factor
        totals["carbs"] += nut["carbs"] * factor
        totals["fat"] += nut["fat"] * factor

        ing_carbs = nut["carbs"] * factor
        if nut.get("fiber") is None:
            if ing_carbs > 0.5:
                fiber_missing_significant = True
        else:
            totals["fiber"] += nut["fiber"] * factor

        if nut.get("sugar") is None:
            if ing_carbs > 0.5:
                sugar_missing_significant = True
        else:
            totals["sugar"] += nut["sugar"] * factor

        if nut.get("sodium") is None:
            if grams / raw_total_grams > 0.05:
                sodium_missing_significant = True
        else:
            totals["sodium"] += nut["sodium"] * factor

        if is_alcoholic and nut.get("alcohol") is not None:
            totals["alcohol"] += nut["alcohol"] * factor

    scale = 100.0 / cooked_grams
    kcal = _norm_int(totals["kcal"] * scale)
    protein = _norm_float(totals["protein"] * scale, 1)
    carbs = _norm_float(totals["carbs"] * scale, 1)
    fat = _norm_float(totals["fat"] * scale, 1)
    fiber = None if fiber_missing_significant else _norm_float(totals["fiber"] * scale, 1)
    sugar = None if sugar_missing_significant else _norm_float(totals["sugar"] * scale, 1)
    sodium = None if sodium_missing_significant else _norm_int(totals["sodium"] * scale)
    alcohol = _norm_float(totals["alcohol"] * scale, 1) if is_alcoholic else None

    if fiber is not None and carbs is not None and fiber > carbs:
        fiber = carbs
    if sugar is not None and carbs is not None and sugar > carbs:
        sugar = carbs

    return {
        "kcal": kcal,
        "protein": protein,
        "carbs": carbs,
        "fat": fat,
        "fiber": fiber,
        "sugar": sugar,
        "sodium": sodium,
        "alcohol": alcohol,
    }


def build_all(
    catalog_path: pathlib.Path | None = None,
    generated_date: str | None = None,
) -> tuple[dict[str, Any], dict[str, Any]]:
    raw_items, default_date = load_catalog_items(catalog_path)

    entries_by_key: dict[str, dict[str, Any]] = {}
    for entry in raw_items:
        key = entry["key"]
        if key in entries_by_key:
            raise ValueError(f"Duplicate key in catalog: {key}")
        entries_by_key[key] = entry

    conn = get_connection()
    pinyin_table = load_pinyin_table()
    usda_cache: dict[int, dict[str, Any]] = {}

    def lookup_fdc(fdc_id: int) -> dict[str, Any]:
        if fdc_id not in usda_cache:
            usda_cache[fdc_id] = get_by_fdc_id(conn, fdc_id)
        return usda_cache[fdc_id]

    resolved_per100: dict[str, dict[str, Any]] = {}
    sources_out: dict[str, dict[str, Any]] = {}
    visiting: set[str] = set()

    def resolve_per100(key: str) -> dict[str, Any]:
        if key in resolved_per100:
            return resolved_per100[key]
        if key in visiting:
            raise ValueError(f"Circular recipe dependency involving '{key}'")
        if key not in entries_by_key:
            raise KeyError(f"Referenced food key '{key}' does not exist in catalog")

        visiting.add(key)
        entry = entries_by_key[key]
        src = entry["source"]
        method = src["method"]
        is_alcoholic = bool(entry.get("alcoholic", False))

        if method == "usda":
            fdc_id = int(src["fdc_id"])
            row = lookup_fdc(fdc_id)
            per100 = usda_row_to_per100(row, is_alcoholic=is_alcoholic)
            sources_out[key] = {
                "quality": src.get("quality", "measured"),
                "method": "usda",
                "refs": [{"fdc_id": fdc_id, "description": row["description"]}],
                "notes": src.get("notes", ""),
            }
        elif method == "recipe":
            recipe = src["recipe"]
            per100 = compute_recipe_per100(
                recipe=recipe,
                lookup_ref=resolve_per100,
                lookup_fdc=lookup_fdc,
                is_alcoholic=is_alcoholic,
            )
            sources_out[key] = {
                "quality": src.get("quality", "calculated"),
                "method": "recipe",
                "recipe": recipe,
                "notes": src.get("notes", ""),
            }
        elif method == "label":
            raw_p = src["per100"]
            per100 = {
                "kcal": _norm_int(raw_p["kcal"]),
                "protein": _norm_float(raw_p["protein"], 1),
                "carbs": _norm_float(raw_p["carbs"], 1),
                "fat": _norm_float(raw_p["fat"], 1),
                "fiber": _norm_float(raw_p.get("fiber"), 1),
                "sugar": _norm_float(raw_p.get("sugar"), 1),
                "sodium": _norm_int(raw_p.get("sodium")),
                "alcohol": _norm_float(raw_p.get("alcohol"), 1) if is_alcoholic else None,
            }
            sources_out[key] = {
                "quality": src.get("quality", "measured"),
                "method": "label",
                "notes": src["notes"],
            }
        elif method == "estimate":
            raw_p = src["per100"]
            per100 = {
                "kcal": _norm_int(raw_p["kcal"]),
                "protein": _norm_float(raw_p["protein"], 1),
                "carbs": _norm_float(raw_p["carbs"], 1),
                "fat": _norm_float(raw_p["fat"], 1),
                "fiber": _norm_float(raw_p.get("fiber"), 1),
                "sugar": _norm_float(raw_p.get("sugar"), 1),
                "sodium": _norm_int(raw_p.get("sodium")),
                "alcohol": _norm_float(raw_p.get("alcohol"), 1) if is_alcoholic else None,
            }
            sources_out[key] = {
                "quality": "estimated",
                "method": "estimate",
                "notes": src["notes"],
            }
        else:
            raise ValueError(f"Unsupported source method '{method}' for '{key}'")

        visiting.remove(key)
        resolved_per100[key] = per100
        return per100

    foods_list: list[dict[str, Any]] = []
    for entry in raw_items:
        key = entry["key"]
        per100 = resolve_per100(key)
        pinyin, initials, _ = name_to_pinyin(entry["name"], pinyin_table)
        en = entry.get("en")
        if not isinstance(en, dict):
            raise ValueError(f"Missing required 'en' object for '{key}'")
        foods_list.append(
            {
                "key": key,
                "name": entry["name"],
                "aliases": entry.get("aliases", []),
                "pinyin": pinyin,
                "initials": initials,
                "category": entry["category"],
                "liquid": bool(entry.get("liquid", False)),
                "per100": per100,
                "units": entry["units"],
                "popularity": int(entry["popularity"]),
                "image": entry.get("image", f"{key}.webp"),
                "note": entry.get("note", None),
                "en": {
                    "name": en["name"],
                    "aliases": en.get("aliases", []),
                    "units": en["units"],
                    "note": en.get("note", None),
                },
            }
        )

    conn.close()

    foods_list.sort(
        key=lambda item: (
            CATEGORY_RANK.get(item["category"], 999),
            -item["popularity"],
            item["key"],
        )
    )

    ordered_sources = {item["key"]: sources_out[item["key"]] for item in foods_list}
    foods_payload = {
        "version": 3,
        "generated": generated_date or default_date,
        "foods": foods_list,
    }
    return foods_payload, ordered_sources


def main() -> None:
    parser = argparse.ArgumentParser(description="Build Kilo foods.json and sources.json")
    parser.add_argument("--catalog", type=pathlib.Path, default=None)
    parser.add_argument("--date", type=str, default=None, help="Override generated date (YYYY-MM-DD)")
    args = parser.parse_args()

    foods_payload, sources_payload = build_all(args.catalog, args.date)

    with FOODS_OUT_PATH.open("w", encoding="utf-8") as f:
        json.dump(foods_payload, f, ensure_ascii=False, indent=2)
        f.write("\n")

    with SOURCES_OUT_PATH.open("w", encoding="utf-8") as f:
        json.dump(sources_payload, f, ensure_ascii=False, indent=2)
        f.write("\n")

    # The app bundles a compact copy; food-lib/foods.json stays the readable one.
    APP_FOODS_PATH.write_text(json.dumps(foods_payload, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")

    print(f"Built {len(foods_payload['foods'])} foods -> {FOODS_OUT_PATH} (+ app copy {APP_FOODS_PATH})")
    print(f"Wrote {len(sources_payload)} source records -> {SOURCES_OUT_PATH}")


if __name__ == "__main__":
    main()
