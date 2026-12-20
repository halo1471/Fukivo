#!/usr/bin/env python3
"""Koharu PC Bridge birim testleri (saf Python unittest).

Sahte yerel MCP HTTP sunucusu (MockKoharuMcpServer) ile tam uctan uca:
GET /health, POST /process_page (JSON ve SSE yanit cozumleme), token
dogrulama, Koharu kapaliyken 503 ve tmp dosyasinin finally'de silinmesi.
"""

import base64
import copy
import io
import json
import os
import shutil
import tempfile
import threading
import unittest
from contextlib import redirect_stdout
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
        self.page = copy.deepcopy(PAGE_JSON)
        self.calls = []
        self.removed_pages = []
        self.imported_pages = []
        self.exported = []
        self.added_blocks = []
        self.removed_layers = []
        self.recognize_texts = []
        self.translate_texts = []
        # Translate sema hatasi simulasyonu: sayfa bazli run sayisi ve
        # blok bazli fallback'te hata verecek blok kimlikleri.
        self.translate_schema_failures = 0
        self.block_translate_failures = set()
        self.run_outcomes = []
        self._added_counter = 0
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
                stages = arguments.get("stages") or []
                target = arguments.get("target") or {}
                if "recognize" in stages:
                    for entry in self.added_blocks:
                        if entry["removed"]:
                            continue
                        if not koharu_bridge.KoharuBridge._rich_text(entry["layer"].get("source")):
                            text = self.recognize_texts.pop(0) if self.recognize_texts else ""
                            entry["layer"]["source"]["content"] = [{"insert": text}]
                if self._translate_schema_failure(target, stages):
                    self.run_outcomes.append(
                        ("failed", "translate failed: output schema validation error")
                    )
                else:
                    if "translate" in stages and self.translate_texts:
                        for entry in self.added_blocks:
                            if entry["removed"]:
                                continue
                            if not entry["layer"].get("translation"):
                                text = self.translate_texts.pop(0)
                                entry["layer"]["translation"] = {"content": [{"insert": text}]}
                    self.run_outcomes.append((self.run_outcome, None))
                result = str(RUN_ID)
            elif name == "wait":
                outcome_kind, outcome_error = (
                    self.run_outcomes.pop(0) if self.run_outcomes else (self.run_outcome, None)
                )
                outcome = {"kind": outcome_kind}
                if outcome_error:
                    outcome["error"] = outcome_error
                result = [
                    {
                        "kind": "ended",
                        "run": RUN_ID,
                        "outcome": outcome,
                    }
                ]
            elif name == "get_page":
                page = copy.deepcopy(self.page)
                page["layers"].extend(
                    copy.deepcopy(entry["layer"])
                    for entry in self.added_blocks
                    if not entry["removed"]
                )
                result = page
            elif name == "export":
                destination = arguments["destination"]
                os.makedirs(destination, exist_ok=True)
                path = os.path.join(destination, "req.png")
                with open(path, "wb") as file:
                    file.write(PNG_BYTES)
                self.exported.append(path)
                result = ["req.png"]
            elif name == "edit":
                created = []
                for op in arguments.get("ops") or []:
                    if op.get("op") == "remove_page":
                        self.removed_pages.append(op.get("page"))
                    elif op.get("op") == "add_layer":
                        self._added_counter += 1
                        base = self._added_counter * 3
                        block_id = "aaaaaaaa-0000-0000-0000-%012d" % (base - 2)
                        mask_id = "aaaaaaaa-0000-0000-0000-%012d" % (base - 1)
                        cleanup_id = "aaaaaaaa-0000-0000-0000-%012d" % base
                        layer = op.get("layer") or {}
                        rect = (
                            ((layer.get("source") or {}).get("frame") or {})
                            .get("box", {})
                            .get("bounds")
                        )
                        self.added_blocks.append(
                            {
                                "block_id": block_id,
                                "mask_id": mask_id,
                                "cleanup_id": cleanup_id,
                                "rect": rect,
                                "removed": False,
                                "layer": {
                                    "id": block_id,
                                    "kind": "block",
                                    "role": layer.get("role", "text"),
                                    "source": copy.deepcopy(
                                        layer.get("source")
                                        or {
                                            "content": [],
                                            "frame": {"box": {"bounds": rect}},
                                        }
                                    ),
                                    "children": [],
                                },
                            }
                        )
                        created.extend(
                            [
                                {"kind": "layer", "id": block_id, "label": None},
                                {"kind": "layer", "id": mask_id, "label": None},
                                {"kind": "layer", "id": cleanup_id, "label": None},
                            ]
                        )
                    elif op.get("op") == "remove_layer":
                        target = op.get("layer")
                        self.removed_layers.append(target)
                        for entry in self.added_blocks:
                            if entry["block_id"] == target:
                                entry["removed"] = True
                result = {
                    "revision": 2,
                    "created": created,
                    "layers": [c["id"] for c in created[::3]],
                }
            else:
                return self._reply_error(payload["id"], -32601, "unknown tool " + str(name))
            return self._reply(payload["id"], {"content": [{"type": "text", "text": json.dumps(result)}]})
        return self._reply_error(payload["id"], -32601, "unknown method")

    def _translate_schema_failure(self, target, stages):
        if "translate" not in stages:
            return False
        blocks = target.get("blocks") or []
        if blocks:
            return any(block in self.block_translate_failures for block in blocks)
        if self.translate_schema_failures > 0:
            self.translate_schema_failures -= 1
            return True
        return False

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


