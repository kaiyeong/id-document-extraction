#!/usr/bin/env python3
"""
Send unseen images and compare each result with the known answer.

    python3 mrz-holdout/run_holdout.py

Run from the repo root. Synthetic and specimen data only.
  OK    every required field is correct and the status is allowed
  WEAK  nothing wrong was returned, but fields are missing or the image was refused
  FAIL  a wrong value was returned, or the status is not allowed
"""
import glob, json, os, subprocess

URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")
HERE = os.path.dirname(os.path.abspath(__file__))
KEYS = ["documentNumber", "nationality", "dateOfBirth", "gender", "expiryDate", "lastName", "firstName"]
MYS = ["K01234567", "MYS", "1990-03-15", "M", "2033-09-14"]
TRUTH = {  # prefix: (values in KEYS order, statuses allowed)
    "mys_": (MYS + ["TAN", "JOHN"], {"ACCEPTED", "REVIEW_REQUIRED"}),
    "aut_": (["AP1234567", "AUT", "2000-12-31", "F", "2033-11-30", "SPECIMEN", "MARIA"], {"ACCEPTED", "REVIEW_REQUIRED"}),
    "kor_": (["M123A4567", "KOR", "1987-02-01", "F", "2030-08-15", "HONG", "GILSOON"], {"REVIEW_REQUIRED"}),
    "name_nosep_": (MYS + ["TAN", "JOHN"], {"REVIEW_REQUIRED"}),
    "name_onefiller_": (MYS + ["TAN", "JOHN"], {"REVIEW_REQUIRED"}),
    "name_single_": (MYS + ["SUKARNO", None], {"ACCEPTED", "REVIEW_REQUIRED"}),
}

def load_token():
    tok = os.environ.get("DOCUMENT_API_TOKEN", "")
    if not tok and os.path.exists(".env"):
        for line in open(".env"):
            if line.strip().startswith("DOCUMENT_API_TOKEN="):
                tok = line.strip().split("=", 1)[1].strip().strip("\"'")
    return tok

def main():
    token, total = load_token(), {"OK": 0, "WEAK": 0, "FAIL": 0}
    os.makedirs(os.path.join(HERE, "out"), exist_ok=True)
    for f in sorted(glob.glob(os.path.join(HERE, "images", "*"))):
        name = os.path.basename(f)
        want, allowed = next(v for k, v in TRUTH.items() if name.startswith(k))
        cmd = ["curl", "-s", "-X", "POST", URL, "-F", f"file=@{f}", "-F", "debug=true", "-w", "\n%{http_code}"]
        if token:
            cmd += ["-H", f"X-API-Token: {token}"]
        body, _, code = subprocess.run(cmd, capture_output=True, text=True).stdout.rpartition("\n")
        try:
            j = json.loads(body)
        except ValueError:
            j = {}
        with open(os.path.join(HERE, "out", name + ".json"), "w") as h:
            json.dump(j, h, indent=2, ensure_ascii=False)
        d = j.get("document") or {}
        v = d.get("validation") or {}
        status, notes = v.get("status"), []
        if not d:
            err = (j.get("error") or {}).get("code") or "no JSON"
            verdict, status = ("WEAK" if code == "422" else "FAIL"), err
        else:
            wrong = [f"{k}={d.get(k)!r}, want {w!r}" for k, w in zip(KEYS, want) if d.get(k) and d.get(k) != w]
            missing = [k for k, w in zip(KEYS, want) if w and not d.get(k)]
            if status not in allowed:
                notes.append("status not allowed")
            if wrong:
                notes.append("WRONG " + "; ".join(wrong))
            verdict = "FAIL" if notes else "WEAK" if missing else "OK"
            if missing:
                notes.append("missing " + ",".join(missing))
            notes.append("reasons " + (",".join(v.get("reasons") or []) or "-"))
        total[verdict] += 1
        print(f"{verdict:5} {name:30} {code} {status}  {' | '.join(notes)}")
    print("\n" + ", ".join(f"{k}: {n}" for k, n in total.items()))

if __name__ == "__main__":
    main()
