#!/usr/bin/env python3
"""Koharu PC Bridge.

Telefon (PanelCeviri) ayni Wi-Fi'dan bu kopruye bir sayfa gorseli yollar; kopru
PC'de acik Koharu'nun yerel MCP sunucusuna (varsayilan 127.0.0.1:7878/mcp)
sirasiyla import -> run(detect, recognize, inpaint) -> wait -> get_page ->
export cagrilarini yapar, tespit kutularini + OCR metnini + temizlenmis sayfayi
geri dondurur ve gecici sayfayi Koharu projesinden siler.

Yalniz Python 3 standart kutuphanesi kullanilir.
"""

import argparse
import atexit
import base64
import json
import os
import socket
import sys
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib import error as urlerror
from urllib import request as urlrequest
from urllib.parse import parse_qs, urlparse

BRIDGE_VERSION = 1
MAX_BODY_BYTES = 64 * 1024 * 1024
MCP_PROTOCOL_VERSION = "2025-06-18"
ALLOWED_STAGES = ("detect", "recognize", "inpaint", "translate")
ALLOWED_MODES = ("clean", "full")
ALLOWED_MIME = {
    "image/png": ".png",
    "image/jpeg": ".jpg",
    "image/webp": ".webp",
}


class BridgeError(Exception):
    """Kopru hatasi: [code] makine-okunur, [status] HTTP kodu."""

    def __init__(self, code, status=500, detail=None):
        super().__init__(code)
        self.code = code
        self.status = status
        self.detail = detail


# --------------------------------------------------------------------------- MCP


def _parse_sse(body):
    """SSE govdesinden JSON-RPC mesajlarini cikarir."""
    messages = []
    data_lines = []
    for line in body.decode("utf-8", "replace").splitlines():
        if line.startswith("data:"):
            data_lines.append(line[5:].lstrip())
        elif line.strip() == "" and data_lines:
            messages.append("\n".join(data_lines))
            data_lines = []
    if data_lines:
        messages.append("\n".join(data_lines))
    out = []
    for message in messages:
        try:
            out.append(json.loads(message))
        except ValueError:
            continue
    return out


class KoharuMcp:
    """Koharu MCP (Streamable HTTP, JSON-RPC 2.0) istemcisi.

    Oturum kimligi (Mcp-Session-Id) ilk initialize yanitindan alinir ve sonraki
    isteklerde gonderilir. Sunucu yaniti JSON veya SSE olabilir; ikisi de cozulur.
    """

    def __init__(self, url, timeout=60.0):
        self.url = url
        self.timeout = timeout
        self.session_id = None
        self.protocol_version = MCP_PROTOCOL_VERSION
        self._next_id = 0
        self._id_lock = threading.Lock()

    def _rpc_id(self):
        with self._id_lock:
            self._next_id += 1
            return self._next_id

    def _post(self, payload):
        data = json.dumps(payload).encode("utf-8")
        request = urlrequest.Request(self.url, data=data, method="POST")
        request.add_header("Content-Type", "application/json")
        request.add_header("Accept", "application/json, text/event-stream")
        if self.session_id:
            request.add_header("Mcp-Session-Id", self.session_id)
            request.add_header("MCP-Protocol-Version", self.protocol_version)
        try:
            response = urlrequest.urlopen(request, timeout=self.timeout)
        except urlerror.HTTPError as error:
            body = error.read().decode("utf-8", "replace")
            raise BridgeError(
                "koharu_http_%d" % error.code, 503, body[:500]
            ) from error
        except (urlerror.URLError, ConnectionError, socket.timeout) as error:
            raise BridgeError("koharu_unreachable", 503, str(error)) from error
        with response:
            session_id = response.headers.get("Mcp-Session-Id")
            if session_id:
                self.session_id = session_id
            content_type = response.headers.get("Content-Type", "")
            body = response.read()
        if not body:
            return None
        if "text/event-stream" in content_type:
            messages = _parse_sse(body)
            answers = [m for m in messages if "result" in m or "error" in m]
            if not answers:
                raise BridgeError("koharu_bad_sse", 503)
            return answers[-1]
        try:
            return json.loads(body.decode("utf-8"))
        except ValueError as error:
            raise BridgeError("koharu_bad_json", 503, body[:200].decode("utf-8", "replace")) from error

    @staticmethod
    def _unwrap(message):
        if message is None:
            return None
        if "error" in message:
            error = message["error"]
            raise BridgeError(
                "koharu_rpc_error",
                503,
                "%s: %s" % (error.get("code"), error.get("message")),
            )
        return message.get("result")

    def initialize(self):
        request_id = self._rpc_id()
        message = self._post(
            {
                "jsonrpc": "2.0",
                "id": request_id,
                "method": "initialize",
                "params": {
                    "protocolVersion": self.protocol_version,
                    "capabilities": {},
                    "clientInfo": {
                        "name": "panelceviri-koharu-bridge",
                        "version": str(BRIDGE_VERSION),
                    },
                },
            }
        )
        result = self._unwrap(message) or {}
        version = result.get("protocolVersion")
        if version:
            self.protocol_version = version
        self._post({"jsonrpc": "2.0", "method": "notifications/initialized"})
        return result

    def request(self, method, params=None):
        payload = {"jsonrpc": "2.0", "id": self._rpc_id(), "method": method}
        if params is not None:
            payload["params"] = params
        return self._unwrap(self._post(payload))

    def call_tool(self, name, arguments):
        result = self.request("tools/call", {"name": name, "arguments": arguments}) or {}
        content = result.get("content") or []
        texts = [part.get("text", "") for part in content if part.get("type") == "text"]
        text = "\n".join(t for t in texts if t)
        if result.get("isError"):
            raise BridgeError("koharu_tool_error", 500, "%s: %s" % (name, text[:500]))
        return text

    def call_json(self, name, arguments):
        text = self.call_tool(name, arguments)
        if not text.strip():
            return None
        try:
            return json.loads(text)
        except ValueError:
            return text

    def call_text(self, name, arguments):
        value = self.call_json(name, arguments)
        return value if isinstance(value, str) else json.dumps(value)


