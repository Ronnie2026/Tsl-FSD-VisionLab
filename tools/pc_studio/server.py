#!/usr/bin/env python3
"""Tsl-FSD-VisionLab PC 端标注工作台 + 局域网自动发现 + 手机扫码拉取服务。"""

import argparse
import json
import socket
import subprocess
import sys
import threading
import urllib.parse
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any, Dict, List

from detect_frame import MODELS, detect_frame
from qr_encoder import render_qr_svg

ROOT_DIR = Path(__file__).resolve().parent
REPO_ROOT = ROOT_DIR.parents[1]
WEB_DIR = ROOT_DIR / "web"
PUBLISHED_DIR = ROOT_DIR / "published"
PUBLISHED_FILE = PUBLISHED_DIR / "latest_labels.json"
FALLBACK_SAMPLE = REPO_ROOT / "datasets" / "samples" / "tsl_road_prelabels.json"
FRAME_LIMIT = 512 * 1024
DETECTION_LOCK = threading.Lock()


def _is_rfc1918(ip: str) -> bool:
    parts = ip.split(".")
    if len(parts) != 4:
        return False
    try:
        a, b = int(parts[0]), int(parts[1])
    except ValueError:
        return False
    return a == 192 and b == 168 or a == 10 or (a == 172 and 16 <= b <= 31)


def detect_lan_ip() -> str:
    # 1. 优先通过系统接口列表寻找物理网卡（en0/wlan/eth）的 RFC1918 内网 IP，避开 VPN/TUN（如 198.18.*）
    try:
        import re
        out = subprocess.check_output(["ifconfig"], text=True, stderr=subprocess.DEVNULL, timeout=2)
        current_iface = ""
        candidates = []
        for line in out.splitlines():
            m_iface = re.match(r"^([a-zA-Z0-9._-]+):\s", line)
            if m_iface:
                current_iface = m_iface.group(1).lower()
                continue
            m_inet = re.search(r"\binet\s+(\d+\.\d+\.\d+\.\d+)\b", line)
            if m_inet:
                ip = m_inet.group(1)
                if ip.startswith("127.") or ip.startswith("198.18.") or current_iface.startswith(("utun", "tun", "tap", "lo", "awdl", "llw")):
                    continue
                if _is_rfc1918(ip):
                    score = 3 if current_iface.startswith(("en", "wlan", "eth")) else 1
                    candidates.append((score, ip))
        if candidates:
            candidates.sort(key=lambda x: x[0], reverse=True)
            return candidates[0][1]
    except Exception:
        pass

    # 2. Windows：按网卡别名排除 VPN/虚拟接口
    if sys.platform == "win32":
        ip = _windows_lan_ip()
        if ip:
            return ip

    # 3. 跨平台兜底（无 ifconfig 的 Linux / Windows 枚举失败）
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            ip = s.getsockname()[0]
            if ip and not ip.startswith("127.") and not ip.startswith("198.18."):
                return ip
    except OSError:
        pass
    try:
        ip = socket.gethostbyname(socket.gethostname())
        if ip and not ip.startswith("127."):
            return ip
    except OSError:
        pass
    return "127.0.0.1"


def get_subnet_prefix(ip: str) -> str:
    parts = ip.split(".")
    return ".".join(parts[:3]) if len(parts) == 4 else ""


def _windows_lan_ip() -> str:
    # Windows 上 VPN/TUN 虚拟网卡可能持有更低 metric 的默认路由，UDP 探测会误选它；
    # 改为按网卡别名排除虚拟接口后优选 WLAN/以太网。
    try:
        out = subprocess.check_output(
            ["powershell", "-NoProfile", "-Command",
             "[Console]::OutputEncoding=[Text.Encoding]::UTF8; "
             "Get-NetIPAddress -AddressFamily IPv4 | Select-Object IPAddress,InterfaceAlias | ConvertTo-Json -Compress"],
            text=True, encoding="utf-8", stderr=subprocess.DEVNULL, timeout=8)
        items = json.loads(out)
        if isinstance(items, dict):
            items = [items]
        candidates = []
        for item in items:
            ip = item.get("IPAddress", "")
            alias = (item.get("InterfaceAlias") or "").lower()
            if not _is_rfc1918(ip):
                continue
            if any(k in alias for k in ("vethernet", "wsl", "hyper-v", "virtual", "tap", "tailscale",
                                        "clash", "loopback", "bluetooth", "vpn", "tun")):
                continue
            score = 3 if any(k in alias for k in ("wlan", "wi-fi", "ethernet", "以太网")) or alias.startswith("eth") else 1
            candidates.append((score, ip))
        if candidates:
            candidates.sort(key=lambda x: x[0], reverse=True)
            return candidates[0][1]
    except Exception:
        pass
    return ""


