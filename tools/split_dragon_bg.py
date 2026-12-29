#!/usr/bin/env python3
"""Split the Fukivo dragon background into three theme-ready WebP layers.

Outputs (app/src/main/res/drawable-nodpi/):
  - dragon_base_light.webp  opaque light-theme base, blue regions neutralized
  - dragon_base_dark.webp   RGBA dark-theme base (outer paper cut out with
                            feathered alpha; natural ivory dragon, black ink and
                            clouds preserved, subtle silver edge glow)
  - dragon_accent_mask.webp RGBA soft well-masked mask of only the blue regions,
                            with luminance shading normalized to ~200-255
Also writes diagnostic previews into .diagnostic_work/tmp/.
"""

from __future__ import annotations

import sys
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

DEFAULT_SOURCE = Path(r"D:\Appdata\Opencode Tools\Opencode Proje\dragon_bg.png")
TARGET_WIDTH = 1080

# Steel-blue window (degrees, saturation/value in 0..1).
BLUE_HUE_LO, BLUE_HUE_INNER_LO, BLUE_HUE_INNER_HI, BLUE_HUE_HI = 170.0, 183.0, 238.0, 250.0
BLUE_SAT_LO, BLUE_SAT_HI = 0.04, 0.13
BLUE_VAL_LO, BLUE_VAL_HI = 0.12, 0.20

ORIGINAL_BLUE_LIGHT = (0x5E, 0x86, 0xA4)
ORIGINAL_BLUE_DARK = (0x7A, 0xA7, 0xC7)
LIGHT_BG = (0xFA, 0xF7, 0xF2)
DARK_BG = (0x0E, 0x0F, 0x12)
AMOLED_BG = (0x00, 0x00, 0x00)
PREVIEW_PURPLE_LIGHT = (0x5F, 0x56, 0xC8)  # Lavender40
PREVIEW_PURPLE_DARK = (0xC3, 0xBF, 0xF5)   # Lavender80
PREVIEW_AMBER_DARK = (0xFB, 0xBF, 0x24)    # Amber80
PREVIEW_PINK_DARK = (0xF4, 0x8F, 0xB1)     # Rose accent
DARK_BASE_OPACITY = 0.50
DARK_VEIL_ALPHA = 0.12


def smoothstep(edge0: float, edge1: float, x: np.ndarray) -> np.ndarray:
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def rgb_to_hsv(rgb: np.ndarray) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    mx = rgb.max(axis=-1)
    mn = rgb.min(axis=-1)
    d = mx - mn
    h = np.zeros_like(mx)
    m = d > 1e-6
    rm = m & (mx == r)
    gm = m & (mx == g) & ~rm
    bm = m & ~rm & ~gm
    h[rm] = ((g[rm] - b[rm]) / d[rm] * 60.0) % 360.0
    h[gm] = ((b[gm] - r[gm]) / d[gm] * 60.0 + 120.0) % 360.0
    h[bm] = ((r[bm] - g[bm]) / d[bm] * 60.0 + 240.0) % 360.0
    s = np.zeros_like(mx)
    np.divide(d, mx, out=s, where=mx > 1e-6)
    v = mx / 255.0
    return h, s, v


def luminance(rgb: np.ndarray) -> np.ndarray:
    return (0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]) / 255.0


def blur_mask(mask: np.ndarray, radius: float = 1.2) -> np.ndarray:
    img = Image.fromarray(np.clip(mask * 255.0, 0, 255).astype(np.uint8), mode="L")
    blurred = img.filter(ImageFilter.GaussianBlur(radius=radius))
    return np.asarray(blurred).astype(np.float32) / 255.0


def exterior_paper_mask(rgb: np.ndarray) -> np.ndarray:
    """Return the outer paper region connected to the image border.

    Only warm, bright, low-saturation paper pixels are flood-filled. Enclosed
    dragon scales, eye whites and cloud interiors therefore remain untouched.
    """
    red, green, blue = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    lum = luminance(rgb)
    mx = rgb.max(axis=-1)
    mn = rgb.min(axis=-1)
    sat = np.divide(mx - mn, mx, out=np.zeros_like(mx), where=mx > 1e-6)
    paper_like = (
        (lum > 0.80)
        & (sat < 0.16)
        & ((red - blue) > 4)
        & ((red - blue) < 32)
        & ((red - green) > -2)
        & ((green - blue) > -2)
    )
    mask = Image.fromarray((paper_like * 255).astype(np.uint8), mode="L").copy()
    height, width = paper_like.shape
    seeds = []
    for x in range(0, width, 10):
        seeds.append((x, 0))
        seeds.append((x, height - 1))
    for y in range(0, height, 10):
        seeds.append((0, y))
        seeds.append((width - 1, y))
    for seed in seeds:
        if mask.getpixel(seed) == 255:
            ImageDraw.floodfill(mask, seed, 128, thresh=0)
    exterior = np.asarray(mask) == 128
    return exterior


