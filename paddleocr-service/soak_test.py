#!/usr/bin/env python3
"""Soak test for the QikRes document extraction stack (30 sequential + 5 parallel + 7 varied sizes)."""

import concurrent.futures
import io
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Tuple

try:
    from PIL import Image
except ImportError:
    Image = None

JAVA_URL = os.environ.get("DOCUMENT_SERVICE_URL", "http://localhost:8080/api/v1/documents/extract")
API_TOKEN = os.environ.get("DOCUMENT_API_TOKEN", "")
PADDLE_CONTAINER = os.environ.get("PADDLE_CONTAINER", "qikres-paddleocr-dev")
SAMPLE_PATH = Path(
    os.environ.get(
        "SOAK_SAMPLE",
        str(Path(__file__).resolve().parent.parent / "samples" / "synthetic_passport_mys_valid.png"),
    )
)
VARIED_WIDTHS = [900, 1100, 1300, 1700, 2000, 2400, 3000]


def load_token() -> str:
    if API_TOKEN:
        return API_TOKEN
    env_file = Path(__file__).resolve().parent.parent / ".env"
    if env_file.exists():
        for line in env_file.read_text(encoding="utf-8").splitlines():
            if line.startswith("DOCUMENT_API_TOKEN="):
                return line.split("=", 1)[1].strip()
    return ""


def get_rss_mib() -> float:
    out = subprocess.check_output(
        ["docker", "exec", PADDLE_CONTAINER, "sh", "-c", "grep VmRSS /proc/1/status"],
        text=True,
    ).strip()
    kb = int(out.split()[1])
    return round(kb / 1024.0, 1)


def get_restart_count() -> int:
    out = subprocess.check_output(
        ["docker", "inspect", "--format", "{{.RestartCount}}", PADDLE_CONTAINER],
        text=True,
    ).strip()
    return int(out)


def post_image(data: bytes, filename: str, content_type: str, token: str) -> Tuple[int, float, str]:
    boundary = "----QikResSoakBoundary7MA4YWxkTrZu0gW"
    body = (
        f"--{boundary}\r\n"
        f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'
        f"Content-Type: {content_type}\r\n\r\n"
    ).encode("utf-8") + data + f"\r\n--{boundary}--\r\n".encode("utf-8")

    headers = {"Content-Type": f"multipart/form-data; boundary={boundary}"}
    if token:
        headers["X-API-Token"] = token

    req = urllib.request.Request(JAVA_URL, data=body, headers=headers, method="POST")
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            status = resp.status
            payload = resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as exc:
        status = exc.code
        payload = exc.read().decode("utf-8", errors="replace")
    elapsed_ms = (time.perf_counter() - t0) * 1000.0
    summary = ""
    try:
        j = json.loads(payload)
        summary = (j.get("document") or {}).get("validation", {}).get("status") or (j.get("error") or {}).get("code") or ""
    except Exception:
        summary = "non-json"
    return status, elapsed_ms, summary


def main() -> int:
    if not SAMPLE_PATH.exists():
        print(f"Sample not found: {SAMPLE_PATH}", file=sys.stderr)
        return 1

    token = load_token()
    raw_bytes = SAMPLE_PATH.read_bytes()
    content_type = "image/png" if SAMPLE_PATH.suffix.lower() == ".png" else "image/jpeg"

    print(f"Sample: {SAMPLE_PATH.name} ({len(raw_bytes)} bytes)")
    print(f"Start RSS: {get_rss_mib()} MiB | RestartCount: {get_restart_count()}")

    # 1. 30 sequential requests
    seq_ok = 0
    seq_times = []
    for i in range(1, 31):
        code, ms, summary = post_image(raw_bytes, SAMPLE_PATH.name, content_type, token)
        seq_times.append(ms)
        if code == 200:
            seq_ok += 1
        if i in (1, 10, 20, 30):
            print(f"  [seq {i:02d}/30] HTTP {code} {ms:.0f}ms status={summary} RSS={get_rss_mib()} MiB")
    print(
        f"Sequential: {seq_ok}/30 HTTP 200 | avg={sum(seq_times)/len(seq_times):.0f}ms | "
        f"max={max(seq_times):.0f}ms | RSS={get_rss_mib()} MiB"
    )

    # 2. 5 parallel requests
    par_ok = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:
        futs = [pool.submit(post_image, raw_bytes, SAMPLE_PATH.name, content_type, token) for _ in range(5)]
        results = [f.result() for f in futs]
    for idx, (code, ms, summary) in enumerate(results, 1):
        if code == 200:
            par_ok += 1
        print(f"  [par {idx}/5] HTTP {code} {ms:.0f}ms status={summary}")
    print(f"Parallel: {par_ok}/5 HTTP 200 | RSS={get_rss_mib()} MiB")

    # 3. 7 varied image widths
    if Image is None:
        print("Pillow not installed; skipping varied-size run.")
    else:
        print("Varied image widths:")
        base_img = Image.open(io.BytesIO(raw_bytes)).convert("RGB")
        for w in VARIED_WIDTHS:
            h = max(200, int(round(base_img.height * (w / base_img.width))))
            resized = base_img.resize((w, h), Image.Resampling.LANCZOS)
            buf = io.BytesIO()
            resized.save(buf, format="PNG")
            code, ms, summary = post_image(buf.getvalue(), f"soak_{w}x{h}.png", "image/png", token)
            print(f"  [{w}x{h}] HTTP {code} {ms:.0f}ms status={summary} RSS={get_rss_mib()} MiB")

    print(f"End RSS: {get_rss_mib()} MiB | RestartCount: {get_restart_count()}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
