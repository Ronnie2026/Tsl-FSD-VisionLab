"""Local VisionLab portal with paired Android diagnostic upload."""
import argparse
import base64
import hashlib
import hmac
import io
import ipaddress
import json
import os
import re
import secrets
import sys
import threading
import time
import zipfile
from datetime import datetime
from http.server import ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "vendor"))
sys.path.insert(0, str(ROOT.parent / "replay_eval"))
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.exceptions import InvalidTag
import diagnostics
import server

PORT = 8787
LIMIT = 32 * 1024 * 1024
LOCK = threading.Lock()


def process(data):
    sessions = []
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        entries = archive.infolist()
        if len(entries) > 13 or sum(x.file_size for x in entries) > LIMIT:
            raise ValueError("oversize")
        for item in entries:
            if not item.filename.endswith(".jsonl"):
                continue
            lines = archive.read(item).splitlines()
            if not lines:
                continue
            head = json.loads(lines[0])
            if head.get("kind") != "recognition":
                continue
            summary, _ = diagnostics.analyze(iter(lines))
            if summary["frames"]:
                rows = [json.loads(line) for line in lines[1:]]
                sessions.append(dict(head=head, frames=[r for r in rows if r["type"] == "frame"],
                                     summary=summary))
    if not sessions:
        raise ValueError("no recognition")
    sessions.sort(key=lambda s: s["head"]["created_ms"], reverse=True)
    return sessions


def save_report(folder, key, sessions):
    payload = json.dumps(sessions, allow_nan=False, separators=(",", ":")).replace("<", r"\u003c")
    uid = hmac.digest(key, b"report-v1" + payload.encode(), "sha256").hex()[:48]
    path = folder / (uid + ".html")
    if not path.exists():
        html = (server.WEB_DIR / "report.html").read_text("utf8").replace("SEED_DATA", payload)
        temp = path.with_suffix(".tmp")
        temp.write_text(html, encoding="utf8")
        temp.replace(path)
    else:
        path.touch()
    for old in recent(folder)[20:]:
        old.unlink(missing_ok=True)
    return uid


def recent(folder):
    return sorted(folder.glob("*.html"), key=lambda p: p.stat().st_mtime, reverse=True)


def handler(address, key, folder):
    class Portal(server.make_handler(PORT)):
        timeout = 20

        def valid(self):
            host = self.headers.get("Host")
            bound = self.server.server_address[0]
            self.local = bound == "127.0.0.1" and self.client_address[0] == bound
            return (host == f"{bound}:{PORT}" or (self.local and host == f"localhost:{PORT}")) and (
                self.headers.get("Origin") in (None, f"http://{host}"))

        def send_data(self, body, mime="text/html; charset=utf-8", code=200):
            self.send_response(code)
            self.send_header("Content-Type", mime)
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_OPTIONS(self):
            self.send_error(405)

        def do_GET(self):
            if not self.valid():
                return self.send_error(403)
            path = self.path.split("?")[0]
            if re.fullmatch(r"/r/[a-f0-9]{48}", path):
                try:
                    body = (folder / (path[3:] + ".html")).read_bytes()
                except FileNotFoundError:
                    return self.send_error(404)
                nonce = secrets.token_hex(16)
                self.send_response(200)
                self.send_header("Content-Security-Policy",
                                 f"default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-{nonce}'; frame-ancestors 'none'")
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Cache-Control", "no-store")
                self.send_header("Referrer-Policy", "no-referrer")
                self.end_headers()
                return self.wfile.write(body.replace(b"<script>", f'<script nonce="{nonce}">'.encode(), 1))
            if path == "/api/latest-labels":
                return self.send_data(json.dumps(server.load_latest_labels()).encode(), "application/json")
            if not self.local:
                return self.send_error(403)
            if path in ("/", "/analysis"):
                items = "".join(
                    f'<a class="row" href="/r/{p.stem}"><b>识别对照报告</b>'
                    f'<time>{datetime.fromtimestamp(p.stat().st_mtime):%Y-%m-%d　%H:%M:%S}</time>查看 →</a>'
                    for p in recent(folder) if re.fullmatch("[a-f0-9]{48}", p.stem))
                page = (server.WEB_DIR / "portal.html").read_text("utf8")
                return self.send_data(page.replace("LAN_HOST", address).replace(
                    "REPORT_ROWS", items or "<p>暂无报告。请在手机设置中点击「同步到电脑」。</p>").encode())
            if path == "/mark":
                self.path = "/index.html"
            super().do_GET()

        def do_POST(self):
            if not self.valid() or self.headers.get("Transfer-Encoding"):
                return self.send_error(403)
            try:
                length = int(self.headers["Content-Length"])
                if not 0 < length <= LIMIT:
                    raise ValueError
            except (ValueError, TypeError):
                return self.send_error(413)
            if self.path != "/api/sync":
                if self.local and self.headers.get("Origin") and (
                        self.path == "/api/publish" or self.path.startswith("/api/detect-frame?")):
                    return super().do_POST()
                return self.send_error(403)
            if not LOCK.acquire(False):
                return self.send_error(429)
            try:
                data = self.rfile.read(length)
                nonce = data[:12]
                try:
                    raw = AESGCM(key).decrypt(nonce, data[12:], b"visionlab-sync-v1")
                except (InvalidTag, ValueError):
                    return self.send_error(403)
                try:
                    sessions = process(raw)
                    uid = save_report(folder, key, sessions).encode()
                except (ValueError, TypeError, KeyError, AttributeError, zipfile.BadZipFile):
                    return self.send_error(422)
                signature = hmac.digest(key, nonce + uid, "sha256")
                self.send_data(uid + b"." + base64.urlsafe_b64encode(signature), "text/plain")
            finally:
                LOCK.release()
    return Portal


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ip", required=True)
    args = parser.parse_args()
    address = str(ipaddress.IPv4Address(args.ip))
    if not server._is_rfc1918(address):
        parser.error("Provide a private LAN IPv4 address")
    server.detect_lan_ip = lambda: address
    data = Path(os.environ["LOCALAPPDATA"]) / "VisionLab" / "Data"
    folder = data / "reports"
    folder.mkdir(parents=True, exist_ok=True)
    server.PUBLISHED_DIR = data
    server.PUBLISHED_FILE = data / "latest_labels.json"
    pair = data / "lan-pair"
    key = base64.urlsafe_b64decode(pair.read_text().split("#")[1]) if pair.exists() else secrets.token_bytes(32)
    pair.write_text(f"{address}:{PORT}#" + base64.urlsafe_b64encode(key).decode())
    app = handler(address, key, folder)
    with ThreadingHTTPServer(("127.0.0.1", PORT), app) as local:
        threading.Thread(target=local.serve_forever, daemon=True).start()
        while True:
            try:
                with ThreadingHTTPServer((address, PORT), app) as lan:
                    lan.serve_forever()
            except OSError:
                time.sleep(10)


if __name__ == "__main__":
    main()
