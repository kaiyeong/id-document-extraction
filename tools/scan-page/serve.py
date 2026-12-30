#!/usr/bin/env python3
"""
Local test page: scan a passport or ID with the camera and see what the service returns.
For testing only. Never deploy it. Nothing is saved.

    python3 tools/scan-page/serve.py          this computer only
    python3 tools/scan-page/serve.py --lan    also phones on the same Wi-Fi (HTTPS)

Run from the repo root: the API token is read from .env (or DOCUMENT_API_TOKEN) and
stays in this script; it is never sent to the browser. Uses the standard library only,
plus openssl for --lan.
"""
import argparse, hmac, json, os, secrets, shutil, socket, ssl, subprocess, sys, tempfile
import urllib.error, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
URL = os.environ.get("DOC_URL", "http://localhost:8080/api/v1/documents/extract")
MAX_BODY = 12 * 1024 * 1024
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))

def load_token():
    tok = os.environ.get("DOCUMENT_API_TOKEN", "")
    if not tok and os.path.exists(".env"):
        for line in open(".env"):
            if line.strip().startswith("DOCUMENT_API_TOKEN="):
                tok = line.strip().split("=", 1)[1].strip().strip("\"'")
    return tok

def lan_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("192.0.2.1", 9))  # sends nothing; only picks the outgoing address
        return s.getsockname()[0]
    finally:
        s.close()

def make_cert(folder, ip):
    conf, cert, key = (os.path.join(folder, n) for n in ("c.cnf", "cert.pem", "key.pem"))
    with open(conf, "w") as f:
        f.write("[req]\ndistinguished_name=dn\nx509_extensions=ext\nprompt=no\n[dn]\nCN=scan-page test\n"
                f"[ext]\nsubjectAltName=IP:{ip},DNS:localhost\n")
    subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "7",
                    "-config", conf, "-keyout", key, "-out", cert], check=True, capture_output=True)
    return cert, key

class Server(ThreadingHTTPServer):
    daemon_threads = True

    def handle_error(self, request, client_address):
        # Phones drop the connection while showing the certificate warning. That is normal.
        if not isinstance(sys.exc_info()[1], (ssl.SSLError, ConnectionError, TimeoutError)):
            super().handle_error(request, client_address)

class Handler(BaseHTTPRequestHandler):
    token, code, hosts = "", "", set()
    timeout = 60

    def reply(self, status, body, ctype="application/json"):
        if isinstance(body, dict):
            body = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(body)

    def fail(self, status, code, message):
        self.close_connection = True
        self.reply(status, {"success": False, "error": {"code": code, "message": message}})

    def allowed(self, given):
        host = self.headers.get("Host", "").rsplit(":", 1)[0]
        return host in self.hosts and hmac.compare_digest(given.encode(), self.code.encode())

    def do_GET(self):
        path, _, query = self.path.partition("?")
        if path != "/":
            return self.fail(404, "NOT_FOUND", "No such page.")
        if not self.allowed(query[2:] if query.startswith("k=") else ""):
            return self.fail(403, "WRONG_LINK", "Open the exact link printed in the terminal.")
        with open(os.path.join(HERE, "index.html"), "rb") as f:
            self.reply(200, f.read(), "text/html; charset=utf-8")

    def do_POST(self):
        # The custom header stops other websites from posting to this server.
        if self.path != "/extract" or not self.allowed(self.headers.get("X-Scan-Code", "")):
            return self.fail(403, "WRONG_LINK", "Open the exact link printed in the terminal.")
        try:
            size = int(self.headers.get("Content-Length", ""))
        except ValueError:
            return self.fail(411, "INVALID_REQUEST", "Missing length.")
        if not 0 < size <= MAX_BODY:
            return self.fail(413, "IMAGE_TOO_LARGE", "The image is empty or over 12 MB.")
        headers = {"Content-Type": self.headers.get("Content-Type", "")}
        if self.token:
            headers["X-API-Token"] = self.token
        req = urllib.request.Request(URL, data=self.rfile.read(size), headers=headers)
        try:
            with OPENER.open(req, timeout=45) as r:
                self.reply(r.status, r.read())
        except urllib.error.HTTPError as e:
            self.reply(e.code, e.read())
        except (urllib.error.URLError, OSError):
            self.fail(502, "SERVICE_NOT_REACHABLE", "The document service did not answer. Is Docker running?")

    def log_message(self, *args):
        pass  # no request logging

def main():
    ap = argparse.ArgumentParser(description="Camera test page (testing only)")
    ap.add_argument("--lan", action="store_true", help="allow phones on the same Wi-Fi, over HTTPS")
    ap.add_argument("--port", type=int, default=8090)
    a = ap.parse_args()
    Handler.token, Handler.code = load_token(), secrets.token_urlsafe(12)
    Handler.hosts = {"localhost", "127.0.0.1"}
    if not Handler.token:
        print("Warning: DOCUMENT_API_TOKEN not found. Run this from the repo root.")
    ip = lan_ip() if a.lan else "127.0.0.1"
    server = Server((ip, a.port), Handler)
    folder = None
    try:
        if a.lan:
            Handler.hosts.add(ip)
            folder = tempfile.mkdtemp()
            cert, key = make_cert(folder, ip)
            ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.load_cert_chain(cert, key)
            server.socket = ctx.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
            print(f"Open on your phone (same Wi-Fi):\n  https://{ip}:{a.port}/?k={Handler.code}")
            print("The browser will warn about the certificate. That is expected for this test page.")
        else:
            print(f"Open:\n  http://localhost:{a.port}/?k={Handler.code}")
        print("Press Ctrl+C to stop.", flush=True)
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nStopped.")
    finally:
        server.server_close()
        if folder:
            shutil.rmtree(folder, ignore_errors=True)

if __name__ == "__main__":
    main()