class FakeOgkaluDetector:
    """Testler icin gercek ONNX oturumu olmadan sabit aday kutulari dondurur."""

    def __init__(self, boxes):
        self.enabled = True
        self.boxes = list(boxes)
        self.paths = []

    def detect(self, image_path):
        self.paths.append(image_path)
        return list(self.boxes)


def _box(x, y, width, height, score=0.9, cls=1):
    return {"x": x, "y": y, "width": width, "height": height, "score": score, "cls": cls}


class BridgeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="koharu_bridge_test_")
        self.mock = MockKoharuMcpServer().start()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.addCleanup(self.mock.stop)
        self.servers = []

    def start_bridge(self, token="", koharu_url=None, ogkalu_detector=None):
        kwargs = {
            "koharu_url": koharu_url or self.mock.url,
            "tmp_dir": self.tmp,
            "token": token,
            "koharu_timeout": 5.0,
            "run_timeout": 5.0,
        }
        if ogkalu_detector is not None:
            kwargs["ogkalu_detector"] = ogkalu_detector
        bridge = koharu_bridge.KoharuBridge(**kwargs)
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

    def test_process_page_detect_recognize_inpaint_ve_export_atlar(self):
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page?stages=detect,recognize") as response:
            payload = json.loads(response.read())
        self.assertFalse(payload["is_full_rendered"])
        self.assertNotIn("inpainted_image_base64", payload)
        self.assertNotIn("rendered_image_base64", payload)
        self.assertEqual(5, len(payload["bubbles"]))
        self.assertEqual([], self.mock.exported)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(["detect", "recognize"], run_calls[-1]["stages"])
        self.assertNotIn("inpaint", run_calls[-1]["stages"])

    def test_process_page_inpaint_translate_mevcut_bloklarla_guvenli(self):
        self.mock.page["layers"] = []
        self.mock.translate_texts = ["CEVIRI"]
        _, base = self.start_bridge()
        blocks = [
            {
                "left": 10,
                "top": 20,
                "right": 110,
                "bottom": 60,
                "text": "HELLO",
                "is_sfx": False,
            }
        ]
        header = base64.b64encode(json.dumps(blocks).encode("utf-8")).decode("ascii")
        request = urlrequest.Request(
            base + "/process_page?stages=inpaint,translate",
            data=PNG_BYTES,
            headers={
                "Content-Type": "image/png",
                "X-Bridge-Blocks": header,
            },
            method="POST",
        )
        with urlrequest.urlopen(request, timeout=20) as response:
            payload = json.loads(response.read())
        self.assertTrue(payload["ok"])
        self.assertTrue(payload["is_full_rendered"])
        self.assertIn("rendered_image_base64", payload)
        self.assertEqual(1, len(payload["bubbles"]))
        self.assertEqual("HELLO", payload["bubbles"][0]["text"])
        self.assertEqual("CEVIRI", payload["bubbles"][0]["translated_text"])
        self.assertEqual(1, len(self.mock.exported))
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(["inpaint", "translate"], run_calls[0]["stages"])
        area_runs = [
            args for args in run_calls if "area" in (args.get("target") or {})
        ]
        self.assertEqual(1, len(area_runs))
        self.assertEqual(["inpaint"], area_runs[0]["stages"])
        self.assertEqual(
            {"layer": self.mock.added_blocks[0]["cleanup_id"]},
            area_runs[0]["target"]["area"]["onto"],
        )

    def test_process_page_inpaint_translate_bloksuz_guvenli(self):
        self.mock.page["layers"] = []
        _, base = self.start_bridge()
        with self.post_image(base + "/process_page?stages=inpaint,translate") as response:
            payload = json.loads(response.read())
        self.assertTrue(payload["ok"])
        self.assertTrue(payload["is_full_rendered"])
        self.assertEqual([], payload["bubbles"])
        self.assertEqual(1, len(self.mock.exported))

    def _post_blocks(self, base, blocks, stages="inpaint,translate"):
        header = base64.b64encode(json.dumps(blocks).encode("utf-8")).decode("ascii")
        request = urlrequest.Request(
            base + "/process_page?stages=" + stages,
            data=PNG_BYTES,
            headers={
                "Content-Type": "image/png",
                "X-Bridge-Blocks": header,
            },
            method="POST",
        )
        with urlrequest.urlopen(request, timeout=20) as response:
            return json.loads(response.read())

    def test_blocks_restore_sonrasi_area_inpaint_cleanup(self):
        self.mock.page["layers"] = []
        self.mock.translate_texts = ["CEVIRI"]
        _, base = self.start_bridge()
        payload = self._post_blocks(
            base,
            [
                {
                    "left": 10,
                    "top": 20,
                    "right": 110,
                    "bottom": 60,
                    "text": "HELLO",
                    "is_sfx": False,
                }
            ],
        )
        self.assertTrue(payload["ok"])
        self.assertEqual(1, len(self.mock.added_blocks))
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        area_runs = [
            args for args in run_calls if "area" in (args.get("target") or {})
        ]
        self.assertEqual(1, len(area_runs))
        area = area_runs[0]["target"]["area"]
        self.assertEqual((100, 40), (area["area"]["rect"]["width"], area["area"]["rect"]["height"]))
        self.assertEqual(100 * 40, len(area["area"]["pixels"]))
        self.assertEqual({"layer": self.mock.added_blocks[0]["cleanup_id"]}, area["onto"])
        # Alan inpaint'i export'tan once calisir.
        names = [name for name, _ in self.mock.calls]
        area_index = next(
            index
            for index, (name, args) in enumerate(self.mock.calls)
            if name == "run" and "area" in (args.get("target") or {})
        )
        self.assertLess(area_index, names.index("export"))

    def test_blocks_restore_bos_ocr_area_inpaint_atlanir(self):
        self.mock.page["layers"] = []
        _, base = self.start_bridge()
        payload = self._post_blocks(
            base,
            [
                {
                    "left": 10,
                    "top": 20,
                    "right": 110,
                    "bottom": 60,
                    "text": "...",
                    "is_sfx": False,
                }
            ],
        )
        self.assertTrue(payload["ok"])
        self.assertEqual(1, len(self.mock.added_blocks))
        block_id = self.mock.added_blocks[0]["block_id"]
        self.assertNotIn(block_id, self.mock.removed_layers)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertFalse(any("area" in (args.get("target") or {}) for args in run_calls))

    def test_process_page_gecersiz_bloklar_400(self):
        _, base = self.start_bridge()
        request = urlrequest.Request(
            base + "/process_page?stages=inpaint,translate",
            data=PNG_BYTES,
            headers={
                "Content-Type": "image/png",
                "X-Bridge-Blocks": "!!!bozuk!!!",
            },
            method="POST",
        )
        with self.assertRaises(urlerror.HTTPError) as caught:
            urlrequest.urlopen(request, timeout=20)
        self.assertEqual(400, caught.exception.code)
        payload = json.loads(caught.exception.read())
        self.assertEqual("bad_blocks", payload["error"])

    def test_ogkalu_detect_yokken_inpaint_translate_blok_eklemez(self):
        fake = FakeOgkaluDetector([_box(400, 500, 200, 80, score=0.9)])
        self.mock.page["layers"] = []
        bridge, _ = self.start_bridge(ogkalu_detector=fake)
        payload = bridge.process_page(
            PNG_BYTES,
            "image/png",
            ["inpaint", "translate"],
            True,
            mode="clean",
        )
        self.assertTrue(payload["ok"])
        self.assertEqual([], fake.paths)
        self.assertEqual([], self.mock.added_blocks)
        self.assertEqual([], payload["bubbles"])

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

    def test_translate_sema_hatasi_sayfa_tekrariyla_kurtarilir(self):
        self.mock.translate_schema_failures = 1
        bridge, _ = self.start_bridge()
        output = io.StringIO()
        with redirect_stdout(output):
            payload = bridge.process_page(
                PNG_BYTES,
                "image/png",
                ["detect", "recognize", "inpaint", "translate"],
                True,
                mode="full",
            )
        self.assertTrue(payload["ok"])
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(2, len(run_calls))
        self.assertEqual(
            ["detect", "recognize", "inpaint", "translate"], run_calls[0]["stages"]
        )
        self.assertEqual(["translate"], run_calls[1]["stages"])
        self.assertEqual({"pages": [PAGE_ID]}, run_calls[1]["target"])
        self.assertIn("translate_retry=page", output.getvalue())

    def test_translate_sema_hatasi_tekil_blok_fallback(self):
        self.mock.translate_schema_failures = 2
        failing_block = "55555555-5555-5555-5555-555555555555"
        self.mock.block_translate_failures = {failing_block}
        bridge, _ = self.start_bridge()
        output = io.StringIO()
        with redirect_stdout(output):
            payload = bridge.process_page(
                PNG_BYTES,
                "image/png",
                ["detect", "recognize", "inpaint", "translate"],
                True,
                mode="full",
            )
        self.assertTrue(payload["ok"])
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        block_runs = [
            args for args in run_calls if (args.get("target") or {}).get("blocks")
        ]
        self.assertEqual(5, len(block_runs))
        self.assertTrue(all(args["stages"] == ["translate"] for args in block_runs))
        self.assertEqual(
            {
                "22222222-2222-2222-2222-222222222222",
                "44444444-4444-4444-4444-444444444444",
                "55555555-5555-5555-5555-555555555555",
                "66666666-6666-6666-6666-666666666666",
                "88888888-8888-8888-8888-888888888888",
            },
            {args["target"]["blocks"][0] for args in block_runs},
        )
        self.assertIn("translate_retry=4/5", output.getvalue())

    def test_translate_tekil_blok_hepsi_basarisizsa_hata_verir(self):
        self.mock.translate_schema_failures = 2
        self.mock.block_translate_failures = {
            "22222222-2222-2222-2222-222222222222",
            "44444444-4444-4444-4444-444444444444",
            "55555555-5555-5555-5555-555555555555",
            "66666666-6666-6666-6666-666666666666",
            "88888888-8888-8888-8888-888888888888",
        }
        bridge, _ = self.start_bridge()
        with self.assertRaises(koharu_bridge.BridgeError) as caught:
            bridge.process_page(
                PNG_BYTES,
                "image/png",
                ["detect", "recognize", "inpaint", "translate"],
                True,
                mode="full",
            )
        self.assertEqual("koharu_run_failed", caught.exception.code)

    def test_translate_olmayan_hata_kurtarma_denemez(self):
        self.mock.run_outcome = "failed"
        bridge, _ = self.start_bridge()
        with self.assertRaises(koharu_bridge.BridgeError) as caught:
            bridge.process_page(
                PNG_BYTES,
                "image/png",
                ["detect", "recognize", "inpaint", "translate"],
                True,
                mode="full",
            )
        self.assertEqual("koharu_run_failed", caught.exception.code)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(1, len(run_calls))

    def test_ogkalu_yolunda_translate_sema_hatasi_kurtarilir(self):
        fake = FakeOgkaluDetector([_box(400, 500, 200, 80, score=0.9)])
        self.mock.recognize_texts = ["EXTRA TEXT"]
        self.mock.translate_texts = ["EKSTRA METIN"]
        self.mock.translate_schema_failures = 1
        bridge, _ = self.start_bridge(ogkalu_detector=fake)
        payload = bridge.process_page(
            PNG_BYTES,
            "image/png",
            ["detect", "recognize", "inpaint", "translate"],
            True,
            mode="full",
        )
        self.assertTrue(payload["ok"])
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(["detect"], run_calls[0]["stages"])
        self.assertEqual(["recognize", "inpaint", "translate"], run_calls[1]["stages"])
        self.assertEqual(["translate"], run_calls[2]["stages"])
        self.assertEqual({"pages": [PAGE_ID]}, run_calls[2]["target"])
        extra = [b for b in payload["bubbles"] if b["text"] == "EXTRA TEXT"]
        self.assertEqual(1, len(extra))
        self.assertEqual("EKSTRA METIN", extra[0]["translated_text"])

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

    def test_ogkalu_mevcut_bloku_tekrar_eklemez(self):
        fake = FakeOgkaluDetector([_box(12, 22, 90, 36, score=0.9)])
        bridge, _ = self.start_bridge(ogkalu_detector=fake)
        payload = bridge.process_page(
            PNG_BYTES,
            "image/png",
            ["detect", "recognize", "inpaint"],
            True,
            mode="clean",
        )
        self.assertTrue(payload["ok"])
        self.assertEqual([], self.mock.added_blocks)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(["detect"], run_calls[0]["stages"])
        self.assertEqual(["recognize", "inpaint"], run_calls[1]["stages"])
        self.assertFalse(any("area" in (args.get("target") or {}) for args in run_calls))
        # Son get_page, kalan asamalarin run'undan sonra olmali.
        run_positions = [
            index for index, (name, _) in enumerate(self.mock.calls) if name == "run"
        ]
        get_positions = [
            index for index, (name, _) in enumerate(self.mock.calls) if name == "get_page"
        ]
        self.assertGreater(get_positions[-1], run_positions[-1])

    def test_add_layer_dolu_ocr_area_inpaint_cleanup(self):
        fake = FakeOgkaluDetector([_box(400, 500, 200, 80, score=0.9)])
        self.mock.recognize_texts = ["EXTRA TEXT"]
        self.mock.translate_texts = ["EKSTRA METIN"]
        bridge, _ = self.start_bridge(ogkalu_detector=fake)
        payload = bridge.process_page(
            PNG_BYTES,
            "image/png",
            ["detect", "recognize", "inpaint", "translate"],
            True,
            mode="full",
        )
        self.assertEqual("full", payload["mode"])
        self.assertEqual(1, len(fake.paths))
        self.assertEqual(1, len(self.mock.added_blocks))
        entry = self.mock.added_blocks[0]
        self.assertEqual(
            {"x": 400, "y": 500, "width": 200, "height": 80}, entry["rect"]
        )
        edit_calls = [args for name, args in self.mock.calls if name == "edit"]
        add_ops = [
            op
            for args in edit_calls
            for op in args.get("ops") or []
            if op.get("op") == "add_layer"
        ]
        self.assertEqual(1, len(add_ops))
        bounds = add_ops[0]["layer"]["source"]["frame"]["box"]["bounds"]
        self.assertEqual((400, 500, 200, 80), tuple(bounds[k] for k in ("x", "y", "width", "height")))
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        area_runs = [
            args for args in run_calls if "area" in (args.get("target") or {})
        ]
        self.assertEqual(1, len(area_runs))
        self.assertEqual(["inpaint"], area_runs[0]["stages"])
        area = area_runs[0]["target"]["area"]
        self.assertEqual(PAGE_ID, area["page"])
        self.assertEqual(
            {"x": 400, "y": 500, "width": 200, "height": 80}, area["area"]["rect"]
        )
        self.assertEqual(200 * 80, len(area["area"]["pixels"]))
        self.assertEqual(200 * 80, sum(1 for p in area["area"]["pixels"] if p == 255))
        self.assertIsNone(area["prompt"])
        self.assertEqual({"layer": entry["cleanup_id"]}, area["onto"])
        self.assertEqual(["detect"], run_calls[0]["stages"])
        self.assertEqual(["recognize", "inpaint", "translate"], run_calls[1]["stages"])
        extra = [b for b in payload["bubbles"] if b["text"] == "EXTRA TEXT"]
        self.assertEqual(1, len(extra))
        self.assertEqual("EKSTRA METIN", extra[0]["translated_text"])
        self.assertEqual((400, 500, 600, 580), (extra[0]["left"], extra[0]["top"], extra[0]["right"], extra[0]["bottom"]))

    def test_add_layer_bos_noktalama_ocr_area_inpaint_yok(self):
        fake = FakeOgkaluDetector([_box(400, 500, 200, 80, score=0.9)])
        self.mock.recognize_texts = ["... ?"]
        bridge, _ = self.start_bridge(ogkalu_detector=fake)
        output = io.StringIO()
        with redirect_stdout(output):
            payload = bridge.process_page(
                PNG_BYTES,
                "image/png",
                ["detect", "recognize", "inpaint", "translate"],
                True,
                mode="full",
            )
        self.assertEqual(1, len(self.mock.added_blocks))
        block_id = self.mock.added_blocks[0]["block_id"]
        self.assertIn(block_id, self.mock.removed_layers)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertFalse(any("area" in (args.get("target") or {}) for args in run_calls))
        self.assertNotIn("EXTRA", [b["text"] for b in payload["bubbles"]])
        self.assertEqual(5, len(payload["bubbles"]))
        self.assertIn("ogkalu_added=1 (inpainted=0, skipped_empty=1)", output.getvalue())

    def test_add_layer_buyuk_kutu_area_inpaint_atlanir(self):
        # 800x1050 = 840000 px, OGKALU_MAX_AREA (800000) uzerinde.
        fake = FakeOgkaluDetector([_box(0, 100, 800, 1050, score=0.9)])
        self.mock.recognize_texts = ["BIG TEXT"]
        bridge, _ = self.start_bridge(ogkalu_detector=fake)
        output = io.StringIO()
        with redirect_stdout(output):
            payload = bridge.process_page(
                PNG_BYTES,
                "image/png",
                ["detect", "recognize", "inpaint"],
                True,
                mode="clean",
            )
        self.assertEqual(1, len(self.mock.added_blocks))
        self.assertNotIn(self.mock.added_blocks[0]["block_id"], self.mock.removed_layers)
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertFalse(any("area" in (args.get("target") or {}) for args in run_calls))
        self.assertIn("ogkalu_added=1 (inpainted=0, skipped_empty=0)", output.getvalue())
        self.assertIn("alan inpaint atlandi", output.getvalue())

    def test_no_ogkalu_detektor_yoksa_eski_davranis(self):
        bridge, _ = self.start_bridge()
        payload = bridge.process_page(
            PNG_BYTES,
            "image/png",
            ["detect", "recognize", "inpaint", "translate"],
            True,
            mode="full",
        )
        self.assertTrue(payload["ok"])
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(1, len(run_calls))
        self.assertEqual(
            ["detect", "recognize", "inpaint", "translate"], run_calls[0]["stages"]
        )
        self.assertEqual({"pages": [PAGE_ID]}, run_calls[0]["target"])
        edit_calls = [args for name, args in self.mock.calls if name == "edit"]
        self.assertEqual([], edit_calls)

    def test_ogkalu_devre_disi_detektor_eski_davranis(self):
        detector = koharu_bridge.OgkaluFallbackDetector(
            model_path=os.path.join(self.tmp, "olmayan-model.onnx")
        )
        self.assertFalse(detector.enabled)
        bridge, _ = self.start_bridge(ogkalu_detector=detector)
        payload = bridge.process_page(
            PNG_BYTES,
            "image/png",
            ["detect", "recognize", "inpaint", "translate"],
            True,
            mode="full",
        )
        self.assertTrue(payload["ok"])
        run_calls = [args for name, args in self.mock.calls if name == "run"]
        self.assertEqual(1, len(run_calls))
        self.assertEqual(
            ["detect", "recognize", "inpaint", "translate"], run_calls[0]["stages"]
        )