# ----------------------------------------------------------------------- bridge


class KoharuBridge:
    def __init__(self, koharu_url, tmp_dir, token="", koharu_timeout=60.0, run_timeout=240.0):
        self.koharu_url = koharu_url
        self.tmp_dir = os.path.abspath(tmp_dir)
        self.token = token
        self.koharu_timeout = koharu_timeout
        self.run_timeout = run_timeout
        self.lock = threading.Lock()
        self._client = None
        # Son 2 gecici sayfa Koharu projesinde tutulur; ani remove_page
        # "page was not found" hatasini tetiklemesin diye silme 3. sayfada
        # en eskiden baslar. Kalanlar kapanista temizlenir.
        self._recent_pages = []
        os.makedirs(self.tmp_dir, exist_ok=True)
        atexit.register(self.close)

    # --- Koharu oturumu

    def _client_locked(self):
        if self._client is None:
            client = KoharuMcp(self.koharu_url, self.koharu_timeout)
            client.initialize()
            self._client = client
        return self._client

    def _reset_client_locked(self):
        self._client = None

    def koharu_ready(self):
        if not self.lock.acquire(blocking=False):
            # Bir istek Koharu'yu kullaniyor: sunucu ayakta demektir.
            return True
        try:
            try:
                self._client_locked()
                return True
            except Exception:
                self._reset_client_locked()
                return False
        finally:
            self.lock.release()

    # --- islem hatti

    @staticmethod
    def _created_page_id(change):
        for created in (change or {}).get("created") or []:
            if created.get("kind") == "page" and created.get("id"):
                return created["id"]
        return None

    def _wait_run(self, client, run_id):
        deadline = time.time() + self.run_timeout
        while time.time() < deadline:
            events = client.call_json("wait", {"run": run_id}) or []
            for event in events:
                if event.get("kind") != "ended":
                    continue
                outcome = event.get("outcome") or {}
                kind = outcome.get("kind")
                if kind == "done":
                    return
                raise BridgeError("koharu_run_" + str(kind or "failed"), 500, json.dumps(outcome)[:500])
        raise BridgeError("koharu_timeout", 504)

    def _remove_page(self, client, page_id):
        try:
            client.call_tool(
                "edit",
                {
                    "label": "Bridge cleanup",
                    "ops": [{"op": "remove_page", "page": page_id}],
                },
            )
        except Exception as error:  # temizlik hatasi ana sonucu bozmaz
            print("[bridge] gecici sayfa silinemedi %s: %s" % (page_id, error), flush=True)

    def _remember_page_locked(self, client, page_id):
        self._recent_pages.append(page_id)
        while len(self._recent_pages) > 2:
            self._remove_page(client, self._recent_pages.pop(0))

    def close(self):
        with self.lock:
            pages = list(self._recent_pages)
            self._recent_pages.clear()
            if not pages:
                return
            client = self._client
            if client is None:
                try:
                    client = self._client_locked()
                except Exception:
                    return
            for page_id in pages:
                self._remove_page(client, page_id)

    def process_page(self, image_bytes, mime, stages, include_sfx, mode="clean"):
        extension = ALLOWED_MIME.get(mime)
        if extension is None:
            raise BridgeError("unsupported_media_type", 415)
        started = time.time()
        request_id = uuid.uuid4().hex
        image_path = os.path.join(self.tmp_dir, "req_%s%s" % (request_id, extension))
        out_dir = os.path.join(self.tmp_dir, "out_%s" % request_id)
        page_id = None
        with open(image_path, "wb") as file:
            file.write(image_bytes)
        try:
            with self.lock:
                client = None
                try:
                    client = self._client_locked()
                    change = client.call_json("import", {"paths": [image_path]})
                    page_id = self._created_page_id(change)
                    if not page_id:
                        raise BridgeError("koharu_import_failed", 500, json.dumps(change)[:500])
                    self._remember_page_locked(client, page_id)
                    run_id = client.call_json(
                        "run",
                        {
                            "target": {"pages": [page_id]},
                            "stages": list(stages),
                        },
                    )
                    self._wait_run(client, run_id)
                    page = client.call_json("get_page", {"page": page_id}) or {}
                    os.makedirs(out_dir, exist_ok=True)
                    client.call_json(
                        "export",
                        {
                            "destination": out_dir,
                            "pages": [page_id],
                            "format": {"images": "png"},
                        },
                    )
                    cleaned_path = self._find_export(out_dir)
                    if cleaned_path is None:
                        raise BridgeError("koharu_export_missing", 500)
                    with open(cleaned_path, "rb") as file:
                        cleaned = file.read()
                    width, height, bubbles, stats = self._analyze_page(page, include_sfx)
                except Exception:
                    self._reset_client_locked()
                    raise
            duration_ms = int((time.time() - started) * 1000)
            translated = sum(1 for bubble in bubbles if bubble.get("translated_text"))
            print(
                "[Bridge] mode=%s %dx%d -> Koharu blocks=%d, sent=%d (sfx=%d, skipped=%d), "
                "translated=%d in %d ms"
                % (
                    mode,
                    width,
                    height,
                    stats["blocks"],
                    stats["sent"],
                    stats["sfx"],
                    stats["skipped"],
                    translated,
                    duration_ms,
                ),
                flush=True,
            )
            payload = {
                "ok": True,
                "mode": mode,
                "width": width,
                "height": height,
                "duration_ms": duration_ms,
                "bubbles": bubbles,
                "inpainted_mime": "image/png",
            }
            if mode == "full":
                # translate aşaması sonrası export: Koharu'nun kendi font ve
                # yerleşimiyle bitmiş sayfa.
                payload["rendered_image_base64"] = base64.b64encode(cleaned).decode("ascii")
                payload["is_full_rendered"] = True
            else:
                payload["inpainted_image_base64"] = base64.b64encode(cleaned).decode("ascii")
            return payload
        finally:
            try:
                os.remove(image_path)
            except OSError:
                pass
            self._remove_tree(out_dir)

    @staticmethod
    def _remove_tree(path):
        if not os.path.isdir(path):
            return
        for name in os.listdir(path):
            try:
                os.remove(os.path.join(path, name))
            except OSError:
                pass
        try:
            os.rmdir(path)
        except OSError:
            pass

    @staticmethod
    def _find_export(folder):
        for name in sorted(os.listdir(folder)):
            if name.lower().endswith(".png"):
                return os.path.join(folder, name)
        return None

    @staticmethod
    def _text_spans(value):
        content = (value or {}).get("content")
        if isinstance(content, str):
            return [content]
        return content or []

    @classmethod
    def _rich_text(cls, value):
        # source.content liste, string veya parçalı insert olabilir: tüm metni topla.
        parts = []
        for span in cls._text_spans(value):
            if isinstance(span, str):
                parts.append(span)
                continue
            if not isinstance(span, dict):
                continue
            insert = span.get("insert")
            if isinstance(insert, str):
                parts.append(insert)
            elif isinstance(insert, dict) and isinstance(insert.get("text"), str):
                parts.append(insert["text"])
        return "".join(parts).strip()

    @classmethod
    def _text_color(cls, value):
        # Zengin metin isaretlerinde renk varsa (#rrggbb), yoksa None.
        for span in cls._text_spans(value):
            if not isinstance(span, dict):
                continue
            attributes = span.get("attributes") or {}
            for key in ("color", "fill"):
                raw = attributes.get(key)
                if isinstance(raw, str) and raw.startswith("#"):
                    return raw
                if isinstance(raw, (list, tuple)) and len(raw) in (3, 4):
                    channels = [max(0, min(255, int(round(float(c) * 255)))) for c in raw[:3]]
                    return "#%02x%02x%02x" % tuple(channels)
        return None

    @staticmethod
    def _block_box(block):
        for value in (block.get("source"), block.get("translation")):
            frame = (value or {}).get("frame")
            if isinstance(frame, dict):
                bounds = (frame.get("box") or {}).get("bounds")
                if isinstance(bounds, dict):
                    return bounds
        return None

    def _analyze_page(self, page, include_sfx):
        size = page.get("size") or {}
        width = int(size.get("width") or 0)
        height = int(size.get("height") or 0)
        bubbles = []
        stats = {"blocks": 0, "sent": 0, "sfx": 0, "skipped": 0}

        def walk(layer):
            if not isinstance(layer, dict):
                return
            if layer.get("kind") == "block":
                # role None/bilinmeyen olsa da blok asla sessizce atlanmaz:
                # yalniz "sfx" SFX sayilir, diger metin bloklari normal gider.
                stats["blocks"] += 1
                is_sfx = layer.get("role") == "sfx"
                if is_sfx:
                    stats["sfx"] += 1
                box = self._block_box(layer)
                if box is None:
                    stats["skipped"] += 1
                else:
                    stats["sent"] += 1
                    if include_sfx or not is_sfx:
                        left = int(round(box.get("x", 0)))
                        top = int(round(box.get("y", 0)))
                        right = left + int(round(box.get("width", 0)))
                        bottom = top + int(round(box.get("height", 0)))
                        bubbles.append(
                            {
                                "left": left,
                                "top": top,
                                "right": right,
                                "bottom": bottom,
                                "text": self._rich_text(layer.get("source")),
                                "translated_text": self._rich_text(layer.get("translation")) or None,
                                "is_sfx": is_sfx,
                                "text_color": self._text_color(layer.get("source")),
                            }
                        )
            for child in layer.get("children") or []:
                walk(child)

        for layer in page.get("layers") or []:
            walk(layer)
        return width, height, bubbles, stats


