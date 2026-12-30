#!/usr/bin/env python3
"""
Malaysian-style passports whose holder has no surname. All data is invented.

    python3 tools/mys-passport-names/run_names.py      (from the repo root)

  OK    every value is correct and the status is allowed
  WEAK  nothing wrong was returned, but something is missing or the image was refused
  FAIL  a wrong value, a surname that was made up, or ACCEPTED without a confirmed name
"""
import glob, json, os, subprocess
URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")
HERE = os.path.dirname(os.path.abspath(__file__))
TRUTH = json.load(open(os.path.join(HERE, "expected.json")))
MUST_REVIEW = {"mismatch", "no_printed_name"}

def load_token():
    tok = os.environ.get("DOCUMENT_API_TOKEN", "")
    if not tok and os.path.exists(".env"):
        for line in open(".env"):
            if line.strip().startswith("DOCUMENT_API_TOKEN="):
                tok = line.strip().split("=", 1)[1].strip().strip("\"'")
    return tok

def letters(s):
    return "".join(c for c in (s or "").upper() if c.isalpha())

def main():
    token, total = load_token(), {"OK": 0, "WEAK": 0, "FAIL": 0}
    os.makedirs(os.path.join(HERE, "out"), exist_ok=True)
    for f in sorted(glob.glob(os.path.join(HERE, "images", "*.jpg"))):
        base, kind = os.path.basename(f), os.path.basename(f).split("__")[0]
        want = TRUTH[kind]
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
        status, wrong, missing = v.get("status"), [], []
        if not d:
            verdict, status = ("WEAK" if code == "422" else "FAIL"), (j.get("error") or {}).get("code") or "no JSON"
        else:
            for k, w in want.items():
                got = d.get(k)
                if k == "fullName":
                    if got and w and letters(got) != letters(w) and kind != "mismatch":
                        wrong.append(f"fullName={got!r}")
                    elif not got and w and kind != "mismatch":
                        missing.append(k)
                elif got is None:
                    missing.append(k)
                elif got != w:
                    wrong.append(f"{k}={got!r}, want {w!r}")
            for k in ("lastName", "firstName"):
                if d.get(k):
                    wrong.append(f"{k}={d[k]!r}, but no surname split is printed")
            if status == "ACCEPTED" and kind in MUST_REVIEW:
                wrong.append("ACCEPTED without a confirmed name")
            verdict = "FAIL" if wrong else "WEAK" if missing else "OK"
        total[verdict] += 1
        notes = wrong + (["missing " + ",".join(missing)] if missing else []) + ["reasons " + (",".join(v.get("reasons") or []) or "-")]
        print(f"{verdict:5} {base:30} {code} {status}  name={d.get('fullName')}  " + " | ".join(notes))
    print("\n" + ", ".join(f"{k}: {n}" for k, n in total.items()))

if __name__ == "__main__":
    main()
