#!/usr/bin/env python3
"""
Cold-start test for the OCR container: for each image it restarts the OCR service,
waits until it is healthy, sends the image through the Java API and reports whether
the container survived and how much memory it used.

Usage (project root, next to docker-compose.dev.yml):
    python3 cold_start_test.py samples/korea_datapage.png samples/korea_toppage.png
    python3 cold_start_test.py samples/Identity_Page_South_Korea_New_Passport.jpg \
        --warm samples/synthetic_passport_mys_valid.png     # send a normal passport first

Memory is sampled about every second with `docker stats`, so a very short spike can
be missed; a container that dies shows up as extra restarts. Uses only the standard
library, curl and docker. Reads DOCUMENT_API_TOKEN from .env or the environment.
"""
import argparse, json, os, re, subprocess, sys, threading, time

def sh(cmd):
    return subprocess.run(cmd, capture_output=True, text=True)

def load_env():
    env = dict(os.environ)
    if os.path.exists(".env"):
        for line in open(".env"):
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                env.setdefault(k.strip(), v.strip().strip('"').strip("'"))
    return env

def mib(text):
    m = re.match(r"\s*([\d.]+)\s*([KMG]i?B)", text or "", re.I)
    if not m:
        return None
    return float(m.group(1)) * {"KIB": 1 / 1024, "KB": 1 / 1024, "MIB": 1, "MB": 1, "GIB": 1024, "GB": 1024}[m.group(2).upper()]

def post(url, token, img):
    cmd = ["curl", "-s", "-X", "POST", url, "-F", f"file=@{img}", "-w", "\n%{http_code}"]
    if token:
        cmd[5:5] = ["-H", f"X-API-Token: {token}"]
    out = sh(cmd).stdout
    body, _, code = out.rpartition("\n")
    try:
        return int(code), body
    except ValueError:
        return 0, out

class Sampler(threading.Thread):
    def __init__(self, cid):
        super().__init__(daemon=True)
        self.cid, self.running, self.samples = cid, True, []
    def run(self):
        while self.running:
            out = sh(["docker", "stats", "--no-stream", "--format", "{{.MemUsage}}", self.cid]).stdout.split("/")[0]
            v = mib(out)
            if v is not None:
                self.samples.append(v)
            time.sleep(0.5)

def describe(code, body):
    try:
        j = json.loads(body)
    except ValueError:
        return f"HTTP {code} (no JSON)"
    if isinstance(j, dict) and "document" in j:
        v = j["document"].get("validation", {})
        return f"HTTP {code} status={v.get('status')} reasons={v.get('reasons')}"
    err = (j.get("error") or {}) if isinstance(j, dict) else {}
    return f"HTTP {code} error={err.get('code')}"

def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("images", nargs="+")
    p.add_argument("--compose-file", default="docker-compose.dev.yml")
    p.add_argument("--service", default="paddleocr")
    p.add_argument("--url", default="http://localhost:8080/api/v1/documents/extract")
    p.add_argument("--warm", help="image to send first, after the restart, before the test image")
    p.add_argument("--timeout", type=int, default=240, help="seconds to wait for healthy")
    a = p.parse_args()
    compose = ["docker", "compose", "-f", a.compose_file]
    token = load_env().get("DOCUMENT_API_TOKEN", "")
    cid = sh(compose + ["ps", "-q", a.service]).stdout.strip()
    if not cid:
        sys.exit("OCR container not found (is the stack running?)")
    for img in a.images + ([a.warm] if a.warm else []):
        if not os.path.exists(img):
            sys.exit(f"Image not found: {img}")
    print(f"container {cid[:12]} | warm-up image: {a.warm or 'none'}\n")
    for img in a.images:
        print(f"== {img}")
        sh(compose + ["restart", a.service])
        t0, healthy = time.time(), False
        while time.time() - t0 < a.timeout:
            if sh(["docker", "inspect", cid, "--format", "{{.State.Health.Status}}"]).stdout.strip() == "healthy":
                healthy = True
                break
            time.sleep(2)
        if not healthy:
            print(f"   FAIL: not healthy after {a.timeout}s\n")
            continue
        if a.warm:
            wc, wb = post(a.url, token, a.warm)
            print(f"   warm-up {a.warm}: {describe(wc, wb)}")
        before = int(sh(["docker", "inspect", cid, "--format", "{{.RestartCount}}"]).stdout.strip() or 0)
        s = Sampler(cid)
        s.start()
        time.sleep(1.5)
        t1 = time.time()
        code, body = post(a.url, token, img)
        took = time.time() - t1
        time.sleep(2)
        s.running = False
        s.join(timeout=5)
        after = int(sh(["docker", "inspect", cid, "--format", "{{.RestartCount}}"]).stdout.strip() or 0)
        idle = f"{s.samples[0]:.0f}" if s.samples else "?"
        peak = f"{max(s.samples):.0f}" if s.samples else "?"
        crashed = after > before
        print(f"   {describe(code, body)} in {took:.1f}s")
        print(f"   memory: idle ~{idle} MiB, peak ~{peak} MiB (sampled)")
        print(f"   container restarts during the request: {after - before}" + ("   <-- the OCR container died" if crashed else ""))
        print()

if __name__ == "__main__":
    main()