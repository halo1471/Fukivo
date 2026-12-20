#!/usr/bin/env python3
"""Koharu PC Bridge.

Telefon (PanelCeviri) ayni Wi-Fi'dan bu kopruye bir sayfa gorseli yollar; kopru
PC'de acik Koharu'nun yerel MCP sunucusuna (varsayilan 127.0.0.1:7878/mcp)
sirasiyla import -> run(detect, recognize, inpaint) -> wait -> get_page ->
export cagrilarini yapar, tespit kutularini + OCR metnini + temizlenmis sayfayi
geri dondurur ve gecici sayfayi Koharu projesinden siler.

Cekirdek akis yalniz Python 3 standart kutuphanesiyle calisir. Ogkalu fallback
opsiyoneldir; numpy/PIL (veya cv2) ve onnxruntime yalniz kuruluysa devreye girer.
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
DEFAULT_ONNX_MODEL = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "app",
    "src",
    "main",
    "assets",
    "bubble_detector.onnx",
)
OGKALU_TEXT_CLASS = 1
OGKALU_MIN_SCORE = 0.55
OGKALU_SLICE_HEIGHT = 1000
OGKALU_SLICE_OVERLAP = 300
OGKALU_SLICE_IOU = 0.50
OGKALU_SINGLE_PASS_MAX_HEIGHT = 2200
OGKALU_MAX_AREA = 800000
MISSED_IOU = 0.25
MISSED_IOA = 0.45


class BridgeError(Exception):
    """Kopru hatasi: [code] makine-okunur, [status] HTTP kodu."""

    def __init__(self, code, status=500, detail=None):
        super().__init__(code)
        self.code = code
        self.status = status
        self.detail = detail


TRANSLATE_SCHEMA_MARKERS = ("output schema", "translate failed")


def is_translate_schema_failure(error):
    """Koharu translate asamasi sema hatasi mi? (kurtarma icin)"""
    if not isinstance(error, BridgeError):
        return False
    text = ("%s %s" % (error.code or "", error.detail or "")).lower()
    return any(marker in text for marker in TRANSLATE_SCHEMA_MARKERS)


# ----------------------------------------------------------- ogkalu fallback


def box_iou(a, b):
    """Iki kutunun kesisim / birlesim orani."""
    ax1, ay1 = float(a.get("x", 0)), float(a.get("y", 0))
    ax2, ay2 = ax1 + float(a.get("width", 0)), ay1 + float(a.get("height", 0))
    bx1, by1 = float(b.get("x", 0)), float(b.get("y", 0))
    bx2, by2 = bx1 + float(b.get("width", 0)), by1 + float(b.get("height", 0))
    iw = max(0.0, min(ax2, bx2) - max(ax1, bx1))
    ih = max(0.0, min(ay2, by2) - max(ay1, by1))
    inter = iw * ih
    if inter <= 0:
        return 0.0
    area_a = max(0.0, ax2 - ax1) * max(0.0, ay2 - ay1)
    area_b = max(0.0, bx2 - bx1) * max(0.0, by2 - by1)
    union = area_a + area_b - inter
    return inter / union if union > 0 else 0.0


def box_ioa(a, b):
    """Aday kutunun (`a`) ne kadari mevcut kutunun (`b`) icinde."""
    ax1, ay1 = float(a.get("x", 0)), float(a.get("y", 0))
    ax2, ay2 = ax1 + float(a.get("width", 0)), ay1 + float(a.get("height", 0))
    bx1, by1 = float(b.get("x", 0)), float(b.get("y", 0))
    bx2, by2 = bx1 + float(b.get("width", 0)), by1 + float(b.get("height", 0))
    iw = max(0.0, min(ax2, bx2) - max(ax1, bx1))
    ih = max(0.0, min(ay2, by2) - max(ay1, by1))
    inter = iw * ih
    if inter <= 0:
        return 0.0
    area_a = max(0.0, ax2 - ax1) * max(0.0, ay2 - ay1)
    return inter / area_a if area_a > 0 else 0.0


def has_meaningful_text(text):
    """Bos veya yalniz noktalama olan OCR metni anlamsiz sayilir."""
    if not isinstance(text, str):
        return False
    return any(ch.isalnum() for ch in text)


def _dedupe_boxes(boxes, iou_threshold=OGKALU_SLICE_IOU):
    kept = []
    for box in sorted(boxes, key=lambda item: float(item.get("score", 0)), reverse=True):
        if any(box_iou(box, other) >= iou_threshold for other in kept):
            continue
        kept.append(box)
    return kept


def _normalize_koharu_box(value):
    if not isinstance(value, dict):
        return None
    if all(key in value for key in ("x", "y", "width", "height")):
        return value
    bounds = value.get("bounds")
    if isinstance(bounds, dict):
        return bounds
    for field in ("source", "translation"):
        frame = (value.get(field) or {}).get("frame")
        if isinstance(frame, dict):
            bounds = (frame.get("box") or {}).get("bounds")
            if isinstance(bounds, dict):
                return bounds
    return None


def find_missed_boxes(candidates, koharu_boxes, page_width, page_height):
    """Koharu'nun kacirdigi yuksek guvenli ogkalu cls=1 kutularini dondurur."""
    page_w = float(page_width or 0)
    page_h = float(page_height or 0)
    known = [box for box in (_normalize_koharu_box(item) for item in (koharu_boxes or [])) if box]
    filtered = []
    for candidate in candidates or []:
        cls = candidate.get("cls", candidate.get("class_index", candidate.get("label", OGKALU_TEXT_CLASS)))
        if isinstance(cls, str):
            if cls not in ("1", "text_bubble"):
                continue
        elif int(cls) != OGKALU_TEXT_CLASS:
            continue
        score = float(candidate.get("score", 0))
        if score < OGKALU_MIN_SCORE:
            continue
        x = float(candidate.get("x", 0))
        y = float(candidate.get("y", 0))
        width = float(candidate.get("width", 0))
        height = float(candidate.get("height", 0))
        if width <= 0 or height <= 0:
            continue
        x1 = max(0, int(round(x)))
        y1 = max(0, int(round(y)))
        x2 = int(round(x + width))
        y2 = int(round(y + height))
        if page_w > 0:
            x1 = min(x1, int(page_w))
            x2 = min(x2, int(page_w))
        if page_h > 0:
            y1 = min(y1, int(page_h))
            y2 = min(y2, int(page_h))
        if x2 <= x1 or y2 <= y1:
            continue
        filtered.append(
            {
                "x": x1,
                "y": y1,
                "width": x2 - x1,
                "height": y2 - y1,
                "score": score,
            }
        )
    missed = []
    for candidate in _dedupe_boxes(filtered, OGKALU_SLICE_IOU):
        if any(
            box_iou(candidate, known_box) >= MISSED_IOU
            or box_ioa(candidate, known_box) >= MISSED_IOA
            for known_box in known
        ):
            continue
        missed.append(candidate)
    return missed


