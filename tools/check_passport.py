#!/usr/bin/env python3
"""
Independent passport check for the QikRes ID extraction stack (dev compose).

Usage (from the project root, next to docker-compose.dev.yml):
    python3 check_passport.py "samples/Passport_of_Austria_(2024)_data_page.jpg"

It (1) calls the Java API and prints the extracted fields, (2) asks the Python OCR
service directly for the raw MRZ lines, (3) recomputes every MRZ check digit
itself, and (4) compares the MRZ values with what Java returned.
Tokens are read from .env (DOCUMENT_API_TOKEN, PADDLEOCR_API_TOKEN) or the
environment. Nothing is written except temp files in /tmp.
"""
import json, os, subprocess, sys

COMPOSE = ["docker", "compose", "-f", "docker-compose.dev.yml"]
JAVA_URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")
JAVA_SERVICE = os.environ.get("JAVA_SERVICE", "document-service")
PY_URL = "http://paddleocr:8000/api/v1/ocr/extract"

def load_env():
    env = dict(os.environ)
    if os.path.exists(".env"):
        for line in open(".env"):
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                env.setdefault(k.strip(), v.strip().strip('"').strip("'"))
    return env

# ---- MRZ maths (ICAO 9303, TD3) ----
def val(c):
    if c.isdigit(): return int(c)
    if c == "<": return 0
    return ord(c) - 55

def cd(s):
    return sum(val(c) * (7, 3, 1)[i % 3] for i, c in enumerate(s)) % 10

def check_line2(l2):
    parts = [("document number", l2[0:9], l2[9]),
             ("date of birth", l2[13:19], l2[19]),
             ("expiry date", l2[21:27], l2[27])]
    if len(l2) == 44:
        parts += [("personal number", l2[28:42], l2[42]),
                  ("composite", l2[0:10] + l2[13:20] + l2[21:43], l2[43])]
    ok = True
    for name, data, printed in parts:
        calc = cd(data)
        good = (printed == str(calc)) or (name == "personal number" and printed == "<" and calc == 0)
        ok &= good
        print(f"  {name:16} computed {calc}  printed {printed}  {'OK' if good else 'MISMATCH'}")
    return ok

def parse_line2(l2):
    def date(s, expiry):
        yy = int(s[0:2])
        year = 2000 + yy if (expiry or yy <= 26) else 1900 + yy
        return f"{year:04d}-{s[2:4]}-{s[4:6]}"
    return {"documentNumber": l2[0:9].replace("<", ""),
            "nationality": l2[10:13],
            "dateOfBirth": date(l2[13:19], False),
            "gender": l2[20],
            "expiryDate": date(l2[21:27], True)}

def run(cmd, **kw):
    return subprocess.run(cmd, capture_output=True, text=True, **kw)

