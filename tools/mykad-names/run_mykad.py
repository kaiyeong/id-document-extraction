#!/usr/bin/env python3
"""
Check MyKad names on invented test cards.   python3 mykad-names/run_mykad.py   (from the repo root)
  OK    number and full name are both correct (SPACING means only the spaces differ)
  WEAK  sent to review or refused, with a missing, incomplete or wrong name
  FAIL  accepted with a wrong name or number
"""
import glob, json, os, subprocess
URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")
HERE = os.path.dirname(os.path.abspath(__file__))
TRUTH = json.load(open(os.path.join(HERE, "expected.json")))

def load_token():
    tok = os.environ.get("DOCUMENT_API_TOKEN", "")
    if not tok and os.path.exists(".env"):
        for line in open(".env"):
            if line.strip().startswith("DOCUMENT_API_TOKEN="):
                tok = line.strip().split("=", 1)[1].strip().strip("\"'")
    return tok

def norm(s):
    return " ".join((s or "").upper().split())

def main():
    token, total = load_token(), {"OK": 0, "WEAK": 0, "FAIL": 0}
    os.makedirs(os.path.join(HERE, "out"), exist_ok=True)
    for f in sorted(glob.glob(os.path.join(HERE, "images", "*.jpg"))):
        base = os.path.basename(f)
        want = TRUTH[base.split("__")[0]]
        cmd = ["curl", "-s", "-X", "POST", URL, "-F", f"file=@{f}", "-F", "debug=true", "-w", "\n%{http_code}"]
        if token:
            cmd += ["-H", f"X-API-Token: {token}"]
        body, _, code = subprocess.run(cmd, capture_output=True, text=True).stdout.rpartition("\n")
        try:
            j = json.loads(body)
        except ValueError:
            j = {}
        with open(os.path.join(HERE, "out", base + ".json"), "w") as h:
            json.dump(j, h, indent=2, ensure_ascii=False)
        d = j.get("document") or {}
        v = d.get("validation") or {}
        if not d:
            verdict = "WEAK" if code == "422" else "FAIL"
            detail = str((j.get("error") or {}).get("code") or "no JSON")
        else:
            name, status = norm(d.get("fullName")), v.get("status")
            letters = name.replace(" ", "") == want["fullName"].replace(" ", "")
            good = letters and d.get("documentNumber") == want["documentNumber"]
            verdict = "OK" if good else "FAIL" if status == "ACCEPTED" else "WEAK"
            detail = f"{status}  name={name or None}"
            if not good:
                detail += f"  want={want['fullName']}  number={d.get('documentNumber')}"
            elif name != want["fullName"]:
                detail += "  SPACING"
            detail += "  reasons=" + (",".join(v.get("reasons") or []) or "-")
        total[verdict] += 1
        print(f"{verdict:5} {base:34} {code} {detail}")
    print("\n" + ", ".join(f"{k}: {n}" for k, n in total.items()))

if __name__ == "__main__":
    main()
