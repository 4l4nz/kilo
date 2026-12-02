#!/usr/bin/env python3
"""Generate food-lib/credits.json from categories/*.json + image_prompts.json + image_manifest.json."""

from __future__ import annotations

import json
import pathlib
from typing import Any

from build import load_catalog_items

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
FOODS_PATH = ROOT_DIR / "foods.json"
PROMPTS_PATH = ROOT_DIR / "data" / "image_prompts.json"
MANIFEST_PATH = ROOT_DIR / "data" / "image_manifest.json"
CREDITS_PATH = ROOT_DIR / "credits.json"

DEFAULT_STYLE_SUFFIX = (
    "Square 1:1 aspect ratio studio food photography, centered single subject occupying about 70% "
    "of the frame with generous clean margin around the edges, 45-degree three-quarter high-angle "
    "camera view showing gentle perspective depth (not flat-lay overhead), soft diffused natural "
    "daylight from upper left with gentle soft contact shadow directly underneath, completely plain "
    "seamless solid light warm off-white background (#F5F4F0), crisp realistic appetizing food "
    "textures, clean modern nutrition app catalog style. Strictly NO text, NO letters, NO numbers, "
    "NO watermarks, NO logos, NO brand packaging, NO hands, NO chopsticks or utensils, NO table "
    "props, NO extra side dishes, NO cluttered background."
)


def build_prompt_map() -> tuple[dict[str, str], dict[str, dict[str, str]], str, str]:
    prompts_doc = json.loads(PROMPTS_PATH.read_text(encoding="utf-8")) if PROMPTS_PATH.exists() else {}
    manifest_doc = json.loads(MANIFEST_PATH.read_text(encoding="utf-8")) if MANIFEST_PATH.exists() else {}

    default_gen = prompts_doc.get("generator", "Google Gemini API (models/gemini-nano-banana-2.1)")
    default_terms = prompts_doc.get("terms_url", "https://ai.google.dev/gemini-api/terms")
    style_suffix = prompts_doc.get("style_suffix", DEFAULT_STYLE_SUFFIX)
    legacy_subjects = prompts_doc.get("subjects", {})
    prompt_overrides = prompts_doc.get("prompt_overrides", {})
    gen_overrides: dict[str, dict[str, str]] = {}
    gen_overrides.update(prompts_doc.get("generator_overrides", {}))
    gen_overrides.update(manifest_doc.get("images", {}))

    catalog_items, _ = load_catalog_items()
    prompt_by_stem: dict[str, str] = {}

    for it in catalog_items:
        img = it.get("image", f"{it['key']}.webp")
        stem = img.removesuffix(".webp")
        if stem in prompt_by_stem:
            continue
        if stem in prompt_overrides:
            prompt_by_stem[stem] = prompt_overrides[stem]
        elif it.get("image_prompt"):
            subj = it["image_prompt"].strip()
            if "Studio food photography" in subj or "studio food photography" in subj:
                prompt_by_stem[stem] = subj
            else:
                prompt_by_stem[stem] = f"{subj} {style_suffix}"
        elif stem in legacy_subjects:
            prompt_by_stem[stem] = f"{legacy_subjects[stem]} {style_suffix}"
        else:
            # Fallback clean prompt built from food metadata if image_prompt was omitted
            name = it["name"]
            unit0 = it["units"][0]
            u_unit = "ml" if it.get("liquid") else "g"
            subj = (
                f"One standard serving ({unit0['label']}, {unit0['grams']}{u_unit}) of "
                f"Chinese everyday food '{name}', neatly presented on minimalist matte white "
                f"ceramic dishware or plain clear glass."
            )
            prompt_by_stem[stem] = f"{subj} {style_suffix}"

    return prompt_by_stem, gen_overrides, default_gen, default_terms


def main() -> None:
    foods_doc = json.loads(FOODS_PATH.read_text(encoding="utf-8"))
    prompt_by_stem, gen_overrides, default_gen, default_terms = build_prompt_map()

    credits: dict[str, dict[str, Any]] = {}
    for item in foods_doc["foods"]:
        img = item["image"]
        if img in credits:
            continue
        stem = img.removesuffix(".webp")
        if stem not in prompt_by_stem:
            raise KeyError(f"Missing image prompt for '{stem}'")
        ov = gen_overrides.get(stem, {})
        credits[img] = {
            "origin": "generated",
            "generator": ov.get("generator", default_gen),
            "prompt": ov.get("prompt", prompt_by_stem[stem]),
            "terms_url": ov.get("terms_url", default_terms),
        }

    CREDITS_PATH.write_text(json.dumps(credits, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {len(credits)} credit entries -> {CREDITS_PATH}")


if __name__ == "__main__":
    main()
