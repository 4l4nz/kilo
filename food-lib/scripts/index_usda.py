#!/usr/bin/env python3
"""Index USDA FoodData Central JSON datasets into a local SQLite cache for fast lookup.

Reads raw JSON files from food-lib/raw/usda/ (never executes any code from them)
and builds food-lib/raw/usda/usda_index.sqlite.
"""

from __future__ import annotations

import json
import pathlib
import sqlite3
import sys
from typing import Any

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
USDA_DIR = ROOT_DIR / "raw" / "usda"
DB_PATH = USDA_DIR / "usda_index.sqlite"

DATASETS = [
    ("foundation", "FoodData_Central_foundation_food_json_2026-10-29.json", "FoundationFoods"),
    ("sr_legacy", "FoodData_Central_sr_legacy_food_json_2018-04.json", "SRLegacyFoods"),
    ("survey", "surveyDownload.json", "SurveyFoods"),
]


def extract_nutrients(food_item: dict[str, Any]) -> dict[str, float | None]:
    by_num: dict[str, float] = {}
    for fn in food_item.get("foodNutrients", []):
        amount = fn.get("amount")
        if amount is None:
            continue
        nutrient = fn.get("nutrient") or {}
        num = str(nutrient.get("number", "")).strip()
        if num:
            by_num[num] = float(amount)

    # Energy (kcal): prefer 208, then Atwater Specific (958), Atwater General (957), then kJ (268)/4.184
    kcal = by_num.get("208")
    if kcal is None:
        kcal = by_num.get("958")
    if kcal is None:
        kcal = by_num.get("957")
    if kcal is None and "268" in by_num:
        kcal = by_num["268"] / 4.184

    protein = by_num.get("203")
    fat = by_num.get("204")
    if fat is None:
        fat = by_num.get("298")  # Total fat (NLEA) fallback in some Foundation entries

    carbs = by_num.get("205")
    if carbs is None:
        carbs = by_num.get("205.2")

    fiber = by_num.get("291")
    if fiber is None:
        fiber = by_num.get("293")

    sugar = by_num.get("269")
    if sugar is None:
        sugar = by_num.get("269.3")

    sodium = by_num.get("307")
    alcohol = by_num.get("221")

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


def build_index(force: bool = False) -> pathlib.Path:
    if DB_PATH.exists() and not force:
        return DB_PATH

    if DB_PATH.exists():
        DB_PATH.unlink()

    conn = sqlite3.connect(DB_PATH)
    cur = conn.cursor()
    cur.execute(
        """
        CREATE TABLE usda_foods (
            fdc_id INTEGER PRIMARY KEY,
            dataset TEXT NOT NULL,
            description TEXT NOT NULL,
            category TEXT,
            kcal REAL,
            protein REAL,
            carbs REAL,
            fat REAL,
            fiber REAL,
            sugar REAL,
            sodium REAL,
            alcohol REAL
        )
        """
    )
    cur.execute("CREATE INDEX idx_usda_desc ON usda_foods(description)")

    total = 0
    for dataset_name, filename, top_key in DATASETS:
        filepath = USDA_DIR / filename
        if not filepath.exists():
            raise FileNotFoundError(
                f"Missing USDA dataset {filepath}. See README.md for download instructions."
            )
        with filepath.open("r", encoding="utf-8") as f:
            payload = json.load(f)
        items = payload[top_key]
        rows = []
        for item in items:
            fdc_id = int(item["fdcId"])
            desc = str(item.get("description", "")).strip()
            cat_obj = item.get("foodCategory") or item.get("wweiaFoodCategory") or {}
            cat = cat_obj.get("description") or cat_obj.get("wweiaFoodCategoryDescription") or ""
            nuts = extract_nutrients(item)
            rows.append(
                (
                    fdc_id,
                    dataset_name,
                    desc,
                    cat,
                    nuts["kcal"],
                    nuts["protein"],
                    nuts["carbs"],
                    nuts["fat"],
                    nuts["fiber"],
                    nuts["sugar"],
                    nuts["sodium"],
                    nuts["alcohol"],
                )
            )
        cur.executemany(
            """
            INSERT OR REPLACE INTO usda_foods
            (fdc_id, dataset, description, category, kcal, protein, carbs, fat, fiber, sugar, sodium, alcohol)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            rows,
        )
        total += len(rows)
        print(f"Indexed {len(rows):5d} items from {dataset_name} ({filename})")

    conn.commit()
    conn.close()
    print(f"Total indexed: {total} -> {DB_PATH}")
    return DB_PATH


def get_connection() -> sqlite3.Connection:
    if not DB_PATH.exists():
        build_index()
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn


def get_by_fdc_id(conn: sqlite3.Connection, fdc_id: int) -> dict[str, Any]:
    row = conn.execute("SELECT * FROM usda_foods WHERE fdc_id = ?", (fdc_id,)).fetchone()
    if row is None:
        raise KeyError(f"USDA fdc_id {fdc_id} not found in local index")
    return dict(row)


def search_usda(terms: list[str], limit: int = 15, dataset: str | None = None) -> None:
    conn = get_connection()
    clauses = ["LOWER(description) LIKE ?" for _ in terms]
    params: list[Any] = [f"%{t.lower()}%" for t in terms]
    if dataset:
        clauses.append("dataset = ?")
        params.append(dataset)
    sql = (
        "SELECT fdc_id, dataset, description, kcal, protein, carbs, fat, fiber, sugar, sodium, alcohol "
        f"FROM usda_foods WHERE {' AND '.join(clauses)} "
        "ORDER BY CASE dataset WHEN 'sr_legacy' THEN 1 WHEN 'foundation' THEN 2 ELSE 3 END, LENGTH(description) ASC "
        f"LIMIT {limit}"
    )
    for r in conn.execute(sql, params):
        print(
            f"{r['fdc_id']:7d} [{r['dataset']:10s}] "
            f"kcal={r['kcal']} P={r['protein']} C={r['carbs']} F={r['fat']} "
            f"fib={r['fiber']} sug={r['sugar']} Na={r['sodium']} alc={r['alcohol']} | {r['description']}"
        )
    conn.close()


def main() -> None:
    if len(sys.argv) < 2 or sys.argv[1] == "build":
        build_index(force="--force" in sys.argv)
    elif sys.argv[1] == "search":
        dataset = None
        args = []
        i = 2
        while i < len(sys.argv):
            if sys.argv[i] == "--dataset" and i + 1 < len(sys.argv):
                dataset = sys.argv[i + 1]
                i += 2
            else:
                args.append(sys.argv[i])
                i += 1
        search_usda(args, dataset=dataset)
    elif sys.argv[1] == "get":
        conn = get_connection()
        for arg in sys.argv[2:]:
            print(json.dumps(get_by_fdc_id(conn, int(arg)), ensure_ascii=False))
        conn.close()
    else:
        print("Usage: index_usda.py [build [--force] | search <terms...> | get <fdc_id...>]")
        sys.exit(1)


if __name__ == "__main__":
    main()