def load_latest_labels() -> List[Dict[str, Any]]:
    target = PUBLISHED_FILE if PUBLISHED_FILE.exists() else FALLBACK_SAMPLE
    if not target.exists():
        return []
    try:
        data = json.loads(target.read_text(encoding="utf-8"))
        return data if isinstance(data, list) else []
    except Exception:
        return []


def run_udp_discovery_responder(http_port: int, udp_port: int, stop_event: threading.Event) -> None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.settimeout(1.0)
    try:
        sock.bind(("0.0.0.0", udp_port))
    except OSError as exc:
        print(f"[UDP] 监听 {udp_port} 失败（仅影响局域网广播发现）: {exc}")
        return

    print(f"[UDP] 局域网发现应答已启动: 0.0.0.0:{udp_port}")
    while not stop_event.is_set():
        try:
            data, addr = sock.recvfrom(1024)
        except socket.timeout:
            continue
        except OSError:
            break
        msg = data.decode("utf-8", errors="ignore").strip()
        if "TSL_DISCOVER_PC" in msg:
            lan_ip = detect_lan_ip()
            payload = {
                "app": "Tsl-FSD-VisionLab-PC",
                "lan_ip": lan_ip,
                "port": http_port,
                "subnet": get_subnet_prefix(lan_ip),
                "latest_count": len(load_latest_labels()),
                "labels_url": f"http://{lan_ip}:{http_port}/api/latest-labels",
            }
            try:
                sock.sendto(json.dumps(payload, ensure_ascii=False).encode("utf-8"), addr)
            except OSError:
                pass
    sock.close()


