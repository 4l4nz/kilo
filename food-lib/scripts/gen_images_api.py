#!/usr/bin/env python3
"""Batch-generate food images via Google Gemini API (models/gemini-nano-banana-2.1).

Reads API key ONLY from GEMINI_API_KEY env var or --key-file (never logs or writes key).
Supports:
  --mode standard   : concurrent real-time :generateContent calls ($0.0336/1K image)
  --mode batch      : Gemini Batch API async jobs (50% off, $0.0168/1K image)
  --mode batch-poll : poll & unpack already-submitted Batch API jobs without submitting new ones
"""

from __future__ import annotations

import argparse
import base64
import concurrent.futures
import datetime as dt
import json
import os
import pathlib
import sys
import threading
import time
import urllib.error
import urllib.request
from typing import Any

from generate_credits import build_prompt_map
from process_images import process_one

ROOT_DIR = pathlib.Path(__file__).resolve().parent.parent
FOODS_PATH = ROOT_DIR / "foods.json"
RAW_GEN_DIR = ROOT_DIR / "raw" / "generated"
IMAGES_DIR = ROOT_DIR.parent / "shared" / "src" / "commonMain" / "composeResources" / "files" / "food_images"  # images live in the app's resources (one copy)
MANIFEST_PATH = ROOT_DIR / "data" / "image_manifest.json"
BATCH_STATE_DIR = ROOT_DIR / "raw" / "api_batches"
BATCH_JOBS_PATH = BATCH_STATE_DIR / "jobs.json"

DEFAULT_MODEL = "gemini-nano-banana-2.1"
TERMS_URL = "https://ai.google.dev/gemini-api/terms"
BASE_URL = "https://generativelanguage.googleapis.com"

_MANIFEST_LOCK = threading.Lock()


def load_api_key(key_file: pathlib.Path | None) -> str:
    if key_file is not None:
        key = key_file.read_text(encoding="utf-8").strip()
    else:
        key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not key:
        raise SystemExit("ERROR: Set GEMINI_API_KEY env var or pass --key-file <path>.")
    return key