# ------------------------------------------------------------------ HTTP sunucu


def make_handler(bridge):
    class Handler(BaseHTTPRequestHandler):
        server_version = "KoharuBridge/%d" % BRIDGE_VERSION

        def log_message(self, fmt, *args):
            print("[bridge] %s %s" % (self.address_string(), fmt % args), flush=True)

        def _json(self, status, payload):
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _token_ok(self):
            if not bridge.token:
                return True
            return self.headers.get("X-Bridge-Token", "") == bridge.token

        def do_GET(self):
            parsed = urlparse(self.path)
            if parsed.path != "/health":
                self._json(404, {"ok": False, "error": "not_found"})
                return
            if not self._token_ok():
                self._json(401, {"ok": False, "error": "unauthorized"})
                return
            self._json(
                200,
                {
                    "ok": True,
                    "koharu_ready": bridge.koharu_ready(),
                    "bridge_version": BRIDGE_VERSION,
                    "koharu_url": bridge.koharu_url,
                },
            )

        def do_POST(self):
            parsed = urlparse(self.path)
            if parsed.path != "/process_page":
                self._json(404, {"ok": False, "error": "not_found"})
                return
            if not self._token_ok():
                self._json(401, {"ok": False, "error": "unauthorized"})
                return
            mime = (self.headers.get("Content-Type") or "").split(";")[0].strip().lower()
            if mime not in ALLOWED_MIME:
                self._json(415, {"ok": False, "error": "unsupported_media_type"})
                return
            try:
                length = int(self.headers.get("Content-Length") or 0)
            except ValueError:
                length = 0
            if length <= 0 or length > MAX_BODY_BYTES:
                self._json(413, {"ok": False, "error": "bad_content_length"})
                return
            body = self.rfile.read(length)
            query = parse_qs(parsed.query)
            mode = (query.get("mode") or [""])[0].strip().lower()
            if mode and mode not in ALLOWED_MODES:
                self._json(400, {"ok": False, "error": "bad_mode"})
                return
            if mode:
                # mode=full: Koharu tam hattı (çeviri dahil) -> bitmiş sayfa render'ı.
                stages = ["detect", "recognize", "inpaint"] + (
                    ["translate"] if mode == "full" else []
                )
            else:
                mode = "clean"
                stages_raw = (query.get("stages") or ["detect,recognize,inpaint"])[0]
                stages = [s.strip() for s in stages_raw.split(",") if s.strip()]
            if not stages or any(s not in ALLOWED_STAGES for s in stages):
                self._json(400, {"ok": False, "error": "bad_stages"})
                return
            include_sfx = (query.get("include_sfx") or ["1"])[0] not in ("0", "false", "no")
            try:
                result = bridge.process_page(body, mime, stages, include_sfx, mode=mode)
            except BridgeError as error:
                self._json(
                    error.status,
                    {"ok": False, "error": error.code, "detail": error.detail},
                )
                return
            except Exception as error:  # beklenmeyen hata: ayrintiyla logla
                print("[bridge] islem hatasi: %r" % (error,), flush=True)
                self._json(500, {"ok": False, "error": "internal_error"})
                return
            self._json(200, result)

    return Handler


