#!/usr/bin/env python3
"""Split remaining missing unique food images into:
  1. food-lib/raw/api_batch_200.txt (top 200 priority missing images for Gemini API)
  2. food-lib/raw/web_batches/session_XX.md (20-image AI Studio Web prompt packs, 10+10 per session,
     each including a one-click Chrome DevTools JS snippet that bundles all 20 images into 1 JSON download)
"""

from __future__ import annotations

import argparse
import json
import pathlib
from typing import Any

from build import load_catalog_items
from generate_credits import build_prompt_map

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
FOODS_PATH = ROOT_DIR / "foods.json"
IMAGES_DIR = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "food_images"  # images live in the app's resources (one copy)
API_KEYS_OUT = ROOT_DIR / "raw" / "api_batch_200.txt"
WEB_DIR = ROOT_DIR / "raw" / "web_batches"


def make_devtools_js(session_num: int, keys: list[str]) -> str:
    keys_json = json.dumps(keys, ensure_ascii=False)
    filename = f"web_batch_{session_num:02d}.json"
    return f"""(async () => {{
  const keys = {keys_json};
  const imgs = [...document.querySelectorAll('img')]
    .filter(im => im.complete && im.naturalWidth >= 512 && im.naturalHeight >= 512 &&
      (im.src.startsWith('data:image') || im.src.startsWith('blob:') || im.src.includes('googleusercontent')));
  const unique = [];
  const seen = new Set();
  for (const im of imgs) {{
    if (!seen.has(im.src)) {{ seen.add(im.src); unique.push(im); }}
  }}
  const items = [];
  for (let i = 0; i < unique.length; i++) {{
    const im = unique[i];
    let dataUrl;
    try {{
      const blob = await fetch(im.src).then(r => r.blob());
      dataUrl = await new Promise((res, rej) => {{
        const fr = new FileReader();
        fr.onload = () => res(fr.result);
        fr.onerror = rej;
        fr.readAsDataURL(blob);
      }});
    }} catch {{
      const c = document.createElement('canvas');
      c.width = im.naturalWidth; c.height = im.naturalHeight;
      c.getContext('2d').drawImage(im, 0, 0);
      dataUrl = c.toDataURL('image/jpeg', 0.92);
    }}
    items.push({{ index: i + 1, key: keys[i] || `extra_${{i + 1}}`, width: im.naturalWidth, height: im.naturalHeight, dataUrl }});
  }}
  const out = new Blob([JSON.stringify({{ session: {session_num}, count: items.length, expected: keys.length, items }})], {{ type: 'application/json' }});
  const a = document.createElement('a');
  a.href = URL.createObjectURL(out);
  a.download = '{filename}';
  a.click();
  console.log(`已打包下载 ${{items.length}}/${{keys.length}} 张图 -> {filename}`);
}})();"""


