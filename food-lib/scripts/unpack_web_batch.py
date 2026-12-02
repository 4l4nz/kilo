#!/usr/bin/env python3
"""Unpack one or more DevTools-downloaded web_batch_XX.json bundles into raw/generated/ + images/*.webp."""

from __future__ import annotations

import argparse
import base64
import json
import pathlib

from process_images import process_one

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
RAW_GEN_DIR = ROOT_DIR / "raw" / "generated"
IMAGES_DIR = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "food_images"  # images live in the app's resources (one copy)
MANIFEST_PATH = ROOT_DIR / "data" / "image_manifest.json"
DEFAULT_UPLOADS_DIR = ROOT_DIR / "raw" / "web_uploads"


def unpack_file(bundle_path: pathlib.Path, trim_pct: float = 0.0) -> int:
    doc = json.loads(bundle_path.read_text(encoding="utf-8"))
    items = doc.get("items", [])
    if MANIFEST_PATH.exists():
        manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    else:
        manifest = {"images": {}}

    RAW_GEN_DIR.mkdir(parents=True, exist_ok=True)
    IMAGES_DIR.mkdir(parents=True, exist_ok=True)

    count = 0
    for entry in items:
        key = entry["key"]
        if key.startswith("extra_"):
            print(f"  SKIP {key} (extra unmapped image)")
            continue
        data_url: str = entry["dataUrl"]
        header, b64 = data_url.split(",", 1)
        ext = ".png" if "png" in header else ".jpg"
        raw_bytes = base64.b64decode(b64)
        raw_path = RAW_GEN_DIR / f"{key}{ext}"
        raw_path.write_bytes(raw_bytes)
        size_b, q = process_one(raw_path, IMAGES_DIR / f"{key}.webp", trim_pct=trim_pct)
        manifest.setdefault("images", {})[key] = {
            "generator": "Google AI Studio (models/gemini-nano-banana-2.1)",
            "terms_url": "https://ai.google.dev/gemini-api/terms",
        }
        print(f"  {key:30s} -> {size_b / 1024:5.1f} KB (q={q})")
        count += 1

    MANIFEST_PATH.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return count


def main() -> None:
    parser = argparse.ArgumentParser(description="Unpack DevTools web_batch_XX.json into raw/generated + images")
    parser.add_argument("files", nargs="*", type=pathlib.Path, help="Bundle JSON file(s); defaults to raw/web_uploads/*.json")
    parser.add_argument("--trim-pct", type=float, default=0.0)
    args = parser.parse_args()

    targets = args.files if args.files else sorted(DEFAULT_UPLOADS_DIR.glob("*.json"))
    if not targets:
        print(f"No bundle JSON files found in {DEFAULT_UPLOADS_DIR}")
        return

    total = 0
    for p in targets:
        print(f"Unpacking {p.name}...")
        total += unpack_file(p, trim_pct=args.trim_pct)
    print(f"Total unpacked & converted: {total} images")


if __name__ == "__main__":
    main()
