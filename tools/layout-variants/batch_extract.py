#!/usr/bin/env python3
"""
Send many images to the extraction API and print one summary line per image.

    python3 batch_extract.py samples/variants/*.png
    python3 batch_extract.py samples/*.png samples/*.jpg

Columns: file | HTTP | status or error | document number | nationality | reasons.
Reads DOCUMENT_API_TOKEN from .env or the environment. Uses only curl and the standard library.
"""
import json, os, subprocess, sys

URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")

def load_token():
    tok = os.environ.get("DOCUMENT_API_TOKEN", "")
    if not tok and os.path.exists(".env"):
        for line in open(".env"):
            line = line.strip()
            if line.startswith("DOCUMENT_API_TOKEN="):
                tok = line.split("=", 1)[1].strip().strip('"').strip("'")
    return tok

def post(path, token):
    cmd = ["curl", "-s", "-X", "POST", URL, "-F", f"file=@{path}", "-w", "\n%{http_code}"]
    if token:
        cmd[5:5] = ["-H", f"X-API-Token: {token}"]
    out = subprocess.run(cmd, capture_output=True, text=True).stdout
    body, _, code = out.rpartition("\n")
    return code.strip(), body

def main():
    files = [f for f in sys.argv[1:] if os.path.isfile(f)]
    if not files:
        sys.exit(__doc__)
    token = load_token()
    counts = {}
    print(f"{'file':52} {'HTTP':4} {'status / error':26} {'doc number':14} {'nat':4} reasons")
    for f in files:
        code, body = post(f, token)
        try:
            j = json.loads(body)
        except ValueError:
            j = None
        if isinstance(j, dict) and "document" in j:
            d = j["document"]; v = d.get("validation", {})
            result = v.get("status", "?")
            row = (d.get("documentNumber") or "-", d.get("nationality") or "-", ",".join(v.get("reasons") or []))
        else:
            result = "ERROR " + str(((j or {}).get("error") or {}).get("code") or "no JSON")
            row = ("-", "-", "")
        counts[result] = counts.get(result, 0) + 1
        print(f"{os.path.basename(f)[:52]:52} {code:4} {result:26} {row[0]:14} {row[1]:4} {row[2]}")
    print("\n" + ", ".join(f"{k}: {n}" for k, n in sorted(counts.items())))

if __name__ == "__main__":
    main()