def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    show_text = "--text" in sys.argv[1:]
    if not args:
        sys.exit(__doc__)
    img = args[0]
    if not os.path.exists(img):
        sys.exit(f"Image not found: {img}")
    env = load_env()
    doc_token = env.get("DOCUMENT_API_TOKEN", "")
    py_token = env.get("PADDLEOCR_API_TOKEN", "")
    print(f"(tokens: java {'set' if doc_token else 'EMPTY'}, python {'set' if py_token else 'EMPTY'})")

    print("\n== 1. Java API result ==")
    cmd = ["curl", "-s", "-X", "POST", JAVA_URL, "-F", f"file=@{img}"]
    if doc_token:
        cmd[5:5] = ["-H", f"X-API-Token: {doc_token}"]
    out = run(cmd).stdout
    try:
        r = json.loads(out)
    except ValueError:
        sys.exit(f"Java did not return JSON. First 300 chars:\n{out[:300]}")
    d = r.get("document")
    if d is None:
        print("  Java returned an error: " + json.dumps(r.get("error")))
        print("  (continuing: the raw OCR below shows why)")
        d = {"validation": {}}
    for k in ("documentType", "documentNumber", "fullName", "firstName", "middleName", "lastName",
              "nationality", "dateOfBirth", "gender", "issueDate", "expiryDate", "issuingCountry", "address"):
        print(f"  {k:15} {d.get(k)}")
    v = d["validation"]
    if "status" in v:
        print(f"  status          {v.get('status')}  reasons={v.get('reasons')}")
        for w in v.get("warnings", []):
            print(f"  warning         {w}")
        for x in v.get("discrepancies", []):
            print(f"  discrepancy     {json.dumps(x)}")
        low = [f"{k}={f['score']}" for k, f in d.get("confidence", {}).get("fields", {}).items()
               if not f.get("meetsThreshold", True)]
        if low:
            print(f"  below threshold {', '.join(low)}")

    print("\n== 2. Raw MRZ from the Python OCR service ==")
    tmp = "/tmp/_check_passport.jpg"
    cp = run(COMPOSE + ["cp", img, f"{JAVA_SERVICE}:{tmp}"])
    if cp.returncode != 0:
        sys.exit("docker compose cp failed (is the stack running? service name right?):\n" + cp.stderr)
    cmd = COMPOSE + ["exec", "-T", JAVA_SERVICE, "curl", "-s", "-X", "POST", PY_URL,
                     "-F", f"file=@{tmp}"]
    if py_token:
        cmd[len(COMPOSE) + 5:len(COMPOSE) + 5] = ["-H", f"X-API-Token: {py_token}"]
    raw = run(cmd).stdout
    run(COMPOSE + ["exec", "-T", JAVA_SERVICE, "rm", "-f", tmp])
    try:
        rr = json.loads(raw)
    except ValueError:
        sys.exit(f"Python did not return JSON. First 300 chars:\n{raw[:300]}")
    if not rr.get("success", True) and "textBlocks" not in rr:
        sys.exit("Python returned an error: " + json.dumps(rr.get("error", rr))[:300])
    lines = [m["text"] for m in rr.get("mrzCandidates", [])]
    blocks = rr.get("textBlocks", [])
    print(f"  image: {rr.get('image')}  text blocks: {len(blocks)}")
    if show_text or not lines or "documentType" not in d:
        print("  --- text OCR read (confidence  text) ---")
        for b in blocks[:40]:
            print(f"  {b['confidence']:.2f}  {b['text']}")
        if len(blocks) > 40:
            print(f"  ... {len(blocks) - 40} more blocks")
    if not lines:
        print("  No MRZ candidates returned by Python.")
        return
    for l in lines:
        print(f"  {len(l):2} chars  {l}")

    print("\n== 3. Independent check digits on the raw line 2 ==")
    l2 = lines[-1] if len(lines) >= 2 else None
    if l2 is None:
        print("  Fewer than two MRZ candidates; OCR did not read the MRZ.")
        return
    if len(l2) != 44:
        print(f"  WARNING: line 2 has {len(l2)} characters; a TD3 line has exactly 44.")
        print("  Checking only the first 28 characters (before the variable-length tail); personal number and composite are skipped.")
        if len(l2) < 28:
            return
    if any(ch.isdigit() for ch in l2[10:13]):
        print(f"  NOTE: nationality field reads '{l2[10:13]}' (a digit where a letter belongs: a likely O/0 misread)")
    ok = check_line2(l2)
    print("  RESULT:", "VALID" if ok else "INVALID (either OCR misread a character and Java may have corrected it, or the document's own MRZ is invalid, as on many specimen pages; compare with the image)")

    if "documentType" not in d:
        print("\n(No Java document to compare with.)")
        return
    print("\n== 4. MRZ values vs Java output ==")
    m = parse_line2(l2)
    for k in ("documentNumber", "nationality", "dateOfBirth", "gender", "expiryDate"):
        same = "match" if str(d.get(k)) == m[k] else "DIFFERENT"
        print(f"  {k:15} MRZ={m[k]:12} Java={d.get(k)}  {same}")
    print("\nNow compare these with the printed page by eye.")

if __name__ == "__main__":
    main()