def remove_small_foreground_specks(fg: np.ndarray, min_area: int = 16) -> np.ndarray:
    """Drop isolated paper wrinkles/specks outside the main drawing."""
    height, width = fg.shape
    visited = np.zeros_like(fg, dtype=bool)
    kept = np.zeros_like(fg, dtype=bool)
    for y in range(height):
        for x in range(width):
            if not fg[y, x] or visited[y, x]:
                continue
            queue = deque([(y, x)])
            visited[y, x] = True
            pixels = []
            while queue:
                cy, cx = queue.popleft()
                pixels.append((cy, cx))
                for dy in (-1, 0, 1):
                    for dx in (-1, 0, 1):
                        ny, nx = cy + dy, cx + dx
                        if (
                            0 <= ny < height
                            and 0 <= nx < width
                            and fg[ny, nx]
                            and not visited[ny, nx]
                        ):
                            visited[ny, nx] = True
                            queue.append((ny, nx))
            if len(pixels) >= min_area:
                for cy, cx in pixels:
                    kept[cy, cx] = True
    return kept


def build_dark_layer(base_light: Image.Image) -> Image.Image:
    """Build dark-theme RGBA layer without inverting the dragon artwork."""
    rgb = np.asarray(base_light).astype(np.float32)
    exterior = exterior_paper_mask(rgb)
    foreground = remove_small_foreground_specks(~exterior)

    # Feathered cut-out: no paper film outside, subtle anti-aliased silhouette.
    soft_fg = blur_mask(foreground.astype(np.float32), radius=1.1)
    fg_alpha = soft_fg * 0.92

    # Lift only the light/mid tones toward warm ivory; black ink lines, pupils
    # and inner shadows keep their original dark values.
    lum = luminance(rgb)
    highlight = smoothstep(0.18, 0.55, lum)
    lifted_lum = np.clip(lum + (0.985 - lum) * 0.65 * highlight, 0.0, 1.0)
    scale = np.divide(lifted_lum, np.maximum(lum, 1e-4))
    fg_rgb = np.clip(rgb * scale[..., None], 0.0, 255.0)
    ivory = np.array([246.0, 242.0, 231.0], dtype=np.float32)
    warm = smoothstep(0.55, 0.85, lifted_lum)[..., None] * 0.25
    fg_rgb = fg_rgb * (1 - warm) + ivory[None, None, :] * warm

    # Subtle 2-3 px silver-paper glow behind the silhouette so whiskers, horns
    # and flame strokes stay readable on pure black.
    blurred_fg = blur_mask(foreground.astype(np.float32), radius=2.2)
    glow_alpha = np.clip(blurred_fg * 1.5, 0.0, 1.0) * 0.32
    glow_alpha *= 1 - np.clip(soft_fg * 0.75, 0.0, 1.0)
    out_alpha = fg_alpha + glow_alpha * (1 - fg_alpha)
    glow_rgb = np.array([0xD8, 0xD6, 0xCF], dtype=np.float32)
    out_rgb = np.zeros_like(rgb)
    np.divide(
        fg_rgb * fg_alpha[..., None]
        + glow_rgb[None, None, :] * (glow_alpha * (1 - fg_alpha))[..., None],
        out_alpha[..., None],
        out=out_rgb,
        where=out_alpha[..., None] > 1e-4,
    )
    dark_rgba = np.concatenate(
        [
            np.clip(out_rgb, 0, 255),
            np.clip(out_alpha * 255.0, 0, 255)[..., None],
        ],
        axis=-1,
    )
    return Image.fromarray(dark_rgba.astype(np.uint8), "RGBA")