class OgkaluUnitTest(unittest.TestCase):
    def test_find_missed_boxes_iou_ioa_dusuk_skor_ve_tekillestirme(self):
        blocks = [{"x": 0, "y": 0, "width": 100, "height": 100}]
        candidates = [
            # IoU tam 0.25 -> Koharu bulmus say, atla.
            _box(0, 0, 100, 100, score=0.9),
            # 40x40 koharu 100x100 icinde: IoU 0.16 < 0.25, IoA 1.0 >= 0.45 -> atla.
            _box(30, 30, 40, 40, score=0.9),
            # Esik alti skor / yanlis sinif -> ele.
            _box(300, 300, 80, 80, score=0.54),
            _box(300, 300, 80, 80, score=0.99, cls=0),
            _box(300, 300, 80, 80, score=0.99, cls=2),
            # Kaçırılan kutu + düşük skorlu çakışık kopyası -> tek kutu (yüksek skor).
            _box(400, 400, 100, 100, score=0.80),
            _box(405, 405, 100, 100, score=0.92),
        ]
        found = koharu_bridge.find_missed_boxes(candidates, blocks, 800, 1200)
        self.assertEqual(1, len(found))
        self.assertEqual({"x": 405, "y": 405, "width": 100, "height": 100}, {
            k: found[0][k] for k in ("x", "y", "width", "height")
        })
        self.assertAlmostEqual(0.92, found[0]["score"])
        # Sayfa sinirlarina kenetleme.
        clamped = koharu_bridge.find_missed_boxes(
            [_box(-20, -10, 60, 50, score=0.9)], [], 800, 1200
        )
        self.assertEqual({"x": 0, "y": 0, "width": 40, "height": 40}, {
            k: clamped[0][k] for k in ("x", "y", "width", "height")
        })

    def test_anlamli_metin_kontrolu(self):
        for text in ("HELLO", "... A", "Turkce 12"):
            self.assertTrue(koharu_bridge.has_meaningful_text(text), text)
        for text in ("", "   ", "...", "...?", "!!", ".,!?", None):
            self.assertFalse(koharu_bridge.has_meaningful_text(text), repr(text))

    def test_slice_ranges_2200_uzerinde_1000_300(self):
        self.assertEqual([(0, 1200)], koharu_bridge.OgkaluFallbackDetector.slice_ranges(1200))
        self.assertEqual([(0, 2200)], koharu_bridge.OgkaluFallbackDetector.slice_ranges(2200))
        ranges = koharu_bridge.OgkaluFallbackDetector.slice_ranges(2500)
        self.assertEqual((0, 1000), ranges[0])
        self.assertEqual(2500, ranges[-1][1])
        for start, end in ranges:
            self.assertEqual(1000, end - start)
        for (_, prev_end), (next_start, _) in zip(ranges, ranges[1:]):
            self.assertGreaterEqual(prev_end - next_start, 300)

    def test_onnx_model_yoksa_sessizce_devre_disi(self):
        detector = koharu_bridge.OgkaluFallbackDetector(
            model_path=os.path.join(tempfile.gettempdir(), "olmayan-model-xyz.onnx")
        )
        self.assertFalse(detector.enabled)
        self.assertEqual([], detector.detect("olmayan.png"))

    def test_cli_bayraklari(self):
        parser = koharu_bridge.build_argument_parser()
        defaults = parser.parse_args([])
        self.assertFalse(defaults.no_ogkalu)
        self.assertTrue(
            defaults.onnx_model.replace("\\", "/").endswith(
                "app/src/main/assets/bubble_detector.onnx"
            )
        )
        parsed = parser.parse_args(["--no-ogkalu", "--onnx-model", "x.onnx"])
        self.assertTrue(parsed.no_ogkalu)
        self.assertEqual("x.onnx", parsed.onnx_model)


if __name__ == "__main__":
    unittest.main(verbosity=2)
