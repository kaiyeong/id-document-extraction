#!/usr/bin/env python3
"""
Phase 3 approval checks 9-11 for the QikRes ID extraction dev stack.

Run from the project root (next to docker-compose.dev.yml):
    python3 phase3_checks.py
    python3 phase3_checks.py --with-restart      # also stops/starts the OCR container

Check 9  privacy   : logs contain no sample personal data, no leftover temp images,
                     debug output is off by default, .env/real IDs are not tracked by git
Check 10 limits    : memory limit and shm size of the containers vs the observed peak
Check 11 regression: auth cases, bad files, error shapes, Python down/recovery (opt-in)

Tokens come from .env (DOCUMENT_API_TOKEN) or the environment. Uses only the
standard library, curl, docker and git. Sends your sample image to the local API.
"""
import argparse, json, os, subprocess, sys, tempfile, time

COUNTS = {"PASS": 0, "FAIL": 0, "WARN": 0, "INFO": 0}

def rec(status, name, detail=""):
    COUNTS[status] += 1
    print(f"[{status}] {name}" + (f" -- {detail}" if detail else ""))

def sh(cmd, **kw):
    return subprocess.run(cmd, capture_output=True, text=True, **kw)

def load_env():
    env = dict(os.environ)
    if os.path.exists(".env"):
        for line in open(".env"):
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                env.setdefault(k.strip(), v.strip().strip('"').strip("'"))
    return env

def http(method, url, headers=None, file=None):
    cmd = ["curl", "-s", "-X", method, url]
    for h in headers or []:
        cmd += ["-H", h]
    if file:
        cmd += ["-F", f"file=@{file}"]
    cmd += ["-w", "\n%{http_code}"]
    out = sh(cmd).stdout
    body, _, code = out.rpartition("\n")
    try:
        return int(code), body
    except ValueError:
        return 0, out

def as_json(body):
    try:
        return json.loads(body)
    except ValueError:
        return None

def err_code(body):
    j = as_json(body)
    return (j or {}).get("error", {}).get("code") if isinstance(j, dict) else None

# ------------------------------------------------------------------ check 11
def check_auth(a, url, base, token, sample):
    print("\n== Check 11a: authentication ==")
    code, _ = http("GET", base + "/health")
    rec("PASS" if code == 200 else "FAIL", "health endpoint open without a token", f"HTTP {code}")
    if not token:
        rec("WARN", "API token is EMPTY, so authentication is disabled", "set DOCUMENT_API_TOKEN in .env and recreate the container")
        return
    code, body = http("POST", url, [], sample)
    rec("PASS" if code == 401 else "FAIL", "no token is rejected", f"HTTP {code} code={err_code(body)}")
    code, body = http("POST", url, ["X-API-Token: wrong-token"], sample)
    rec("PASS" if code == 401 else "FAIL", "wrong token is rejected", f"HTTP {code} code={err_code(body)}")
    code, body = http("POST", url, [f"X-API-Token: {token}"], sample)
    ok = code == 200 and (as_json(body) or {}).get("success") is True
    rec("PASS" if ok else "FAIL", "correct X-API-Token is accepted", f"HTTP {code}")
    code, body = http("POST", url, [f"Authorization: Bearer {token}"], sample)
    rec("PASS" if code == 200 else "FAIL", "correct Bearer token is accepted", f"HTTP {code}")

def check_bad_inputs(a, url, token):
    print("\n== Check 11b: bad inputs give structured 4xx errors ==")
    hdr = [f"X-API-Token: {token}"] if token else []
    tmp = tempfile.mkdtemp()
    fake = os.path.join(tmp, "fake.jpg");  open(fake, "w").write("this is not an image")
    empty = os.path.join(tmp, "empty.jpg"); open(empty, "wb").close()
    big = os.path.join(tmp, "big.jpg");    open(big, "wb").write(os.urandom((a.max_mb + 1) * 1024 * 1024))
    cases = [("text file renamed .jpg", fake, {"INVALID_IMAGE"}),
             ("empty file", empty, {"INVALID_IMAGE", "INVALID_REQUEST"}),
             (f"file over {a.max_mb} MB", big, {"IMAGE_TOO_LARGE"}),
             ("request with no file", None, {"INVALID_REQUEST"})]
    for name, f, expected in cases:
        code, body = http("POST", url, hdr, f)
        code_name = err_code(body)
        good = 400 <= code < 500 and code_name in expected
        detail = f"HTTP {code} code={code_name}"
        if code >= 500:
            detail += " (server error, must be a 4xx)"
        elif as_json(body) is None:
            detail += " (response is not JSON)"
        rec("PASS" if good else "FAIL", name, detail)
    for f in (fake, empty, big):
        os.remove(f)
    os.rmdir(tmp)

