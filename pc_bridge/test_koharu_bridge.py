#!/usr/bin/env python3
"""Koharu PC Bridge birim testleri (saf Python unittest).

Sahte yerel MCP HTTP sunucusu (MockKoharuMcpServer) ile tam uctan uca:
GET /health, POST /process_page (JSON ve SSE yanit cozumleme), token
dogrulama, Koharu kapaliyken 503 ve tmp dosyasinin finally'de silinmesi.
"""

import base64
import json
import os
import shutil
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib import error as urlerror
from urllib import request as urlrequest

import koharu_bridge

PNG_BYTES = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
)
PAGE_ID = "11111111-1111-1111-1111-111111111111"
RUN_ID = 42

PAGE_JSON = {
    "id": PAGE_ID,
    "size": {"width": 800, "height": 1200},
    "layers": [
        {
            "id": "22222222-2222-2222-2222-222222222222",
            "kind": "block",
            "role": "text",
            "source": {
                "content": [{"insert": "HELLO "}, {"insert": "WORLD"}],
                "frame": {"box": {"bounds": {"x": 10, "y": 20, "width": 100, "height": 40}}},
            },
            "translation": {"content": [{"insert": "MERHABA DUNYA"}]},
            "children": [],
        },
        {
            "id": "33333333-3333-3333-3333-333333333333",
            "kind": "balloon",
            "outline": "M0 0 H10 V10 Z",
            "children": [
                {
                    "id": "44444444-4444-4444-4444-444444444444",
                    "kind": "block",
                    "role": "sfx",
                    "source": {
                        "content": [{"insert": "BOOM"}],
                        "frame": {"box": {"bounds": {"x": 200, "y": 300, "width": 60, "height": 30}}},
                    },
                    "children": [],
                }
            ],
        },
        {
            "id": "55555555-5555-5555-5555-555555555555",
            "kind": "block",
            "role": None,
            "source": {
                "content": [{"insert": "NO ROLE"}],
                "frame": {"box": {"bounds": {"x": 10, "y": 100, "width": 80, "height": 30}}},
            },
            "children": [],
        },
        {
            "id": "66666666-6666-6666-6666-666666666666",
            "kind": "block",
            "role": "narration",
            "source": {
                "content": [{"insert": "NARRATION"}],
                "frame": {"box": {"bounds": {"x": 10, "y": 150, "width": 80, "height": 30}}},
            },
            "children": [],
        },
        {
            "id": "77777777-7777-7777-7777-777777777777",
            "kind": "group",
            "children": [
                {
                    "id": "88888888-8888-8888-8888-888888888888",
                    "kind": "block",
                    "source": {
                        "content": "DUZ METIN",
                        "frame": {"box": {"bounds": {"x": 10, "y": 200, "width": 80, "height": 30}}},
                    },
                    "children": [],
                }
            ],
        },
    ],
}