def build_layers(source: Path) -> tuple[Image.Image, Image.Image, Image.Image]:
    im = Image.open(source).convert("RGB")
    target_h = round(im.height * TARGET_WIDTH / im.width)
    im = im.resize((TARGET_WIDTH, target_h), Image.LANCZOS)
    rgb = np.asarray(im).astype(np.float32)
    h, s, v = rgb_to_hsv(rgb)
    lum = luminance(rgb)

    # --- Soft accent mask (only the steel-blue regions) ----------------------
    hue_score = smoothstep(BLUE_HUE_LO, BLUE_HUE_INNER_LO, h) * (
        1.0 - smoothstep(BLUE_HUE_INNER_HI, BLUE_HUE_HI, h)
    )
    sat_score = smoothstep(BLUE_SAT_LO, BLUE_SAT_HI, s)
    val_score = smoothstep(BLUE_VAL_LO, BLUE_VAL_HI, v)
    accent_alpha = hue_score * sat_score * val_score
    # Clean isolated specks while keeping soft edges.
    accent_alpha = blur_mask(accent_alpha, radius=1.0)
    accent_alpha = np.clip((accent_alpha - 0.02) / 0.92, 0.0, 1.0)

    # --- Neutralization mask: suppress even residual blue tint globally ------
    broad_hue = smoothstep(152.0, 172.0, h) * (1.0 - smoothstep(252.0, 272.0, h))
    broad_sat = smoothstep(0.012, 0.075, s)
    neutral_mask = np.maximum(accent_alpha, broad_hue * broad_sat)
    neutral_mask = blur_mask(neutral_mask, radius=0.8)

    # Neutral gray at the same perceptual luminance, lifted gently toward paper
    # so the layer under the tinted mask keeps only soft shading.
    paper_lum = float(np.percentile(lum, 96))
    gray_lum = lum + (paper_lum - lum) * 0.18
    gray = np.clip(gray_lum * 255.0, 0, 255)
    base_light_rgb = np.stack([rgb[..., 0] * (1 - neutral_mask) + gray * neutral_mask,
                               rgb[..., 1] * (1 - neutral_mask) + gray * neutral_mask,
                               rgb[..., 2] * (1 - neutral_mask) + gray * neutral_mask], axis=-1)

    # --- Base light (opaque) --------------------------------------------------
    base_light = Image.fromarray(np.clip(base_light_rgb, 0, 255).astype(np.uint8), "RGB")

    # --- Base dark (RGBA) -----------------------------------------------------
    # Cut out only the outer paper; keep the original dragon, ink and clouds
    # upright instead of inverting them into a negative.
    base_dark = build_dark_layer(base_light)

    # --- Accent mask (RGBA) ---------------------------------------------------
    blue_sel = accent_alpha > 0.45
    if blue_sel.any():
        p_lo, p_hi = np.percentile(lum[blue_sel], [4, 96])
    else:
        p_lo, p_hi = 0.0, 1.0
    if p_hi - p_lo < 1e-4:
        p_hi = p_lo + 1e-4
    norm = np.clip((lum - p_lo) / (p_hi - p_lo), 0.0, 1.0)
    shade = 198.0 + 57.0 * norm
    shade_rgb = np.stack([shade, shade, shade], axis=-1)
    mask_alpha = np.where(accent_alpha > 0.015, accent_alpha, 0.0)
    mask_rgba = np.concatenate([
        np.clip(shade_rgb, 0, 255),
        np.clip(mask_alpha * 255.0, 0, 255)[..., None],
    ], axis=-1)
    accent_mask = Image.fromarray(mask_rgba.astype(np.uint8), "RGBA")

    # Print diagnostics: real histogram + coverage.
    hist, edges = np.histogram(h[s > 0.15], bins=36, range=(0, 360))
    top = sorted(
        ((int(c), float(edges[i]), float(edges[i + 1])) for i, c in enumerate(hist)),
        reverse=True,
    )[:4]
    print(f"scaled={im.size} paper_lum={paper_lum:.3f}")
    print("top hue bins (deg, count): " + ", ".join(f"{lo:.0f}-{hi:.0f}:{c}" for c, lo, hi in top))
    print(
        "blue pixels: h %.0f-%.0f s %.2f-%.2f v %.2f-%.2f"
        % (
            np.percentile(h[accent_alpha > 0.5], 1),
            np.percentile(h[accent_alpha > 0.5], 99),
            np.percentile(s[accent_alpha > 0.5], 1),
            np.percentile(s[accent_alpha > 0.5], 99),
            np.percentile(v[accent_alpha > 0.5], 1),
            np.percentile(v[accent_alpha > 0.5], 99),
        )
    )
    print(
        "accent coverage: %.2f%% opaque, %.2f%% soft"
        % (
            100.0 * float((accent_alpha > 0.9).mean()),
            100.0 * float((accent_alpha > 0.05).mean()),
        )
    )
    return base_light, base_dark, accent_mask


