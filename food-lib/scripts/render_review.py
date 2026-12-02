#!/usr/bin/env python3
"""Render visual review contact sheets into food-lib/review/ (per category + combined overview)."""

from __future__ import annotations

import json
import math
import pathlib
from collections import defaultdict
from PIL import Image, ImageDraw, ImageFont

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
FOODS_PATH = ROOT_DIR / "foods.json"
IMAGES_DIR = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "food_images"  # images live in the app's resources (one copy)
REVIEW_DIR = ROOT_DIR / "review"

CATEGORY_NAMES = {
    "staple": "主食",
    "pastry": "面点早点",
    "meat": "畜禽肉",
    "seafood": "水产",
    "egg_dairy": "蛋奶",
    "soy": "豆制品",
    "vegetable": "蔬菜菌藻",
    "fruit": "水果",
    "nut": "坚果种子",
    "dish": "家常菜",
    "soup": "汤羹",
    "takeout": "快餐盖饭",
    "snack": "零食甜点",
    "drink": "饮品",
    "condiment": "油脂调味",
    "supplement": "健身补剂",
}

FONT_CANDIDATES = [
    "/System/Library/Fonts/Hiragino Sans GB.ttc",
    "/System/Library/Fonts/STHeiti Medium.ttc",
    "/System/Library/Fonts/Supplemental/Songti.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
]


def load_font(size: int) -> ImageFont.FreeTypeFont | ImageFont.ImageFont:
    for path in FONT_CANDIDATES:
        if pathlib.Path(path).exists():
            try:
                return ImageFont.truetype(path, size=size)
            except OSError:
                continue
    return ImageFont.load_default()


def render_sheet(title: str, items: list[dict], out_path: pathlib.Path, cols: int = 5) -> None:
    thumb = 240
    pad = 18
    cell_w = thumb + 20
    text_h = 84
    cell_h = thumb + text_h + 12
    header_h = 64

    rows = max(1, math.ceil(len(items) / cols))
    actual_cols = min(cols, max(1, len(items)))
    width = pad * 2 + actual_cols * cell_w + (actual_cols - 1) * pad
    height = header_h + pad + rows * cell_h + (rows - 1) * pad + pad

    canvas = Image.new("RGB", (width, height), (250, 250, 248))
    draw = ImageDraw.Draw(canvas)

    font_title = load_font(26)
    font_name = load_font(18)
    font_meta = load_font(14)

    draw.text((pad, 18), f"{title} ({len(items)} 条)", fill=(24, 24, 27), font=font_title)
    draw.line([(pad, header_h - 4), (width - pad, header_h - 4)], fill=(224, 224, 220), width=1)

    for idx, item in enumerate(items):
        r = idx // cols
        c = idx % cols
        x0 = pad + c * (cell_w + pad)
        y0 = header_h + pad + r * (cell_h + pad)

        # Card background
        draw.rounded_rectangle(
            [x0, y0, x0 + cell_w, y0 + cell_h],
            radius=10,
            fill=(255, 255, 255),
            outline=(230, 230, 226),
            width=1,
        )

        img_path = IMAGES_DIR / item["image"]
        if img_path.exists():
            with Image.open(img_path) as im:
                pic = im.convert("RGB").resize((thumb, thumb), Image.Resampling.LANCZOS)
            canvas.paste(pic, (x0 + 10, y0 + 10))
        else:
            draw.rectangle([x0 + 10, y0 + 10, x0 + 10 + thumb, y0 + 10 + thumb], fill=(240, 220, 220))
            draw.text((x0 + 60, y0 + 120), "MISSING", fill=(180, 30, 30), font=font_name)

        unit0 = item["units"][0]
        unit_suffix = "ml" if item["liquid"] else "g"
        p = item["per100"]
        shared = " [共用图]" if item["image"] != f"{item['key']}.webp" else ""

        tx = x0 + 12
        ty = y0 + thumb + 16
        draw.text((tx, ty), f"{item['name']}{shared}", fill=(20, 20, 22), font=font_name)
        draw.text(
            (tx, ty + 26),
            f"{p['kcal']} 千卡  P{p['protein']} C{p['carbs']} F{p['fat']}",
            fill=(75, 85, 99),
            font=font_meta,
        )
        draw.text(
            (tx, ty + 48),
            f"{item['key']} · {unit0['label']}({unit0['grams']}{unit_suffix})",
            fill=(113, 113, 122),
            font=font_meta,
        )

    out_path.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(out_path, format="PNG")


def main() -> None:
    with FOODS_PATH.open("r", encoding="utf-8") as f:
        data = json.load(f)

    foods = data["foods"]
    by_cat: dict[str, list[dict]] = defaultdict(list)
    for item in foods:
        by_cat[item["category"]].append(item)

    REVIEW_DIR.mkdir(parents=True, exist_ok=True)
    for old in REVIEW_DIR.glob("*.png"):
        old.unlink()

    for cat, items in by_cat.items():
        cn = CATEGORY_NAMES.get(cat, cat)
        out = REVIEW_DIR / f"{cat}.png"
        render_sheet(f"{cn} ({cat})", items, out, cols=min(5, len(items)))
        print(f"Rendered {out.name:22s} ({len(items)} items)")

    if len(foods) <= 60:
        overview = REVIEW_DIR / "_overview.png"
        render_sheet("Kilo 食物库样本总览", foods, overview, cols=6)
        print(f"Rendered {overview.name:22s} ({len(foods)} items)")


if __name__ == "__main__":
    main()