def check_recovery(a, url, base, token, sample):
    print("\n== Check 11c: OCR service down and recovery ==")
    hdr = [f"X-API-Token: {token}"] if token else []
    compose = ["docker", "compose", "-f", a.compose_file]
    try:
        sh(compose + ["stop", a.python_service])
        t0 = time.time()
        code, body = http("POST", url, hdr, sample)
        took = time.time() - t0
        name = err_code(body)
        # 503 PROVIDER_UNAVAILABLE (connection refused) or 504 PROVIDER_TIMEOUT (no answer) are both clear errors
        good = (code, name) in ((503, "PROVIDER_UNAVAILABLE"), (504, "PROVIDER_TIMEOUT"))
        rec("PASS" if good else "FAIL", "OCR down gives a clear provider error",
            f"HTTP {code} code={name} after {took:.1f}s")
        code, _ = http("GET", base + "/health")
        rec("PASS" if code == 200 else "FAIL", "Java health stays up while OCR is down", f"HTTP {code}")
    finally:
        sh(compose + ["start", a.python_service])
    start = time.time(); recovered = False
    while time.time() - start < a.recovery_timeout:
        code, body = http("POST", url, hdr, sample)
        if code == 200:
            recovered = True; break
        time.sleep(5)
    rec("PASS" if recovered else "FAIL", "Java recovers without a restart",
        f"{int(time.time() - start)}s after the OCR container was started")

# ------------------------------------------------------------------ check 9
def check_debug_off(a, url, token, sample):
    print("\n== Check 9a: raw OCR is hidden by default ==")
    hdr = [f"X-API-Token: {token}"] if token else []
    code, body = http("POST", url, hdr, sample)
    j = as_json(body)
    if code != 200 or not isinstance(j, dict):
        rec("FAIL", "could not get a normal response", f"HTTP {code}"); return
    leaked = [k for k in ("rawTextBlocks", "mrzCandidates") if k in j]
    if "rawLines" in (j.get("document", {}).get("mrz") or {}):
        leaked.append("document.mrz.rawLines")
    rec("PASS" if not leaked else "FAIL", "debug keys absent from the default response",
        "none present" if not leaked else "present: " + ", ".join(leaked))

def check_logs(a):
    print("\n== Check 9b: logs contain no sample personal data ==")
    compose = ["docker", "compose", "-f", a.compose_file]
    needles = [s.strip().lower() for s in a.sensitive.split(",") if s.strip()]
    for svc in (a.java_service, a.python_service):
        out = sh(compose + ["logs", "--no-color", "--no-log-prefix", svc]).stdout
        if not out:
            out = sh(compose + ["logs", "--no-color", svc]).stdout
        lines = out.splitlines()
        hits = [(n, l) for l in lines for n in needles if n in l.lower()]
        if hits:
            rec("FAIL", f"{svc} logs", f"{len(hits)} line(s) contain sample data, e.g. '{hits[0][0]}' in: {hits[0][1][:110]}")
        else:
            rec("PASS", f"{svc} logs", f"{len(lines)} lines checked for {len(needles)} sample values")

def check_temp(a):
    print("\n== Check 9c: no leftover uploaded images ==")
    compose = ["docker", "compose", "-f", a.compose_file]
    find = ("find /tmp /usr/local/tomcat/temp /usr/local/tomcat/work -type f "
            r"\( -iname '*.jpg' -o -iname '*.jpeg' -o -iname '*.png' -o -iname 'upload_*' -o -iname '*.upload' \) "
            "2>/dev/null | head -20")
    for svc in (a.java_service, a.python_service):
        out = sh(compose + ["exec", "-T", svc, "sh", "-c", find]).stdout.strip()
        rec("PASS" if not out else "FAIL", f"{svc}: temp directories", "clean" if not out else "found: " + out.replace("\n", ", "))

def check_git(a):
    print("\n== Check 9d: git hygiene ==")
    if sh(["git", "rev-parse", "--is-inside-work-tree"]).returncode != 0:
        rec("INFO", "not a git repository", "skipped"); return
    tracked_env = sh(["git", "ls-files", ".env"]).stdout.strip()
    rec("FAIL" if tracked_env else "PASS", ".env (tokens) is not tracked by git")
    imgs = [f for f in sh(["git", "ls-files"]).stdout.splitlines() if f.lower().endswith((".jpg", ".jpeg", ".png"))]
    ok_names = ("synthetic", "blank", "not_a_document")
    odd = [f for f in imgs if not any(k in os.path.basename(f).lower() for k in ok_names)]
    rec("PASS" if not odd else "WARN", "tracked images look synthetic",
        f"{len(imgs)} tracked" + ("" if not odd else "; review these (real IDs must never be committed): " + ", ".join(odd)))