def update_manifest(stem: str, model: str, mode: str = "standard") -> None:
    label = (
        f"Google Gemini Batch API (models/{model})"
        if mode == "batch"
        else f"Google Gemini API (models/{model})"
    )
    with _MANIFEST_LOCK:
        if MANIFEST_PATH.exists():
            doc = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
        else:
            doc = {"images": {}}
        doc.setdefault("images", {})[stem] = {
            "generator": label,
            "terms_url": TERMS_URL,
        }
        MANIFEST_PATH.write_text(json.dumps(doc, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def build_generate_request(prompt: str) -> dict[str, Any]:
    return {
        "contents": [{"parts": [{"text": prompt}]}],
        "generationConfig": {
            "responseModalities": ["IMAGE", "TEXT"],
            "imageConfig": {"aspectRatio": "1:1", "imageSize": "1K"},
            "thinkingConfig": {"thinkingLevel": "minimal"},
        },
    }


def extract_image_from_response(resp_obj: dict[str, Any]) -> tuple[bytes, str] | None:
    for cand in resp_obj.get("candidates", []):
        for part in cand.get("content", {}).get("parts", []):
            inline = part.get("inlineData") or part.get("inline_data")
            if inline and inline.get("data"):
                raw = base64.b64decode(inline["data"])
                mime = inline.get("mimeType") or inline.get("mime_type") or "image/png"
                return raw, mime
    return None


def call_generate_one(api_key: str, model: str, prompt: str, retries: int = 4) -> tuple[bytes, str]:
    url = f"{BASE_URL}/v1beta/models/{model}:generateContent"
    payload = build_generate_request(prompt)

    last_err = ""
    for attempt in range(1, retries + 1):
        req = urllib.request.Request(
            url,
            data=json.dumps(payload).encode("utf-8"),
            method="POST",
            headers={"x-goog-api-key": api_key, "Content-Type": "application/json"},
        )
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                body = json.loads(resp.read().decode("utf-8"))
            extracted = extract_image_from_response(body)
            if extracted is not None:
                return extracted
            last_err = f"No image part in response (finishReason={body.get('candidates', [{}])[0].get('finishReason')})"
        except urllib.error.HTTPError as e:
            err_body = e.read().decode("utf-8", errors="replace")[:500]
            if e.code == 400 and "thinkingConfig" in payload["generationConfig"] and "thinking" in err_body.lower():
                del payload["generationConfig"]["thinkingConfig"]
                continue
            last_err = f"HTTP {e.code}: {err_body}"
            if e.code in (400, 401, 403):
                raise RuntimeError(last_err) from None
        except Exception as e:
            last_err = str(e)

        wait_s = min(30, 2 ** attempt)
        time.sleep(wait_s)

    raise RuntimeError(f"Failed after {retries} attempts: {last_err}")


def load_batch_jobs() -> dict[str, Any]:
    if BATCH_JOBS_PATH.exists():
        return json.loads(BATCH_JOBS_PATH.read_text(encoding="utf-8"))
    return {"jobs": []}


def save_batch_jobs(state: dict[str, Any]) -> None:
    BATCH_STATE_DIR.mkdir(parents=True, exist_ok=True)
    BATCH_JOBS_PATH.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def active_batch_stems() -> set[str]:
    """Return stems currently queued/running in unfinished batch jobs to prevent duplicate billing."""
    state = load_batch_jobs()
    in_flight: set[str] = set()
    for job in state.get("jobs", []):
        st = job.get("state", "")
        if not job.get("unpacked") and not any(st.endswith(x) for x in ("FAILED", "CANCELLED", "EXPIRED")):
            in_flight.update(job.get("stems", []))
    return in_flight


def resolve_target_stems(
    keys_file: pathlib.Path | None,
    limit: int | None,
    force: bool,
    exclude_in_flight: bool = False,
) -> list[str]:
    foods = json.loads(FOODS_PATH.read_text(encoding="utf-8"))["foods"]
    all_unique_stems: list[str] = []
    seen: set[str] = set()
    for item in foods:
        stem = item["image"].removesuffix(".webp")
        if stem not in seen:
            seen.add(stem)
            all_unique_stems.append(stem)

    if keys_file is not None:
        wanted = [
            line.strip()
            for line in keys_file.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.startswith("#")
        ]
        stems = [s for s in wanted if s in seen]
    else:
        stems = all_unique_stems

    if not force:
        stems = [s for s in stems if not (IMAGES_DIR / f"{s}.webp").exists()]
        if exclude_in_flight:
            busy = active_batch_stems()
            stems = [s for s in stems if s not in busy]

    if limit is not None:
        stems = stems[:limit]
    return stems


def run_standard(api_key: str, model: str, stems: list[str], prompt_map: dict[str, str], workers: int) -> None:
    RAW_GEN_DIR.mkdir(parents=True, exist_ok=True)
    IMAGES_DIR.mkdir(parents=True, exist_ok=True)

    done = 0
    failed: list[tuple[str, str]] = []
    total = len(stems)
    t0 = time.time()

    def task(stem: str) -> tuple[str, int, int]:
        raw, mime = call_generate_one(api_key, model, prompt_map[stem])
        ext = ".jpg" if "jpeg" in mime else ".png"
        raw_path = RAW_GEN_DIR / f"{stem}{ext}"
        raw_path.write_bytes(raw)
        size_b, q = process_one(raw_path, IMAGES_DIR / f"{stem}.webp")
        update_manifest(stem, model, mode="standard")
        return stem, size_b, q

    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as ex:
        fut_map = {ex.submit(task, stem): stem for stem in stems}
        for fut in concurrent.futures.as_completed(fut_map):
            stem = fut_map[fut]
            try:
                _, size_b, q = fut.result()
                done += 1
                elapsed = time.time() - t0
                print(f"[{done:3d}/{total}] OK   {stem:30s} {size_b / 1024:5.1f} KB (q={q}) [{elapsed:.0f}s]", flush=True)
            except Exception as e:
                failed.append((stem, str(e)))
                print(f"[ERR     ] FAIL {stem:30s} {e}", flush=True)

    print(f"\nFinished: {done}/{total} succeeded, {len(failed)} failed in {time.time() - t0:.1f}s")
    if failed:
        for stem, err in failed[:20]:
            print(f"  FAILED {stem}: {err[:200]}")
        sys.exit(1)


def upload_jsonl_file(api_key: str, jsonl_path: pathlib.Path, display_name: str) -> str:
    data = jsonl_path.read_bytes()
    num_bytes = len(data)
    start_url = f"{BASE_URL}/upload/v1beta/files"
    meta_bytes = json.dumps({"file": {"display_name": display_name}}).encode("utf-8")

    req1 = urllib.request.Request(
        start_url,
        data=meta_bytes,
        method="POST",
        headers={
            "x-goog-api-key": api_key,
            "X-Goog-Upload-Protocol": "resumable",
            "X-Goog-Upload-Command": "start",
            "X-Goog-Upload-Header-Content-Length": str(num_bytes),
            "X-Goog-Upload-Header-Content-Type": "application/jsonl",
            "Content-Type": "application/json",
        },
    )
    try:
        with urllib.request.urlopen(req1, timeout=60) as resp1:
            upload_url = resp1.headers.get("X-Goog-Upload-URL") or resp1.headers.get("x-goog-upload-url")
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"File upload start HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:500]}") from None

    if not upload_url:
        raise RuntimeError("File upload start response missing X-Goog-Upload-URL header")

    req2 = urllib.request.Request(
        upload_url,
        data=data,
        method="POST",
        headers={
            "Content-Length": str(num_bytes),
            "X-Goog-Upload-Offset": "0",
            "X-Goog-Upload-Command": "upload, finalize",
        },
    )
    try:
        with urllib.request.urlopen(req2, timeout=180) as resp2:
            body = json.loads(resp2.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"File upload finalize HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:500]}") from None

    file_obj = body.get("file", body)
    file_name = file_obj.get("name")
    if not file_name:
        raise RuntimeError(f"File upload response missing file name: {str(body)[:300]}")
    return file_name


def create_batch_job(api_key: str, model: str, file_name: str, display_name: str) -> dict[str, Any]:
    url = f"{BASE_URL}/v1beta/models/{model}:batchGenerateContent"
    payload = {
        "batch": {
            "display_name": display_name,
            "input_config": {
                "file_name": file_name,
            },
        }
    }
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        method="POST",
        headers={"x-goog-api-key": api_key, "Content-Type": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"batchGenerateContent HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:600]}") from None


def fetch_batch_status(api_key: str, batch_name: str) -> dict[str, Any]:
    url = f"{BASE_URL}/v1beta/{batch_name}"
    req = urllib.request.Request(url, method="GET", headers={"x-goog-api-key": api_key})
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raise RuntimeError(f"GET {batch_name} HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:500]}") from None


def parse_batch_state(op: dict[str, Any]) -> tuple[str, str | None, dict[str, Any]]:
    meta = op.get("metadata") or {}
    resp = op.get("response") or {}
    state = (
        meta.get("state")
        or op.get("state")
        or ("JOB_STATE_SUCCEEDED" if op.get("done") and not op.get("error") else "JOB_STATE_UNKNOWN")
    )
    if op.get("done") and op.get("error"):
        state = "JOB_STATE_FAILED"

    responses_file = (
        resp.get("responsesFile")
        or resp.get("responses_file")
        or (meta.get("output") or {}).get("responsesFile")
        or (meta.get("output") or {}).get("responses_file")
        or (op.get("dest") or {}).get("fileName")
        or (op.get("dest") or {}).get("file_name")
    )
    stats = meta.get("batchStats") or meta.get("batch_stats") or {}
    return state, responses_file, stats


def download_responses_file(api_key: str, responses_file: str, out_path: pathlib.Path) -> int:
    url = f"{BASE_URL}/download/v1beta/{responses_file}:download?alt=media"
    req = urllib.request.Request(url, method="GET", headers={"x-goog-api-key": api_key})
    total = 0
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with urllib.request.urlopen(req, timeout=600) as resp, out_path.open("wb") as f:
        while True:
            chunk = resp.read(1024 * 1024)
            if not chunk:
                break
            f.write(chunk)
            total += len(chunk)
    return total


def unpack_batch_responses(
    responses_path: pathlib.Path,
    expected_stems: list[str],
    model: str,
) -> tuple[int, list[tuple[str, str]]]:
    RAW_GEN_DIR.mkdir(parents=True, exist_ok=True)
    IMAGES_DIR.mkdir(parents=True, exist_ok=True)
    ok = 0
    failed: list[tuple[str, str]] = []

    with responses_path.open("r", encoding="utf-8") as f:
        for idx, line in enumerate(f):
            line = line.strip()
            if not line:
                continue
            obj = json.loads(line)
            stem = obj.get("key") or (expected_stems[idx] if idx < len(expected_stems) else f"unknown_{idx}")
            if "error" in obj and obj["error"]:
                failed.append((stem, json.dumps(obj["error"], ensure_ascii=False)[:200]))
                continue
            resp_obj = obj.get("response") or obj
            extracted = extract_image_from_response(resp_obj)
            if extracted is None:
                cands = resp_obj.get("candidates") or [{}]
                fr = cands[0].get("finishReason") if cands else None
                failed.append((stem, f"No image part (finishReason={fr})"))
                continue
            raw, mime = extracted
            ext = ".jpg" if "jpeg" in mime else ".png"
            raw_path = RAW_GEN_DIR / f"{stem}{ext}"
            raw_path.write_bytes(raw)
            process_one(raw_path, IMAGES_DIR / f"{stem}.webp")
            update_manifest(stem, model, mode="batch")
            ok += 1

    return ok, failed


def submit_batch_jobs(
    api_key: str,
    model: str,
    stems: list[str],
    prompt_map: dict[str, str],
    chunk_size: int,
    tag: str,
) -> list[dict[str, Any]]:
    BATCH_STATE_DIR.mkdir(parents=True, exist_ok=True)
    state = load_batch_jobs()
    created: list[dict[str, Any]] = []

    chunks = [stems[i : i + chunk_size] for i in range(0, len(stems), chunk_size)]
    ts = dt.datetime.now().strftime("%Y%m%d-%H%M%S")

    for idx, chunk in enumerate(chunks, start=1):
        display_name = f"kilo-{tag}-{ts}-p{idx:02d}"
        jsonl_path = BATCH_STATE_DIR / f"{display_name}.jsonl"
        with jsonl_path.open("w", encoding="utf-8") as f:
            for stem in chunk:
                row = {"key": stem, "request": build_generate_request(prompt_map[stem])}
                f.write(json.dumps(row, ensure_ascii=False) + "\n")

        print(f"Uploading {jsonl_path.name} ({len(chunk)} requests, {jsonl_path.stat().st_size / 1024:.1f} KB)...", flush=True)
        file_name = upload_jsonl_file(api_key, jsonl_path, display_name)
        print(f"  Uploaded -> {file_name}; creating batch job on models/{model}...", flush=True)
        op = create_batch_job(api_key, model, file_name, display_name)
        batch_name = op.get("name", "")
        st, resp_file, stats = parse_batch_state(op)

        job_rec = {
            "batch_name": batch_name,
            "display_name": display_name,
            "model": model,
            "input_file": file_name,
            "jsonl_path": str(jsonl_path),
            "count": len(chunk),
            "stems": chunk,
            "state": st,
            "responses_file": resp_file,
            "stats": stats,
            "unpacked": False,
            "succeeded": 0,
            "failed": [],
            "submitted_at": dt.datetime.now(dt.timezone.utc).isoformat(),
        }
        state.setdefault("jobs", []).append(job_rec)
        save_batch_jobs(state)
        created.append(job_rec)
        print(f"  Created {batch_name} (state={st}, count={len(chunk)})", flush=True)

    return created


def poll_batch_jobs(
    api_key: str,
    wait: bool,
    poll_interval: int,
    keep_jsonl: bool,
) -> bool:
    state = load_batch_jobs()
    jobs = state.get("jobs", [])
    if not jobs:
        print("No batch jobs recorded in", BATCH_JOBS_PATH)
        return True

    while True:
        pending = 0
        for job in jobs:
            if job.get("unpacked"):
                continue
            bname = job["batch_name"]
            st = job.get("state", "")
            if any(st.endswith(x) for x in ("FAILED", "CANCELLED", "EXPIRED")):
                continue

            op = fetch_batch_status(api_key, bname)
            st, resp_file, stats = parse_batch_state(op)
            job["state"] = st
            job["stats"] = stats
            if resp_file:
                job["responses_file"] = resp_file
            if op.get("error"):
                job["error"] = op["error"]

            done_flag = bool(op.get("done"))
            print(
                f"  {job['display_name']:28s} | {bname:26s} | state={st} | stats={stats}",
                flush=True,
            )

            if st.endswith("SUCCEEDED") or (done_flag and resp_file):
                if not resp_file:
                    # Save raw operation response for debugging if unexpected schema
                    debug_path = BATCH_STATE_DIR / f"{job['display_name']}_op.json"
                    debug_path.write_text(json.dumps(op, ensure_ascii=False, indent=2), encoding="utf-8")
                    print(f"  WARN: {bname} succeeded but no responsesFile found; saved {debug_path}", flush=True)
                    job["unpacked"] = True
                else:
                    out_jsonl = BATCH_STATE_DIR / f"{job['display_name']}_responses.jsonl"
                    print(f"  Downloading {resp_file} -> {out_jsonl.name}...", flush=True)
                    nbytes = download_responses_file(api_key, resp_file, out_jsonl)
                    print(f"  Downloaded {nbytes / 1024 / 1024:.2f} MB; unpacking WebP images...", flush=True)
                    ok, failed = unpack_batch_responses(out_jsonl, job["stems"], job["model"])
                    job["succeeded"] = ok
                    job["failed"] = failed
                    job["unpacked"] = True
                    job["completed_at"] = dt.datetime.now(dt.timezone.utc).isoformat()
                    print(
                        f"  Unpacked {job['display_name']}: {ok}/{job['count']} OK, {len(failed)} failed",
                        flush=True,
                    )
                    if not keep_jsonl and out_jsonl.exists():
                        out_jsonl.unlink()
            elif any(st.endswith(x) for x in ("FAILED", "CANCELLED", "EXPIRED")):
                print(f"  ERROR: {bname} ended with state={st} error={op.get('error')}", flush=True)
            else:
                pending += 1

        save_batch_jobs(state)

        if pending == 0:
            total_ok = sum(j.get("succeeded", 0) for j in jobs)
            total_fail = sum(len(j.get("failed", [])) for j in jobs)
            print(f"\nAll batch jobs settled! Cumulative unpacked: {total_ok} OK, {total_fail} failed.", flush=True)
            return total_fail == 0

        if not wait:
            print(f"\n{pending} batch job(s) still running. Re-run with --mode batch-poll --wait to collect results.", flush=True)
            return False

        time.sleep(poll_interval)


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate Kilo food images via Gemini API (Standard or Batch)")
    parser.add_argument("--mode", choices=["standard", "batch", "batch-poll"], default="standard")
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--key-file", type=pathlib.Path, default=None)
    parser.add_argument("--keys-file", type=pathlib.Path, default=None, help="File with 1 image stem per line")
    parser.add_argument("--limit", type=int, default=None, help="Max images to generate this run")
    parser.add_argument("--workers", type=int, default=4, help="Concurrent workers for standard mode")
    parser.add_argument("--chunk-size", type=int, default=170, help="Requests per Batch API job")
    parser.add_argument("--tag", default="batch", help="Display-name tag for Batch API jobs")
    parser.add_argument("--wait", action="store_true", help="Poll Batch API jobs until completion")
    parser.add_argument("--poll-interval", type=int, default=30, help="Seconds between batch status polls")
    parser.add_argument("--keep-jsonl", action="store_true", help="Keep downloaded base64 response JSONL files")
    parser.add_argument("--force", action="store_true", help="Regenerate even if images/<key>.webp exists")
    parser.add_argument("--dry-run", action="store_true", help="Print planned keys and estimated cost without calling API")
    args = parser.parse_args()

    if args.mode == "batch-poll":
        api_key = load_api_key(args.key_file)
        ok = poll_batch_jobs(api_key, wait=args.wait, poll_interval=args.poll_interval, keep_jsonl=args.keep_jsonl)
        sys.exit(0 if ok else 2)

    prompt_map, _, _, _ = build_prompt_map()
    stems = resolve_target_stems(
        args.keys_file,
        args.limit,
        args.force,
        exclude_in_flight=(args.mode == "batch"),
    )

    unit_cost = 0.0168 if args.mode == "batch" else 0.0336
    print(
        f"Mode: {args.mode} | Target images: {len(stems)} | Model: models/{args.model} | "
        f"Est cost: ~${len(stems) * unit_cost:.2f}"
    )
    if args.dry_run or not stems:
        for s in stems[:20]:
            print(f"  - {s}")
        if len(stems) > 20:
            print(f"  ... (+{len(stems) - 20} more)")
        return

    api_key = load_api_key(args.key_file)
    if args.mode == "standard":
        run_standard(api_key, args.model, stems, prompt_map, workers=args.workers)
    else:
        submit_batch_jobs(api_key, args.model, stems, prompt_map, chunk_size=args.chunk_size, tag=args.tag)
        if args.wait:
            ok = poll_batch_jobs(api_key, wait=True, poll_interval=args.poll_interval, keep_jsonl=args.keep_jsonl)
            sys.exit(0 if ok else 2)


if __name__ == "__main__":
    main()