# ------------------------------------------------------------------------ main


def local_ipv4_addresses():
    addresses = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            address = info[4][0]
            if not address.startswith("127."):
                addresses.add(address)
    except OSError:
        pass
    try:
        probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            probe.connect(("8.8.8.8", 80))
            addresses.add(probe.getsockname()[0])
        finally:
            probe.close()
    except OSError:
        pass
    return sorted(addresses)


def main(argv=None):
    parser = argparse.ArgumentParser(description="Koharu PC Bridge")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument("--koharu-url", default="http://127.0.0.1:7878/mcp")
    parser.add_argument("--token", default="")
    parser.add_argument("--tmp-dir", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "tmp"))
    parser.add_argument("--koharu-timeout", type=float, default=60.0)
    parser.add_argument("--run-timeout", type=float, default=240.0)
    args = parser.parse_args(argv)

    bridge = KoharuBridge(
        koharu_url=args.koharu_url,
        tmp_dir=args.tmp_dir,
        token=args.token,
        koharu_timeout=args.koharu_timeout,
        run_timeout=args.run_timeout,
    )
    server = ThreadingHTTPServer((args.host, args.port), make_handler(bridge))
    server.daemon_threads = True
    print("Koharu PC Bridge v%d" % BRIDGE_VERSION, flush=True)
    print("Koharu MCP: %s" % args.koharu_url, flush=True)
    if args.token:
        print("Token korumasi: ACIK (X-Bridge-Token)", flush=True)
    print("Telefon ayarlarina girilecek adresler:", flush=True)
    for address in local_ipv4_addresses():
        print("  http://%s:%d" % (address, args.port), flush=True)
    print("  http://10.0.2.2:%d  (LDPlayer / Android emulator)" % args.port, flush=True)
    print("Durdurmak icin Ctrl+C.", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nKapatiliyor.", flush=True)
    finally:
        server.server_close()
        bridge.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