class OgkaluFallbackDetector:
    """Opsiyonel ogkalu RT-DETR dedektoru. Bagimlilik/model yoksa sessizce kapali kalir."""

    def __init__(self, model_path=None):
        self.model_path = model_path or DEFAULT_ONNX_MODEL
        self.enabled = False
        self._np = None
        self._pil_image = None
        self._cv2 = None
        self._session = None
        self._image_input = None
        self._size_input = None
        self._output_names = []
        try:
            import numpy as np

            self._np = np
        except Exception:
            return
        try:
            from PIL import Image

            self._pil_image = Image
        except Exception:
            try:
                import cv2

                self._cv2 = cv2
            except Exception:
                return
        if not self.model_path or not os.path.isfile(self.model_path):
            return
        try:
            import onnxruntime as ort

            self._session = ort.InferenceSession(
                self.model_path, providers=["CPUExecutionProvider"]
            )
            inputs = [item.name for item in self._session.get_inputs()]
            self._image_input = "images" if "images" in inputs else (inputs[0] if inputs else "images")
            self._size_input = (
                "orig_target_sizes"
                if "orig_target_sizes" in inputs
                else (inputs[1] if len(inputs) > 1 else "orig_target_sizes")
            )
            self._output_names = [item.name for item in self._session.get_outputs()]
        except Exception:
            self._session = None
            return
        self.enabled = True

    @staticmethod
    def slice_ranges(height):
        height = int(height)
        if height <= OGKALU_SINGLE_PASS_MAX_HEIGHT:
            return [(0, height)]
        ranges = []
        start = 0
        while True:
            if start + OGKALU_SLICE_HEIGHT >= height:
                ranges.append((max(0, height - OGKALU_SLICE_HEIGHT), height))
                break
            ranges.append((start, start + OGKALU_SLICE_HEIGHT))
            start += OGKALU_SLICE_HEIGHT - OGKALU_SLICE_OVERLAP
        return ranges

    def _load_image(self, image_path):
        if self._pil_image is not None:
            return self._pil_image.open(image_path).convert("RGB")
        array = self._cv2.imread(image_path, self._cv2.IMREAD_COLOR)
        if array is None:
            raise ValueError("gorsel okunamadi")
        return self._cv2.cvtColor(array, self._cv2.COLOR_BGR2RGB)

    def _size(self, image):
        if self._pil_image is not None:
            return image.size
        return int(image.shape[1]), int(image.shape[0])

    def _crop(self, image, top, bottom):
        if self._pil_image is not None:
            return image.crop((0, top, image.size[0], bottom))
        return image[top:bottom, :, :]

    def _preprocess(self, image):
        if self._pil_image is not None:
            resized = image.resize((640, 640), self._pil_image.BILINEAR)
            array = self._np.asarray(resized, dtype=self._np.float32) / 255.0
        else:
            resized = self._cv2.resize(image, (640, 640), interpolation=self._cv2.INTER_LINEAR)
            array = resized.astype(self._np.float32) / 255.0
        return self._np.ascontiguousarray(self._np.transpose(array, (2, 0, 1))[None, ...])

    def _infer_slice(self, crop, slice_width, slice_height, offset_y, page_width, page_height):
        images = self._preprocess(crop)
        sizes = self._np.array([[slice_width, slice_height]], dtype=self._np.int64)
        outputs = self._session.run(
            self._output_names,
            {self._image_input: images, self._size_input: sizes},
        )
        output = dict(zip(self._output_names, outputs))
        labels = output.get("labels")
        boxes = output.get("boxes")
        scores = output.get("scores")
        if labels is None or boxes is None or scores is None:
            return []
        labels = labels[0]
        boxes = boxes[0]
        scores = scores[0]
        result = []
        for index in range(len(scores)):
            score = float(scores[index])
            if score < OGKALU_MIN_SCORE:
                continue
            if int(labels[index]) != OGKALU_TEXT_CLASS:
                continue
            x1, y1, x2, y2 = [float(value) for value in boxes[index]]
            gx1 = max(0.0, min(float(page_width), x1))
            gx2 = max(0.0, min(float(page_width), x2))
            gy1 = max(0.0, min(float(page_height), y1 + offset_y))
            gy2 = max(0.0, min(float(page_height), y2 + offset_y))
            if gx2 <= gx1 or gy2 <= gy1:
                continue
            result.append(
                {
                    "x": gx1,
                    "y": gy1,
                    "width": gx2 - gx1,
                    "height": gy2 - gy1,
                    "score": score,
                    "cls": OGKALU_TEXT_CLASS,
                }
            )
        return result

    def detect(self, image_path):
        if not self.enabled:
            return []
        try:
            image = self._load_image(image_path)
        except Exception:
            return []
        width, height = self._size(image)
        boxes = []
        for top, bottom in self.slice_ranges(height):
            crop = image if (top == 0 and bottom == height) else self._crop(image, top, bottom)
            try:
                boxes.extend(
                    self._infer_slice(crop, width, bottom - top, top, width, height)
                )
            except Exception:
                continue
        return _dedupe_boxes(boxes, OGKALU_SLICE_IOU)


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
    def __init__(
        self,
        koharu_url,
        tmp_dir,
        token="",
        koharu_timeout=60.0,
        run_timeout=240.0,
        ogkalu_detector=None,
    ):
        self.koharu_url = koharu_url
        self.tmp_dir = os.path.abspath(tmp_dir)
        self.token = token
        self.koharu_timeout = koharu_timeout
        self.run_timeout = run_timeout
        self.ogkalu_detector = ogkalu_detector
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

    def _run_stages(self, client, target, stages):
        run_id = client.call_json("run", {"target": target, "stages": stages})
        self._wait_run(client, run_id)

    def _run_with_translate_recovery(self, client, page_id, stages, hybrid):
        """Translate sema hatasinda sayfa, sonra blok bazli yeniden dener.

        Koharu bazi sayfalarda LLM'in fazladan anahtar uretmesi yuzunden tum
        translate run'ini 'output schema' hatasiyla dusurur. Tek blokta model
        semayi bozamaz; bu yuzden sayfa tekrari basarisizsa her metin blogu
        ayri ayri cevrilir. Tek blok hatasi digerlerini durdurmaz.

        Koharu translate yalniz hedef sayfanin metinlerini gonderir; projede
        kalan tampon sayfalar LLM baglamina girmez (canli kontrol: texts=N,
        N = sayfanin kendi blok sayisi).
        """
        try:
            self._run_stages(client, {"pages": [page_id]}, stages)
            return
        except BridgeError as error:
            if "translate" not in stages or not is_translate_schema_failure(error):
                raise
        print(
            "[bridge] translate sema hatasi; sayfa bazli tekrar deneniyor",
            flush=True,
        )
        try:
            self._run_stages(client, {"pages": [page_id]}, ["translate"])
            hybrid["translate_retry"] = "page"
            print("[bridge] translate_retry=page (sayfa tekrari basarili)", flush=True)
            return
        except BridgeError as error:
            if not is_translate_schema_failure(error):
                raise
            last_error = error
        page = client.call_json("get_page", {"page": page_id}) or {}
        block_ids = [
            block.get("id")
            for block in self._page_blocks(page)
            if block.get("id") and has_meaningful_text(self._rich_text(block.get("source")))
        ]
        recovered = 0
        for block_id in block_ids:
            try:
                self._run_stages(client, {"blocks": [block_id]}, ["translate"])
                recovered += 1
            except BridgeError as error:
                # Tek blok hatasi diger bloklarin cevrilmesini engellemez.
                last_error = error
        hybrid["translate_retry"] = "%d/%d" % (recovered, len(block_ids))
        print(
            "[bridge] translate_retry=%d/%d (blok bazli fallback)"
            % (recovered, len(block_ids)),
            flush=True,
        )
        if block_ids and recovered == 0:
            raise last_error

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

    def _ogkalu_active(self):
        detector = self.ogkalu_detector
        return detector is not None and bool(getattr(detector, "enabled", True))

    @staticmethod
    def _drop_layer_from_page(page, layer_id):
        def prune(items):
            kept = []
            for item in items or []:
                if not isinstance(item, dict):
                    continue
                if item.get("id") == layer_id:
                    continue
                if item.get("children"):
                    item["children"] = prune(item["children"])
                kept.append(item)
            return kept

        page["layers"] = prune(page.get("layers") or [])
        return page

    @staticmethod
    def _page_blocks(page):
        blocks = []

        def walk(layer):
            if not isinstance(layer, dict):
                return
            if layer.get("kind") == "block":
                blocks.append(layer)
            for child in layer.get("children") or []:
                walk(child)

        for layer in (page or {}).get("layers") or []:
            walk(layer)
        return blocks

    def _process_ogkalu_locked(
        self, client, page_id, image_path, stages, hybrid, restored_entries=None
    ):
        requested = list(stages)
        if "detect" in requested:
            run_id = client.call_json(
                "run",
                {"target": {"pages": [page_id]}, "stages": ["detect"]},
            )
            self._wait_run(client, run_id)
        page = client.call_json("get_page", {"page": page_id}) or {}
        size = page.get("size") or {}
        page_width = int(size.get("width") or 0)
        page_height = int(size.get("height") or 0)
        missed = []
        if "detect" in requested:
            try:
                candidates = self.ogkalu_detector.detect(image_path) or []
            except Exception as error:
                print("[bridge] ogkalu dedektor hatasi: %s" % error, flush=True)
                candidates = []
            koharu_boxes = [
                self._block_box(block)
                for block in self._page_blocks(page)
                if self._block_box(block) is not None
            ]
            missed = find_missed_boxes(candidates, koharu_boxes, page_width, page_height)
        added = []
        base_index = len(page.get("layers") or [])
        for offset, rect in enumerate(missed):
            bounds = {
                "x": int(rect["x"]),
                "y": int(rect["y"]),
                "width": int(rect["width"]),
                "height": int(rect["height"]),
            }
            layer = {
                "kind": "block",
                "role": "text",
                "source": {
                    "content": [],
                    "frame": {
                        "box": {
                            "bounds": bounds,
                            "fit": "shrink",
                            "anchor": "start",
                        }
                    },
                    "direction": "horizontal",
                    "language": "und",
                },
            }
            change = client.call_json(
                "edit",
                {
                    "label": "Bridge ogkalu add_layer",
                    "ops": [
                        {
                            "op": "add_layer",
                            "page": page_id,
                            "index": base_index + offset,
                            "layer": layer,
                        }
                    ],
                },
            )
            created = (change or {}).get("created") or []
            block_id = created[0].get("id") if len(created) >= 1 else None
            cleanup_id = created[2].get("id") if len(created) >= 3 else None
            if not block_id or not cleanup_id:
                print(
                    "[Bridge] ogkalu add_layer yaniti eksik: %s"
                    % json.dumps(change)[:200],
                    flush=True,
                )
                continue
            added.append(
                {
                    "block_id": block_id,
                    "cleanup_id": cleanup_id,
                    "rect": bounds,
                    "remove_when_empty": True,
                }
            )
            hybrid["added"] += 1
        remaining_stages = [stage for stage in requested if stage != "detect"]
        if remaining_stages:
            self._run_with_translate_recovery(
                client, page_id, remaining_stages, hybrid
            )
        page = client.call_json("get_page", {"page": page_id}) or {}
        entries = list(added) + list(restored_entries or [])
        if not entries:
            return page
        return self._finalize_added_blocks(client, page, entries, requested, hybrid)

    def _finalize_added_blocks(self, client, page, entries, requested, hybrid):
        """add_layer ile eklenen bloklarin orijinal metnini temizler.

        Anlamli metin varsa ve `inpaint` istendiyse cleanup katmanina area
        inpaint uygulanir; boylece Koharu'nun cevirisi altinda orijinal metin
        kalmaz (cift metin yok). Bos/noktalama metinlerde cizim korunur,
        inpaint atlanir.
        """
        blocks_by_id = {
            block.get("id"): block for block in self._page_blocks(page)
        }
        page_id = page.get("id")
        for entry in entries:
            block = blocks_by_id.get(entry["block_id"])
            text = self._rich_text((block or {}).get("source"))
            if not has_meaningful_text(text):
                hybrid["skipped_empty"] += 1
                if entry.get("remove_when_empty"):
                    try:
                        client.call_json(
                            "edit",
                            {
                                "label": "Bridge remove empty block",
                                "ops": [
                                    {
                                        "op": "remove_layer",
                                        "layer": entry["block_id"],
                                    }
                                ],
                            },
                        )
                        self._drop_layer_from_page(page, entry["block_id"])
                    except Exception as error:
                        print(
                            "[bridge] bos blok silinemedi %s: %s"
                            % (entry["block_id"], error),
                            flush=True,
                        )
                continue
            if "inpaint" not in requested:
                continue
            rect = entry["rect"]
            width, height = int(rect["width"]), int(rect["height"])
            if width * height > OGKALU_MAX_AREA:
                print(
                    "[Bridge] alan inpaint atlandi: kutu cok buyuk %dx%d "
                    "(%d px > %d)"
                    % (width, height, width * height, OGKALU_MAX_AREA),
                    flush=True,
                )
                continue
            try:
                run_id = client.call_json(
                    "run",
                    {
                        "target": {
                            "area": {
                                "page": page_id,
                                "area": {
                                    "rect": rect,
                                    "pixels": [255] * (width * height),
                                },
                                "prompt": None,
                                "onto": {"layer": entry["cleanup_id"]},
                            }
                        },
                        "stages": ["inpaint"],
                    },
                )
                self._wait_run(client, run_id)
                hybrid["inpainted"] += 1
            except Exception as error:
                print(
                    "[bridge] alan inpaint hatasi %s: %s"
                    % (entry["block_id"], error),
                    flush=True,
                )
        return page

    def _restore_blocks(self, client, page_id, blocks):
        """Mevcut algilanmis bloklari taze Koharu sayfasina geri koyar.

        Her istek ham gorseli yeni sayfa olarak ice aktardigi icin
        `inpaint,translate` gibi tespit icermeyen Stage'lerde bloklar yoktur.
        Donen kayitlar `add_layer` ile olusan blok/cleanup kimliklerini tasir;
        boylece orijinal metin alan inpaint'i ile silinebilir.
        """
        ops = []
        rects = []
        for item in blocks or []:
            if not isinstance(item, dict):
                continue
            text = str(item.get("text") or "").strip()
            if not text:
                continue
            try:
                left = int(item.get("left", 0))
                top = int(item.get("top", 0))
                right = int(item.get("right", left + 1))
                bottom = int(item.get("bottom", top + 1))
            except (TypeError, ValueError):
                continue
            layer = {
                "kind": "block",
                "role": "sfx" if item.get("is_sfx") else "text",
                "source": {
                    "content": [{"insert": text}],
                    "frame": {
                        "box": {
                            "bounds": {
                                "x": left,
                                "y": top,
                                "width": max(1, right - left),
                                "height": max(1, bottom - top),
                            },
                            "fit": "shrink",
                            "anchor": "start",
                        }
                    },
                    "direction": "horizontal",
                    "language": "und",
                },
            }
            ops.append(
                {
                    "op": "add_layer",
                    "page": page_id,
                    "index": len(ops),
                    "layer": layer,
                }
            )
            rects.append(
                {
                    "x": left,
                    "y": top,
                    "width": max(1, right - left),
                    "height": max(1, bottom - top),
                }
            )
        if not ops:
            return []
        change = client.call_json(
            "edit",
            {"label": "Bridge restore blocks", "ops": ops},
        )
        created = (change or {}).get("created") or []
        entries = []
        for index, rect in enumerate(rects):
            # add_layer her blok icin block + mask + cleanup katmani uretir.
            block = created[index * 3] if len(created) > index * 3 else None
            cleanup = created[index * 3 + 2] if len(created) > index * 3 + 2 else None
            block_id = (block or {}).get("id")
            cleanup_id = (cleanup or {}).get("id")
            if not block_id or not cleanup_id:
                print(
                    "[Bridge] restore add_layer yaniti eksik: index=%d" % index,
                    flush=True,
                )
                continue
            entries.append(
                {
                    "block_id": block_id,
                    "cleanup_id": cleanup_id,
                    "rect": rect,
                    "remove_when_empty": False,
                }
            )
        return entries

    def _process_page_locked(
        self, client, image_path, out_dir, stages, include_sfx, mode, blocks=None
    ):
        stages = list(stages)
        hybrid = {"added": 0, "inpainted": 0, "skipped_empty": 0}
        change = client.call_json("import", {"paths": [image_path]})
        page_id = self._created_page_id(change)
        if not page_id:
            raise BridgeError("koharu_import_failed", 500, json.dumps(change)[:500])
        self._remember_page_locked(client, page_id)
        restored = []
        if blocks and "detect" not in stages:
            restored = self._restore_blocks(client, page_id, blocks)
        if self._ogkalu_active():
            page = self._process_ogkalu_locked(
                client, page_id, image_path, stages, hybrid, restored_entries=restored
            )
        else:
            self._run_with_translate_recovery(client, page_id, stages, hybrid)
            page = client.call_json("get_page", {"page": page_id}) or {}
            if restored and "inpaint" in stages:
                page = self._finalize_added_blocks(
                    client, page, restored, stages, hybrid
                )
        cleaned = None
        if any(stage in stages for stage in ("inpaint", "translate")):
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
        return cleaned, width, height, bubbles, stats, hybrid

    def process_page(self, image_bytes, mime, stages, include_sfx, mode="clean", blocks=None):
        extension = ALLOWED_MIME.get(mime)
        if extension is None:
            raise BridgeError("unsupported_media_type", 415)
        started = time.time()
        request_id = uuid.uuid4().hex
        image_path = os.path.join(self.tmp_dir, "req_%s%s" % (request_id, extension))
        out_dir = os.path.join(self.tmp_dir, "out_%s" % request_id)
        with open(image_path, "wb") as file:
            file.write(image_bytes)
        try:
            with self.lock:
                client = None
                try:
                    client = self._client_locked()
                    cleaned, width, height, bubbles, stats, hybrid = self._process_page_locked(
                        client, image_path, out_dir, stages, include_sfx, mode, blocks=blocks
                    )
                except Exception:
                    self._reset_client_locked()
                    raise
            duration_ms = int((time.time() - started) * 1000)
            translated = sum(1 for bubble in bubbles if bubble.get("translated_text"))
            print(
                "[Bridge] mode=%s %dx%d -> Koharu blocks=%d, ogkalu_added=%d "
                "(inpainted=%d, skipped_empty=%d), sent=%d, translated=%d in %d ms"
                % (
                    mode,
                    width,
                    height,
                    stats["blocks"],
                    hybrid["added"],
                    hybrid["inpainted"],
                    hybrid["skipped_empty"],
                    stats["sent"],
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
            if cleaned is None:
                # detect,recognize: export/inpaint atlandi, sayfa gorseli yok.
                payload["is_full_rendered"] = False
            elif "translate" in stages:
                # translate asamasi sonrasi export: Koharu'nun kendi font ve
                # yerlesimiyle bitmis sayfa.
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
            mode_raw = (query.get("mode") or [""])[0].strip().lower()
            if mode_raw and mode_raw not in ALLOWED_MODES:
                self._json(400, {"ok": False, "error": "bad_mode"})
                return
            stages_raw = (query.get("stages") or [""])[0].strip()
            if stages_raw:
                stages = [s.strip() for s in stages_raw.split(",") if s.strip()]
                mode = "full" if "translate" in stages else "clean"
            elif mode_raw:
                # mode=full: Koharu tam hatti (ceviri dahil) -> bitmis sayfa render'i.
                mode = mode_raw
                stages = ["detect", "recognize", "inpaint"] + (
                    ["translate"] if mode == "full" else []
                )
            else:
                mode = "clean"
                stages = ["detect", "recognize", "inpaint"]
            if not stages or any(s not in ALLOWED_STAGES for s in stages):
                self._json(400, {"ok": False, "error": "bad_stages"})
                return
            blocks = None
            blocks_header = self.headers.get("X-Bridge-Blocks")
            if blocks_header:
                try:
                    decoded = base64.b64decode(blocks_header).decode("utf-8")
                    blocks = json.loads(decoded)
                    if not isinstance(blocks, list):
                        raise ValueError("blocks must be a list")
                except Exception:
                    self._json(400, {"ok": False, "error": "bad_blocks"})
                    return
            include_sfx = (query.get("include_sfx") or ["1"])[0] not in ("0", "false", "no")
            try:
                result = bridge.process_page(
                    body, mime, stages, include_sfx, mode=mode, blocks=blocks
                )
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


def build_argument_parser():
    parser = argparse.ArgumentParser(description="Koharu PC Bridge")
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument("--koharu-url", default="http://127.0.0.1:7878/mcp")
    parser.add_argument("--token", default="")
    parser.add_argument("--tmp-dir", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "tmp"))
    parser.add_argument("--koharu-timeout", type=float, default=60.0)
    parser.add_argument("--run-timeout", type=float, default=240.0)
    parser.add_argument("--onnx-model", default=DEFAULT_ONNX_MODEL)
    parser.add_argument("--no-ogkalu", action="store_true")
    return parser


def main(argv=None):
    parser = build_argument_parser()
    args = parser.parse_args(argv)

    detector = None
    if not args.no_ogkalu:
        detector = OgkaluFallbackDetector(args.onnx_model)
    bridge = KoharuBridge(
        koharu_url=args.koharu_url,
        tmp_dir=args.tmp_dir,
        token=args.token,
        koharu_timeout=args.koharu_timeout,
        run_timeout=args.run_timeout,
        ogkalu_detector=detector,
    )
    server = ThreadingHTTPServer((args.host, args.port), make_handler(bridge))
    server.daemon_threads = True
    print("Koharu PC Bridge v%d" % BRIDGE_VERSION, flush=True)
    print("Koharu MCP: %s" % args.koharu_url, flush=True)
    print(
        "Ogkalu fallback: %s"
        % ("ACIK" if detector is not None and detector.enabled else "kapali"),
        flush=True,
    )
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