def make_handler(http_port: int):
    class StudioHandler(BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:
            return

        def _send_json(self, code: int, obj: Any) -> None:
            raw = json.dumps(obj, ensure_ascii=False, indent=2).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def do_OPTIONS(self) -> None:
            self.send_response(HTTPStatus.NO_CONTENT)
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
            self.send_header("Access-Control-Allow-Headers", "Content-Type")
            self.end_headers()

        def do_GET(self) -> None:
            parsed = urllib.parse.urlparse(self.path)
            path = parsed.path

            if path == "/" or path == "/index.html":
                raw = (WEB_DIR / "index.html").read_bytes()
                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Cache-Control", "no-cache")
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)
                return

            if path == "/api/info":
                lan_ip = detect_lan_ip()
                labels = load_latest_labels()
                self._send_json(HTTPStatus.OK, {
                    "app": "Tsl-FSD-VisionLab-PC",
                    "lan_ip": lan_ip,
                    "port": http_port,
                    "subnet": get_subnet_prefix(lan_ip),
                    "latest_count": len(labels),
                    "labels_url": f"http://{lan_ip}:{http_port}/api/latest-labels",
                })
                return

            if path == "/api/latest-labels":
                self._send_json(HTTPStatus.OK, load_latest_labels())
                return

            if path == "/api/qr.svg":
                qs = urllib.parse.parse_qs(parsed.query)
                lan_ip = detect_lan_ip()
                default_url = f"http://{lan_ip}:{http_port}/api/latest-labels"
                text = qs.get("data", [default_url])[0]
                svg = render_qr_svg(text, module_px=7, border=4).encode("utf-8")
                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "image/svg+xml; charset=utf-8")
                self.send_header("Cache-Control", "no-store")
                self.send_header("Content-Length", str(len(svg)))
                self.end_headers()
                self.wfile.write(svg)
                return

            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Not found"})

        def _detect(self, parsed) -> None:
            host = self.headers.get("Host")
            origin = self.headers.get("Origin")
            if (self.client_address[0] != "127.0.0.1"
                    or host not in (f"127.0.0.1:{http_port}", f"localhost:{http_port}")
                    or origin not in (None, f"http://{host}")):
                self._send_json(HTTPStatus.FORBIDDEN, {"error": "目标识别请通过本机工作台使用"})
                return
            key = urllib.parse.parse_qs(parsed.query).get("model", ["coco"])[0]
            if key not in MODELS or self.headers.get_content_type() != "image/jpeg":
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": "请选择识别模型并提交 JPEG 视频帧"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= FRAME_LIMIT:
                    raise ValueError
            except ValueError:
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": "视频帧大小超出范围"})
                return
            if not DETECTION_LOCK.acquire(blocking=False):
                self._send_json(HTTPStatus.TOO_MANY_REQUESTS, {"error": "正在识别另一帧"})
                return
            try:
                self.connection.settimeout(5)
                detections = detect_frame(self.rfile.read(length), key)
                self._send_json(HTTPStatus.OK, {"detections": detections})
            except ImportError:
                self._send_json(HTTPStatus.SERVICE_UNAVAILABLE, {"error": "请用安装了 ONNX Runtime 和 Pillow 的 Python 启动工作台"})
            except FileNotFoundError as exc:
                self._send_json(HTTPStatus.SERVICE_UNAVAILABLE, {"error": str(exc)})
            except (OSError, ValueError, SyntaxError) as exc:
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": f"视频帧读取失败：{exc}"})
            except Exception as exc:
                print(f"[YOLO] {exc}")
                self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": "目标识别失败，请查看工作台终端"})
            finally:
                DETECTION_LOCK.release()

        def do_POST(self) -> None:
            parsed = urllib.parse.urlparse(self.path)
            if parsed.path == "/api/detect-frame":
                self._detect(parsed)
                return
            length = int(self.headers.get("Content-Length", "0"))
            body = self.rfile.read(length).decode("utf-8", errors="replace") if length > 0 else ""

            if parsed.path == "/api/publish":
                try:
                    data = json.loads(body)
                    if not isinstance(data, list):
                        raise ValueError("标注数据必须是 JSON 数组")
                    PUBLISHED_DIR.mkdir(parents=True, exist_ok=True)
                    PUBLISHED_FILE.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
                    lan_ip = detect_lan_ip()
                    self._send_json(HTTPStatus.OK, {
                        "ok": True,
                        "count": len(data),
                        "labels_url": f"http://{lan_ip}:{http_port}/api/latest-labels",
                        "saved_to": str(PUBLISHED_FILE),
                    })
                except Exception as exc:
                    self._send_json(HTTPStatus.BAD_REQUEST, {"ok": False, "error": str(exc)})
                return

            self._send_json(HTTPStatus.NOT_FOUND, {"error": "Not found"})

    return StudioHandler


def main() -> None:
    parser = argparse.ArgumentParser(description="Tsl-FSD-VisionLab PC 端标注工作台与局域网同步服务")
    parser.add_argument("--port", type=int, default=8765, help="HTTP 服务端口（默认 8765）")
    parser.add_argument("--udp-port", type=int, default=8766, help="UDP 局域网发现端口（默认 8766）")
    args = parser.parse_args()

    lan_ip = detect_lan_ip()
    stop_event = threading.Event()
    udp_thread = threading.Thread(
        target=run_udp_discovery_responder,
        args=(args.port, args.udp_port, stop_event),
        daemon=True,
    )
    udp_thread.start()

    server = ThreadingHTTPServer(("0.0.0.0", args.port), make_handler(args.port))
    print(f"PC 标注工作台已启动: http://{lan_ip}:{args.port} (本机: http://127.0.0.1:{args.port})")
    print("请在手机 App「标注 -> 从 PC 同步 / 扫码」中自动发现或扫描网页二维码拉取标注。")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n正在关闭 PC 标注工作台...")
    finally:
        stop_event.set()
        server.server_close()


if __name__ == "__main__":
    main()
