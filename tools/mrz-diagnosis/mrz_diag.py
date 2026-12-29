#!/usr/bin/env python3
"""
Show, per image, what the OCR read, which lines became MRZ candidates, and which
MRZ lines Java used. Synthetic or specimen images only: full JSON is saved to disk.

    python3 mrz-diagnosis/mrz_diag.py mrz-diagnosis/images/*.png

Run from the repo root (reads DOCUMENT_API_TOKEN from .env or the environment).
Full responses go to mrz-diagnosis/out/<image>.json
"""
import json, os, re, subprocess, sys

URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")

def load_token():
    tok = os.environ.get("DOCUMENT_API_TOKEN", "")
    if not tok and os.path.exists(".env"):
        for line in open(".env"):
            if line.strip().startswith("DOCUMENT_API_TOKEN="):
                tok = line.strip().split("=", 1)[1].strip().strip("\"'")
    return tok

def find(node, key):
    """First value stored under key, anywhere in the JSON."""
    if isinstance(node, dict):
        if key in node:
            return node[key]
        node = list(node.values())
    if isinstance(node, list):
        for v in node:
            r = find(v, key)
            if r is not None:
                return r
    return None

def strings(node):
    if isinstance(node, str):
        yield node
    elif isinstance(node, dict):
        for v in node.values():
            yield from strings(v)
    elif isinstance(node, list):
        for v in node:
            yield from strings(v)

def mrz_like(s):
    s = re.sub(r"\s", "", s).upper()
    return "<<" in s or re.match(r"^[A-Z0-9<]{26,}$", s) is not None

def show(label, value):
    if value is None:
        print(f"  {label}: (key absent from response)")
        return
    items = [s for s in strings(value) if len(s) > 8]
    print(f"  {label}: {len(items)}")
    for s in items:
        print(f"      [{len(s)}] {s}")

def main():
    files = [f for f in sys.argv[1:] if os.path.isfile(f)]
    if not files:
        sys.exit(__doc__)
    token = load_token()
    os.makedirs(OUT, exist_ok=True)
    for f in files:
        cmd = ["curl", "-s", "-X", "POST", URL, "-F", f"file=@{f}", "-F", "debug=true", "-w", "\n%{http_code}"]
        if token:
            cmd += ["-H", f"X-API-Token: {token}"]
        body, _, code = subprocess.run(cmd, capture_output=True, text=True).stdout.rpartition("\n")
        name = os.path.basename(f)
        print(f"\n## {name}  HTTP {code}")
        try:
            j = json.loads(body)
        except ValueError:
            print("  no JSON in response")
            continue
        with open(os.path.join(OUT, name + ".json"), "w") as h:
            json.dump(j, h, indent=2, ensure_ascii=False)
        d = j.get("document") or {}
        v = d.get("validation") or {}
        if d:
            print(f"  status: {v.get('status')}  reasons: {','.join(v.get('reasons') or []) or '-'}")
            print("  " + "  ".join(f"{k}: {d.get(k)}" for k in ("lastName", "firstName", "fullName", "dateOfBirth", "gender", "sex", "expiryDate") if k in d))
            empty = [k for k, x in d.items() if x is None]
            print(f"  number: {d.get('documentNumber')}  nationality: {d.get('nationality')}  null fields: {','.join(empty) or '-'}")
        else:
            print(f"  error: {(j.get('error') or {}).get('code')}")
        blocks = find(j, "rawTextBlocks")
        show("OCR lines that look like MRZ", None if blocks is None else [s for s in strings(blocks) if mrz_like(s)])
        show("mrzCandidates (Python)", find(j, "mrzCandidates"))
        show("mrz.rawLines (Java)", find(d.get("mrz"), "rawLines"))

if __name__ == "__main__":
    main()