def make_session_md(
    session_num: int,
    entries: list[tuple[str, str, str]],
) -> str:
    keys = [e[0] for e in entries]
    part1 = entries[:10]
    part2 = entries[10:]

    def fmt_items(chunk: list[tuple[str, str, str]], start_idx: int) -> str:
        lines = []
        for idx, (stem, cn_name, subject) in enumerate(chunk, start_idx):
            lines.append(f"{idx}. `{stem}` ({cn_name}) — {subject}")
        return "\n".join(lines)

    turn1 = f"""You are a studio food photographer creating a strictly uniform icon catalog for a Chinese fitness & nutrition app.

### GLOBAL STYLE RULES (apply identically to EVERY single image in this session)
- Format: Square 1:1 aspect ratio, 1K resolution.
- Framing: Single centered food subject occupying about 70% of the frame with generous clean margin around all four edges.
- Camera angle: Consistent 45-degree three-quarter high-angle camera view showing gentle perspective depth (NEVER straight top-down flat-lay).
- Lighting: Soft diffused natural daylight from the upper left with a subtle, gentle contact shadow directly beneath the dish/subject.
- Background: Completely plain, seamless, solid light warm off-white studio background (#F5F4F0), identical tone across every image.
- Dishware: Minimalist matte white ceramic bowls/plates, or plain unbranded clear cylindrical glass for drinks/oils (when a container is needed).
- STRICTLY FORBIDDEN: NO text, NO letters, NO numbers, NO watermarks, NO logos, NO brand packaging, NO hands, NO chopsticks/spoons/utensils, NO table props, NO extra side dishes, NO cluttered background.

### WORKFLOW (Batch 1 of 2 — 10 images)
- Generate ALL {len(part1)} items below back-to-back in THIS single response as **{len(part1)} SEPARATE individual 1:1 images** (NEVER collage into a grid, do NOT stop after 1 image).
- Output ONLY `[#N/{len(entries)}] <key>` immediately before each image.

### ITEMS #1–#{len(part1)}
{fmt_items(part1, 1)}"""

    turn2 = ""
    if part2:
        turn2 = f"""Great! Keep the exact same studio style, lighting, 45-degree angle, matte white dishware, and #F5F4F0 background.
Now generate the remaining {len(part2)} items (#{len(part1) + 1}–#{len(entries)}) back-to-back in THIS single response as **{len(part2)} SEPARATE individual 1:1 images** (NEVER collage, do NOT stop after 1 image). Output ONLY `[#N/{len(entries)}] <key>` before each image:

{fmt_items(part2, len(part1) + 1)}"""

    devtools_js = make_devtools_js(session_num, keys)

    parts = [
        f"# AI Studio Web Session #{session_num:02d} ({len(entries)} 张: `{keys[0]}` … `{keys[-1]}`)",
        "",
        "> 建议新开一个 AI Studio 对话（模型选 `gemini-nano-banana-2.1`，1K / 1:1，Image & Text，**不要传参考图附件**以免触发单图编辑模式）。分 2 轮（10 + 10）生成后，用底部的一键脚本直接打包成 1 个 JSON 下载，不用逐张点下载。",
        "",
        "## 第 1 轮 Prompt（#1–#10）",
        "```text",
        turn1,
        "```",
        "",
    ]
    if turn2:
        parts.extend(
            [
                "## 第 2 轮 Prompt（#11–#20）",
                "```text",
                turn2,
                "```",
                "",
            ]
        )
    parts.extend(
        [
            "## 免逐张点击下载：一键打包全部 20 张（Chrome DevTools Console）",
            "全部生成完后，在 AI Studio 当前标签页按 `Cmd + Option + J` 打开控制台，粘贴下面整段回车，会直接下载单个文件 `web_batch_"
            f"{session_num:02d}.json`；把它移到 `food-lib/raw/web_uploads/`（或直接告诉我文件路径），我跑 `scripts/unpack_web_batch.py` 自动解包转 WebP。",
            "",
            "```javascript",
            devtools_js,
            "```",
            "",
        ]
    )
    return "\n".join(parts)


def main() -> None:
    parser = argparse.ArgumentParser(description="Split missing images into API batch + 20-item Web sessions")
    parser.add_argument("--api-count", type=int, default=200)
    parser.add_argument("--session-size", type=int, default=20)
    args = parser.parse_args()

    foods = json.loads(FOODS_PATH.read_text(encoding="utf-8"))["foods"]
    catalog_items, _ = load_catalog_items()
    by_key = {it["key"]: it for it in catalog_items}
    prompt_map, _, _, _ = build_prompt_map()

    missing: list[tuple[int, str, str, str]] = []  # (popularity, stem, cn_name, subject)
    seen: set[str] = set()
    for item in foods:
        stem = item["image"].removesuffix(".webp")
        if stem in seen:
            continue
        seen.add(stem)
        if (IMAGES_DIR / f"{stem}.webp").exists():
            continue
        cat_it = by_key.get(stem, item)
        subject = cat_it.get("image_prompt") or prompt_map[stem].split("Square 1:1")[0].strip()
        missing.append((int(item["popularity"]), stem, item["name"], subject))

    # Top priority (popularity 5 first, then 4, etc.) go to API 200; remaining go to 20-item Web sessions
    # Sort stably: popularity desc, keeping category order for nice visual grouping
    ranked = sorted(missing, key=lambda x: -x[0])
    api_slice = ranked[: args.api_count]
    web_slice = ranked[args.api_count :]

    API_KEYS_OUT.parent.mkdir(parents=True, exist_ok=True)
    API_KEYS_OUT.write_text("\n".join(x[1] for x in api_slice) + "\n", encoding="utf-8")

    WEB_DIR.mkdir(parents=True, exist_ok=True)
    for old in WEB_DIR.glob("session_*.md"):
        old.unlink()

    num_sessions = 0
    for start in range(0, len(web_slice), args.session_size):
        num_sessions += 1
        chunk = [(x[1], x[2], x[3]) for x in web_slice[start : start + args.session_size]]
        out_md = WEB_DIR / f"session_{num_sessions:02d}.md"
        out_md.write_text(make_session_md(num_sessions, chunk), encoding="utf-8")

    print(
        f"Missing unique images: {len(missing)} -> "
        f"API batch: {len(api_slice)} ({API_KEYS_OUT.name}) | "
        f"Web sessions: {len(web_slice)} images across {num_sessions} files in {WEB_DIR}"
    )


if __name__ == "__main__":
    main()