def composite_preview(
    base: Image.Image,
    accent_mask: Image.Image,
    *,
    bg: tuple[int, int, int],
    dark: bool,
    base_opacity: float,
    accent_tint: tuple[int, int, int],
    veil_alpha: float,
    size: tuple[int, int] = (540, 960),
) -> Image.Image:
    base_img = base.resize(size, Image.LANCZOS).convert("RGBA")
    mask_img = accent_mask.resize(size, Image.LANCZOS).convert("RGBA")
    b = np.asarray(base_img).astype(np.float32)
    m = np.asarray(mask_img).astype(np.float32)
    canvas = np.empty((size[1], size[0], 3), dtype=np.float32)
    canvas[..., 0] = bg[0]
    canvas[..., 1] = bg[1]
    canvas[..., 2] = bg[2]
    base_rgb = b[..., :3]
    base_a = (b[..., 3] / 255.0) * base_opacity
    canvas = canvas * (1 - base_a[..., None]) + base_rgb * base_a[..., None]
    tint = np.array(accent_tint, dtype=np.float32)
    acc_rgb = m[..., :3] * (tint[None, None, :] / 255.0)
    acc_a = m[..., 3] / 255.0
    canvas = canvas * (1 - acc_a[..., None]) + acc_rgb * acc_a[..., None]
    canvas = canvas * (1 - veil_alpha) + np.array(bg, dtype=np.float32) * veil_alpha
    return Image.fromarray(np.clip(canvas, 0, 255).astype(np.uint8), "RGB")


def main() -> int:
    source = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_SOURCE
    if not source.is_file():
        print(f"HATA: kaynak görsel bulunamadı: {source}", file=sys.stderr)
        return 1
    repo = Path(__file__).resolve().parent.parent
    out_dir = repo / "app" / "src" / "main" / "res" / "drawable-nodpi"
    diag_dir = repo / ".diagnostic_work" / "tmp"
    out_dir.mkdir(parents=True, exist_ok=True)
    diag_dir.mkdir(parents=True, exist_ok=True)

    base_light, base_dark, accent_mask = build_layers(source)

    outputs = {
        "dragon_base_light.webp": (base_light, {"quality": 76, "method": 6}),
        "dragon_base_dark.webp": (
            base_dark,
            {"quality": 74, "method": 6, "alpha_quality": 88},
        ),
        "dragon_accent_mask.webp": (
            accent_mask,
            {"quality": 80, "method": 6, "alpha_quality": 90},
        ),
    }
    total = 0
    for name, (img, opts) in outputs.items():
        path = out_dir / name
        img.save(path, "WEBP", **opts)
        size = path.stat().st_size
        total += size
        print(f"{name}: {img.size} {img.mode} {size} bytes")
    print(f"total: {total} bytes ({total / 1024:.1f} KB)")

    previews = [
        (
            "preview_1_light_original.png",
            base_light,
            dict(bg=LIGHT_BG, dark=False, base_opacity=0.90,
                 accent_tint=ORIGINAL_BLUE_LIGHT, veil_alpha=0.10),
        ),
        (
            "preview_2_light_purple.png",
            base_light,
            dict(bg=LIGHT_BG, dark=False, base_opacity=0.90,
                 accent_tint=PREVIEW_PURPLE_LIGHT, veil_alpha=0.10),
        ),
        (
            "preview_3_dark_purple.png",
            base_dark,
            dict(bg=DARK_BG, dark=True, base_opacity=DARK_BASE_OPACITY,
                 accent_tint=PREVIEW_PURPLE_DARK, veil_alpha=DARK_VEIL_ALPHA),
        ),
        (
            "preview_4_amoled_amber.png",
            base_dark,
            dict(bg=AMOLED_BG, dark=True, base_opacity=DARK_BASE_OPACITY,
                 accent_tint=PREVIEW_AMBER_DARK, veil_alpha=DARK_VEIL_ALPHA),
        ),
        (
            "dark_white_dragon_pink.png",
            base_dark,
            dict(bg=DARK_BG, dark=True, base_opacity=DARK_BASE_OPACITY,
                 accent_tint=PREVIEW_PINK_DARK, veil_alpha=DARK_VEIL_ALPHA),
        ),
        (
            "amoled_white_dragon_amber.png",
            base_dark,
            dict(bg=AMOLED_BG, dark=True, base_opacity=DARK_BASE_OPACITY,
                 accent_tint=PREVIEW_AMBER_DARK, veil_alpha=DARK_VEIL_ALPHA),
        ),
    ]
    for name, base, kwargs in previews:
        preview = composite_preview(base, accent_mask, **kwargs)
        path = diag_dir / name
        preview.save(path, "PNG", optimize=True)
        print(f"preview: {path} ({path.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