# ------------------------------------------------------------------ check 10
def human(n):
    return f"{n / 1024 ** 3:.2f} GiB"

def check_limits(a):
    print("\n== Check 10: container limits ==")
    compose = ["docker", "compose", "-f", a.compose_file]
    vm = sh(["docker", "info", "--format", "{{.MemTotal}}"]).stdout.strip()
    vm = int(vm) if vm.isdigit() else 0
    rec("INFO", "Docker VM memory", human(vm) if vm else "unknown")
    for svc in (a.python_service, a.java_service):
        cid = sh(compose + ["ps", "-q", svc]).stdout.strip()
        if not cid:
            rec("FAIL", f"{svc}", "container not found (is the stack running?)"); continue
        fmt = "{{.HostConfig.Memory}} {{.HostConfig.ShmSize}} {{.State.OOMKilled}} {{.RestartCount}}"
        parts = sh(["docker", "inspect", cid, "--format", fmt]).stdout.split()
        if len(parts) != 4:
            rec("FAIL", f"{svc}", "could not read container settings"); continue
        mem, shm, oom, restarts = int(parts[0]), int(parts[1]), parts[2], parts[3]
        rec("INFO", f"{svc} state", f"OOMKilled={oom} restarts={restarts}")
        if svc != a.python_service:
            rec("INFO", f"{svc} memory limit", "none set" if mem == 0 else human(mem)); continue
        peak = a.peak_mib * 1024 ** 2
        if mem == 0:
            rec("WARN", "OCR memory limit", "none set; a runaway process can starve the Java container")
        elif mem < peak * 1.2:
            rec("FAIL", "OCR memory limit", f"{human(mem)} is too close to the observed peak ({a.peak_mib} MiB)")
        elif vm and mem >= vm:
            rec("WARN", "OCR memory limit", f"{human(mem)} is not below the Docker VM memory ({human(vm)})")
        else:
            rec("PASS", "OCR memory limit", f"{human(mem)} (peak {a.peak_mib} MiB, VM {human(vm) if vm else '?'})")
        rec("PASS" if shm >= 256 * 1024 ** 2 else "WARN", "OCR shared memory (shm_size)",
            f"{shm // 1024 ** 2} MiB" + ("" if shm >= 256 * 1024 ** 2 else " (Docker default is 64 MiB; set shm_size explicitly)"))

def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--compose-file", default="docker-compose.dev.yml")
    p.add_argument("--java-service", default="document-service")
    p.add_argument("--python-service", default="paddleocr")
    p.add_argument("--url", default="http://localhost:8080/api/v1/documents/extract")
    p.add_argument("--image", default="samples/synthetic_passport_mys_valid.png")
    p.add_argument("--max-mb", type=int, default=10, help="document.upload.max-size.mb")
    p.add_argument("--peak-mib", type=int, default=1800, help="observed peak memory of the OCR container")
    p.add_argument("--sensitive", default="ERIKSSON,L898902C3,K01234567,AP1234567,DELA CRUZ,S8076606H,"
                   "1234-5678-9101-1213,850320-14-5124,NURUL AINA,MARTINEZ,JUAN,ZHANG",
                   help="comma-separated sample values that must never appear in logs")
    p.add_argument("--recovery-timeout", type=int, default=240)
    p.add_argument("--with-restart", action="store_true", help="also stop and start the OCR container")
    a = p.parse_args()
    if not os.path.exists(a.image):
        sys.exit(f"Sample image not found: {a.image}")
    token = load_env().get("DOCUMENT_API_TOKEN", "")
    base = a.url.rsplit("/documents/", 1)[0]
    print(f"Sample: {a.image} | API token: {'set' if token else 'EMPTY'} | compose: {a.compose_file}")

    check_auth(a, a.url, base, token, a.image)
    check_bad_inputs(a, a.url, token)
    check_debug_off(a, a.url, token, a.image)
    if a.with_restart:
        check_recovery(a, a.url, base, token, a.image)
    else:
        print("\n(Python-down recovery skipped; add --with-restart to test it)")
    check_logs(a)
    check_temp(a)
    check_git(a)
    check_limits(a)
    print(f"\nSUMMARY: {COUNTS['PASS']} pass, {COUNTS['FAIL']} fail, {COUNTS['WARN']} warn, {COUNTS['INFO']} info")
    sys.exit(1 if COUNTS["FAIL"] else 0)

if __name__ == "__main__":
    main()
