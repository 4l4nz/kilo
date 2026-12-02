#!/usr/bin/env python3
"""Process raw generated food images into 320x320 sRGB metadata-free WebP files (<= 40 KB)."""

from __future__ import annotations

import argparse
import io
import pathlib
from PIL import Image

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
RAW_IMG_DIR = ROOT_DIR / "raw" / "generated"
OUT_IMG_DIR = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "food_images"  # images live in the app's resources (one copy)
BG_RGB = (245, 244, 240)  # #F5F4F0 neutral light warm off-white
TARGET_SIZE = (320, 320)
MAX_BYTES = 40 * 1024
PREFERRED_MAX_BYTES = 26 * 1024  # Keeps ~850 full-library images well below 20 MB


def process_one(src_path: pathlib.Path, dst_path: pathlib.Path, trim_pct: float = 0.0) -> tuple[int, int]:
    with Image.open(src_path) as im:
        im.load()
        # Composite alpha onto neutral background if present, otherwise convert directly to RGB (sRGB)
        if im.mode in ("RGBA", "LA") or (im.mode == "P" and "transparency" in im.info):
            rgba = im.convert("RGBA")
            bg = Image.new("RGBA", rgba.size, BG_RGB + (255,))
            rgb = Image.alpha_composite(bg, rgba).convert("RGB")
        else:
            rgb = im.convert("RGB")

    # Center-crop to square
    w, h = rgb.size
    if w != h:
        side = min(w, h)
        left = (w - side) // 2
        top = (h - side) // 2
        rgb = rgb.crop((left, top, left + side, top + side))

    if trim_pct > 0.0:
        side = rgb.size[0]
        margin = int(round(side * trim_pct))
        rgb = rgb.crop((margin, margin, side - margin, side - margin))

    resized = rgb.resize(TARGET_SIZE, Image.Resampling.LANCZOS)

    # Create a brand-new clean Image from raw pixel bytes to guarantee zero metadata carryover
    clean = Image.frombytes("RGB", TARGET_SIZE, resized.tobytes())

    best_bytes: bytes | None = None
    best_q = 82
    for q in (84, 80, 76, 72, 68, 64, 58, 52, 45):
        buf = io.BytesIO()
        clean.save(buf, format="WEBP", quality=q, method=6)
        data = buf.getvalue()
        best_bytes = data
        best_q = q
        if len(data) <= PREFERRED_MAX_BYTES:
            break

    assert best_bytes is not None
    if len(best_bytes) > MAX_BYTES:
        raise ValueError(f"{dst_path.name} exceeded {MAX_BYTES} bytes even at lowest quality ({len(best_bytes)} B)")

    dst_path.parent.mkdir(parents=True, exist_ok=True)
    dst_path.write_bytes(best_bytes)
    return len(best_bytes), best_q


def main() -> None:
    parser = argparse.ArgumentParser(description="Convert raw images into 320x320 clean WebP")
    parser.add_argument("--src", type=pathlib.Path, default=RAW_IMG_DIR)
    parser.add_argument("--dst", type=pathlib.Path, default=OUT_IMG_DIR)
    parser.add_argument("--trim-pct", type=float, default=0.0, help="Optional symmetric edge trim ratio (e.g. 0.08)")
    parser.add_argument("keys", nargs="*", help="Optional specific image stems to process")
    args = parser.parse_args()

    exts = (".png", ".jpg", ".jpeg", ".webp")
    if args.keys:
        files = []
        for stem in args.keys:
            found = None
            for ext in exts:
                candidate = args.src / f"{stem}{ext}"
                if candidate.exists():
                    found = candidate
                    break
            if not found:
                raise FileNotFoundError(f"No raw image found for '{stem}' in {args.src}")
            files.append(found)
    else:
        files = sorted(p for p in args.src.iterdir() if p.is_file() and p.suffix.lower() in exts)

    total_bytes = 0
    for src_path in files:
        dst_path = args.dst / f"{src_path.stem}.webp"
        size_b, q = process_one(src_path, dst_path, trim_pct=args.trim_pct)
        total_bytes += size_b
        print(f"  {dst_path.name:28s} {size_b / 1024:5.1f} KB (q={q})")

    print(f"Processed {len(files)} images, total {total_bytes / 1024:.1f} KB ({total_bytes / (1024 * 1024):.2f} MB)")


if __name__ == "__main__":
    main()