class MockKoharuMcpServer:
    """Koharu MCP davranisini taklit eden kucuk HTTP sunucusu."""

    def __init__(self, sse=False, run_outcome="done"):
        self.sse = sse
        self.run_outcome = run_outcome
        self.calls = []
        self.removed_pages = []
        self.imported_pages = []
        self.exported = []
        mock = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_POST(self):
                length = int(self.headers.get("Content-Length") or 0)
                payload = json.loads(self.rfile.read(length) or b"{}")
                content_type, body, headers = mock.handle(payload)
                self.send_response(200)
                self.send_header("Content-Type", content_type)
                for key, value in headers.items():
                    self.send_header(key, value)
                if body is None:
                    self.end_headers()
                    return
                data = body.encode("utf-8")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)

    @property
    def url(self):
        return "http://127.0.0.1:%d/mcp" % self.server.server_address[1]

    def start(self):
        self.thread.start()
        return self

    def stop(self):
        self.server.shutdown()
        self.server.server_close()

    def handle(self, payload):
        method = payload.get("method")
        if "id" not in payload:
            return "application/json", None, {}
        if method == "initialize":
            result = {
                "protocolVersion": "2025-06-18",
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "mock-koharu", "version": "1"},
            }
            return self._reply(payload["id"], result, session=True)
        if method == "tools/list":
            return self._reply(payload["id"], {"tools": []})
        if method == "tools/call":
            params = payload.get("params") or {}
            name = params.get("name")
            arguments = params.get("arguments") or {}
            self.calls.append((name, arguments))
            if name == "import":
                page_id = (
                    PAGE_ID
                    if not self.imported_pages
                    else "11111111-1111-1111-1111-%012d" % (len(self.imported_pages) + 1)
                )
                self.imported_pages.append(page_id)
                result = {
                    "revision": 1,
                    "created": [{"kind": "page", "id": page_id, "label": None}],
                    "pages": {"added": [page_id], "removed": [], "reordered": False, "changed": []},
                    "layers": [],
                    "history": {"steps": [], "at": 0},
                }
            elif name == "run":
                result = str(RUN_ID)
            elif name == "wait":
                result = [
                    {
                        "kind": "ended",
                        "run": RUN_ID,
                        "outcome": {"kind": self.run_outcome},
                    }
                ]
            elif name == "get_page":
                result = PAGE_JSON
            elif name == "export":
                destination = arguments["destination"]
                os.makedirs(destination, exist_ok=True)
                path = os.path.join(destination, "req.png")
                with open(path, "wb") as file:
                    file.write(PNG_BYTES)
                self.exported.append(path)
                result = ["req.png"]
            elif name == "edit":
                for op in arguments.get("ops") or []:
                    if op.get("op") == "remove_page":
                        self.removed_pages.append(op.get("page"))
                result = {"revision": 2, "created": [], "layers": []}
            else:
                return self._reply_error(payload["id"], -32601, "unknown tool " + str(name))
            return self._reply(payload["id"], {"content": [{"type": "text", "text": json.dumps(result)}]})
        return self._reply_error(payload["id"], -32601, "unknown method")

    def _reply(self, request_id, result, session=False):
        message = {"jsonrpc": "2.0", "id": request_id, "result": result}
        headers = {"Mcp-Session-Id": "mock-session"} if session else {}
        return self._format(message, headers)

    def _reply_error(self, request_id, code, text):
        message = {"jsonrpc": "2.0", "id": request_id, "error": {"code": code, "message": text}}
        return self._format(message, {})

    def _format(self, message, headers):
        if self.sse:
            body = "event: message\ndata: %s\n\n" % json.dumps(message)
            return "text/event-stream", body, headers
        return "application/json", json.dumps(message), headers


class BridgeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="koharu_bridge_test_")
        self.mock = MockKoharuMcpServer().start()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.addCleanup(self.mock.stop)
        self.servers = []

    def start_bridge(self, token="", koharu_url=None):
        bridge = koharu_bridge.KoharuBridge(
            koharu_url=koharu_url or self.mock.url,
            tmp_dir=self.tmp,
            token=token,
            koharu_timeout=5.0,
            run_timeout=5.0,
        )
        server = ThreadingHTTPServer(("127.0.0.1", 0), koharu_bridge.make_handler(bridge))
        server.daemon_threads = True
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        self.servers.append(server)
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        self.addCleanup(bridge.close)
        return bridge, "http://127.0.0.1:%d" % server.server_address[1]

    def get(self, url, headers=None):
        request = urlrequest.Request(url, headers=headers or {})
        return urlrequest.urlopen(request, timeout=10)

    def post_image(self, url, data=PNG_BYTES, content_type="image/png", headers=None):
        merged = {"Content-Type": content_type}
        merged.update(headers or {})
        request = urlrequest.Request(url, data=data, headers=merged, method="POST")
        return urlrequest.urlopen(request, timeout=20)

    def test_health_ok(self):
        _, base = self.start_bridge()
        with self.get(base + "/health") as response:
            self.assertEqual(200, response.status)
            payload = json.loads(response.read())
        self.assertTrue(payload["ok"])
        self.assertTrue(payload["koharu_ready"])
        self.assertEqual(1, payload["bridge_version"])

    def test_health_token_korumasi(self):
        _, base = self.start_bridge(token="secret")
        with self.assertRaises(urlerror.HTTPError) as caught:
            self.get(base + "/health")
        self.assertEqual(401, caught.exception.code)
        with self.get(base + "/health", {"X-Bridge-Token": "secret"}) as response:
            self.assertEqual(200, response.status)

    def test_process_page_json_yanit(self):
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page?stages=detect,recognize,inpaint") as response:
            self.assertEqual(200, response.status)
            payload = json.loads(response.read())
        self.assertTrue(payload["ok"])
        self.assertEqual((800, 1200), (payload["width"], payload["height"]))
        self.assertEqual(5, len(payload["bubbles"]))
        self.assertEqual("HELLO WORLD", payload["bubbles"][0]["text"])
        self.assertFalse(payload["bubbles"][0]["is_sfx"])
        self.assertTrue(payload["bubbles"][1]["is_sfx"])
        # role None ve "narration" blokları sessizce atlanmaz.
        self.assertEqual("NO ROLE", payload["bubbles"][2]["text"])
        self.assertFalse(payload["bubbles"][2]["is_sfx"])
        self.assertEqual("NARRATION", payload["bubbles"][3]["text"])
        self.assertFalse(payload["bubbles"][3]["is_sfx"])
        # source.content string olsa da metin toplanır; iç içe grup taranır.
        self.assertEqual("DUZ METIN", payload["bubbles"][4]["text"])
        self.assertEqual(PNG_BYTES, base64.b64decode(payload["inpainted_image_base64"]))
        # Gecici sayfa hemen silinmez; tamponda son 2 sayfa tutulur.
        self.assertEqual([], self.mock.removed_pages)
        self.assertEqual([], os.listdir(self.tmp))

    def test_process_page_include_sfx_sifir(self):
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page?include_sfx=0") as response:
            payload = json.loads(response.read())
        self.assertEqual(4, len(payload["bubbles"]))
        self.assertTrue(all(not b["is_sfx"] for b in payload["bubbles"]))

    def test_process_page_sse_yanit(self):
        self.mock.sse = True
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page") as response:
            payload = json.loads(response.read())
        self.assertTrue(payload["ok"])
        self.assertEqual(5, len(payload["bubbles"]))

    def test_process_page_tam_mod_ceviri_ve_render(self):
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page?mode=full") as response:
            payload = json.loads(response.read())
        self.assertEqual("full", payload["mode"])
        self.assertTrue(payload["is_full_rendered"])
        self.assertEqual(PNG_BYTES, base64.b64decode(payload["rendered_image_base64"]))
        self.assertNotIn("inpainted_image_base64", payload)
        self.assertEqual("MERHABA DUNYA", payload["bubbles"][0]["translated_text"])
        # run çağrısı translate aşamasını da içermeli.
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertTrue(run_calls)
        self.assertIn("translate", run_calls[-1]["stages"])
        self.assertIn("inpaint", run_calls[-1]["stages"])

    def test_process_page_temiz_mod_varsayilan(self):
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page") as response:
            payload = json.loads(response.read())
        self.assertEqual("clean", payload["mode"])
        self.assertNotIn("is_full_rendered", payload)
        self.assertIn("inpainted_image_base64", payload)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertNotIn("translate", run_calls[-1]["stages"])

    def test_koharu_kapaliyken_503(self):
        _, base = self.start_bridge(koharu_url="http://127.0.0.1:9/mcp")
        with self.assertRaises(urlerror.HTTPError) as caught:
            self.post_image(base + "/process_page")
        self.assertEqual(503, caught.exception.code)
        payload = json.loads(caught.exception.read())
        self.assertEqual("koharu_unreachable", payload["error"])

    def test_calisamayan_isi_temizler(self):
        self.mock.run_outcome = "failed"
        bridge, base = self.start_bridge()
        with self.assertRaises(urlerror.HTTPError) as caught:
            self.post_image(base + "/process_page")
        self.assertEqual(500, caught.exception.code)
        payload = json.loads(caught.exception.read())
        self.assertEqual("koharu_run_failed", payload["error"])
        self.assertEqual([], self.mock.removed_pages)
        bridge.close()
        self.assertEqual([PAGE_ID], self.mock.removed_pages)
        self.assertEqual([], os.listdir(self.tmp))

    def test_son_iki_gecici_sayfa_tamponda_kalir(self):
        bridge, base = self.start_bridge()
        for _ in range(3):
            with self.post_image(base + "/process_page") as response:
                self.assertEqual(200, response.status)
                response.read()
        first, second, third = self.mock.imported_pages
        self.assertEqual([first], self.mock.removed_pages)
        bridge.close()
        self.assertEqual([first, second, third], self.mock.removed_pages)
        bridge.close()
        self.assertEqual([first, second, third], self.mock.removed_pages)

    def test_desteklenmeyen_medya(self):
        _, base = self.start_bridge()
        with self.assertRaises(urlerror.HTTPError) as caught:
            self.post_image(base + "/process_page", content_type="text/plain")
        self.assertEqual(415, caught.exception.code)

    def test_gecersiz_stages(self):
        _, base = self.start_bridge()
        with self.assertRaises(urlerror.HTTPError) as caught:
            self.post_image(base + "/process_page?stages=detect,render")
        self.assertEqual(400, caught.exception.code)


if __name__ == "__main__":
    unittest.main(verbosity=2)
