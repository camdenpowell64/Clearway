#!/usr/bin/env python3
"""
Photo-theme image pipeline for Clearway (Earth and Space themes).

Reads original photos from themes-src/{earth,space}/ (gitignored), writes 1920x1080 WebP frames
and manifest.json into app/src/main/assets/themes/<theme>/.
Placement (cover or pad) per image comes from tools/themes/placements.json. Deterministic and idempotent.
"""
import argparse
import io
import json
import math
import os

import cv2
import numpy as np
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = {"earth": os.path.join(ROOT, "themes-src", "earth"), "space": os.path.join(ROOT, "themes-src", "space")}
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "themes")
PLACE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "placements.json")

W, H = 1920, 1080
MAX_UPSCALE = 1.5
WEBP_Q, WEBP_MIN_Q, WEBP_MAX_KB = 84, 55, 300

HEADER = (400, 80, 1520, 600)
DOCK = (380, 684, 1540, 984)
TEXT_RGB = np.array([0xF3, 0xEF, 0xE7], float)
TEXT_ALPHA = 0.85
CONTRAST_HEADER = 4.5
CONTRAST_DOCK = 3.0
SCRIM_MIN, SCRIM_MAX = 0.10, 0.65
CONTRAST_PCT = 20
TOP_SHAPE = (520, 800)
BOT_SHAPE = (600, 780)
NIGHT_DIM = {"day": 1.0, "darker": 0.58, "darkest": 0.42}
NIGHT_TEXT = {"day": (0xF3, 0xEF, 0xE7), "darker": (0xC9, 0xC6, 0xBF), "darkest": (0xBD, 0xBA, 0xB3)}
PAD_EDGE_MAX_MEAN = 14.0
PAD_FEATHER_PX = 48
GLASS_DARKEN = 0.15


def _to_lin(c):
    v = c / 255.0
    return np.where(v <= 0.04045, v / 12.92, ((v + 0.055) / 1.055) ** 2.4)


def _from_lin(v):
    return np.where(v <= 0.0031308, 12.92 * v, 1.055 * np.power(np.maximum(v, 0), 1 / 2.4) - 0.055)


def rgb_to_oklab(rgb):
    r, g, b = _to_lin(rgb[..., 0]), _to_lin(rgb[..., 1]), _to_lin(rgb[..., 2])
    l = np.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    m = np.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    s = np.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return np.stack([
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    ], -1)


def hex_to_oklch(h):
    v = int(h.lstrip("#"), 16)
    lab = rgb_to_oklab(np.array([(v >> 16) & 255, (v >> 8) & 255, v & 255], float))
    return float(lab[0]), float(math.hypot(lab[1], lab[2])), float(math.degrees(math.atan2(lab[2], lab[1])) % 360)


def _lin(L, C, h):
    a, b = C * math.cos(math.radians(h)), C * math.sin(math.radians(h))
    l = (L + 0.3963377774 * a + 0.2158037573 * b) ** 3
    m = (L - 0.1055613458 * a - 0.0638541728 * b) ** 3
    s = (L - 0.0894841775 * a - 1.2914855480 * b) ** 3
    return (
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
    )


def _in_gamut(v):
    return all(-0.0005 < x < 1.0005 for x in v)


def oklch_to_hex(L, C, h):
    v = _lin(L, C, h)
    if not _in_gamut(v):
        lo, hi = 0.0, C
        for _ in range(24):
            mid = (lo + hi) / 2
            if _in_gamut(_lin(L, mid, h)):
                lo = mid
            else:
                hi = mid
        v = _lin(L, lo, h)
    ch = [int(round(float(_from_lin(np.clip(x, 0, 1))) * 255)) for x in v]
    return "#%02X%02X%02X" % tuple(ch)


FOREST_ACCENT = "#52B788"
FOREST_L, FOREST_C, FOREST_HUE = hex_to_oklch(FOREST_ACCENT)
ACCENT_SCALE_MIN, ACCENT_SCALE_MAX = 0.60, 0.95
WEAK_CHROMA, WEAK_SCALE = 0.06, 0.35


def accent_from(hue, scale):
    return oklch_to_hex(FOREST_L, FOREST_C * scale, hue)


def pick_accent(rgb_img):
    small = cv2.resize(rgb_img, (256, 144), interpolation=cv2.INTER_AREA).reshape(-1, 3).astype(float)
    lab = rgb_to_oklab(small)
    L, C = lab[:, 0], np.hypot(lab[:, 1], lab[:, 2])
    ok = (C > 0.05) & (L > 0.28) & (L < 0.92)
    if ok.sum() < 0.01 * len(lab):
        mean = rgb_to_oklab(small.mean(0))
        return float(math.degrees(math.atan2(mean[2], mean[1])) % 360), ACCENT_SCALE_MIN, 0.0
    pts = lab[ok].astype(np.float32)
    K = 6
    cv2.setRNGSeed(1234)
    _, labels, centers = cv2.kmeans(pts, K, None, (cv2.TERM_CRITERIA_EPS + cv2.TERM_CRITERIA_MAX_ITER, 30, 0.2), 4, cv2.KMEANS_PP_CENTERS)
    best, best_s = None, -1
    for k in range(K):
        frac = float((labels == k).mean())
        c = float(math.hypot(centers[k][1], centers[k][2]))
        score = (frac ** 0.45) * c
        if score > best_s:
            best, best_s = k, score
    a, b = float(centers[best][1]), float(centers[best][2])
    c = math.hypot(a, b)
    if c < WEAK_CHROMA:
        return float(math.degrees(math.atan2(b, a)) % 360), WEAK_SCALE, float((labels == best).mean())
    return float(math.degrees(math.atan2(b, a)) % 360), float(np.clip(c / FOREST_C, ACCENT_SCALE_MIN, ACCENT_SCALE_MAX)), float((labels == best).mean())


def luminance(rgb):
    lin = _to_lin(rgb)
    return 0.2126 * lin[..., 0] + 0.7152 * lin[..., 1] + 0.0722 * lin[..., 2]


def smoothstep(a, b, y):
    t = np.clip((y - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def top_shape():
    return 1 - smoothstep(TOP_SHAPE[0], TOP_SHAPE[1], np.arange(H, dtype=float))


def bot_shape():
    return smoothstep(BOT_SHAPE[0], BOT_SHAPE[1], np.arange(H, dtype=float))


def contrast_pct(rgb_small, region, text_rgb, alpha=TEXT_ALPHA):
    x0, y0, x1, y1 = region
    bg = rgb_small[y0:y1, x0:x1].reshape(-1, 3)
    eff = alpha * np.array(text_rgb, float) + (1 - alpha) * bg
    ratio = (luminance(eff) + 0.05) / (luminance(bg) + 0.05)
    return float(np.percentile(ratio, CONTRAST_PCT))


def scrimmed(rgb, st, sb):
    f = (st * top_shape())[:, None, None]
    g = (sb * bot_shape())[:, None, None]
    return rgb * (1 - f) * (1 - g)


def solve_scrim(rgb, region, target, which, other=0.0):
    def ach(s):
        img = scrimmed(rgb, s, other) if which == "top" else scrimmed(rgb, other, s)
        return contrast_pct(img, region, TEXT_RGB)
    if ach(SCRIM_MIN) >= target:
        return SCRIM_MIN, ach(SCRIM_MIN)
    if ach(SCRIM_MAX) < target:
        return SCRIM_MAX, ach(SCRIM_MAX)
    lo, hi = SCRIM_MIN, SCRIM_MAX
    for _ in range(14):
        mid = (lo + hi) / 2
        if ach(mid) >= target:
            hi = mid
        else:
            lo = mid
    return round(hi, 3), ach(hi)


FOREST_STAGE_ACCENT = {"day": "#52B788", "darker": "#46916E", "darkest": "#387056"}
ACCENT_REGIONS = {
    "headerIcon": [(576, 66, 606, 86)],
    "dockDots": [(243, 444, 260, 458), (351, 444, 368, 458)],
    "pillGlow": [(188, 474, 772, 500)],
    "calPill": [(698, 18, 928, 72)],
}
GLASS_REGIONS = {"dockDots", "pillGlow", "calPill"}
MIN_DE_MEDIAN, MIN_DE_P10, MIN_CONTRAST, MIN_CONTRAST_P70 = 0.12, 0.08, 3.0, 2.2
L_STEPS = (0.0, 0.04, 0.08, 0.12, 0.16, 0.20, 0.24)
NEUTRAL_L_STEPS = (0.08, 0.14, 0.20, 0.26, 0.30)


def stage_accent(hue, scale, stage, dl=0.0):
    l0, c0, h0 = hex_to_oklch(FOREST_STAGE_ACCENT[stage])
    shifted = oklch_to_hex(l0, c0 * scale, h0 + (hue - FOREST_HUE))
    if dl == 0:
        return shifted
    l1, c1, h1 = hex_to_oklch(shifted)
    return oklch_to_hex(l1 + dl, c1, h1)


def _hex_rgb(h):
    v = int(h.lstrip("#"), 16)
    return np.array([(v >> 16) & 255, (v >> 8) & 255, v & 255], float)


def stage_backgrounds(dec, st, sb):
    small = cv2.resize(dec.astype(np.float32), (960, 540), interpolation=cv2.INTER_AREA)
    f = (st * top_shape())[::2][:540, None, None]
    g = (sb * bot_shape())[::2][:540, None, None]
    base = small * (1 - f) * (1 - g)
    return {k: base * NIGHT_DIM[k] for k in ("day", "darker", "darkest")}


def region_pixels(bgs):
    out = {}
    for stage, img in bgs.items():
        out[stage] = {}
        for name, rects in ACCENT_REGIONS.items():
            px = np.concatenate([img[y0:y1, x0:x1].reshape(-1, 3) for x0, y0, x1, y1 in rects])
            out[stage][name] = px * 0.96 + 255 * 0.04 if name in GLASS_REGIONS else px
    return out


def accent_metrics(acc_hex_by_stage, pixels):
    worst, wm = None, 1e9
    for stage, regs in pixels.items():
        acc = _hex_rgb(acc_hex_by_stage[stage])
        alab, ay = rgb_to_oklab(acc), float(luminance(acc))
        for name, px in regs.items():
            lab = rgb_to_oklab(px)
            med = np.median(lab, axis=0)
            de = np.linalg.norm(lab - alab, axis=1)
            de_med, de_p10 = float(np.linalg.norm(med - alab)), float(np.percentile(de, 10))
            by = float(luminance(np.median(px, axis=0)))
            ratio = (max(ay, by) + 0.05) / (min(ay, by) + 0.05)
            b70 = float(np.percentile(luminance(px), 70))
            r70 = (max(ay, b70) + 0.05) / (min(ay, b70) + 0.05)
            m = min(de_med / MIN_DE_MEDIAN, de_p10 / MIN_DE_P10, ratio / MIN_CONTRAST, r70 / MIN_CONTRAST_P70)
            if m < wm:
                wm, worst = m, {"region": name, "stage": stage, "dE": round(de_med, 3), "dEp10": round(de_p10, 3), "contrast": round(ratio, 2)}
    return wm, worst


def fix_accent(pixels, hue, scale, mode):
    def evaluate(h, c, dl):
        return accent_metrics({s: stage_accent(h, c, s, dl) for s in pixels}, pixels)
    best = None
    def consider(h, c, dl, reason):
        nonlocal best
        m, w = evaluate(h, c, dl)
        if best is None or m > best[5]:
            best = (h, c, dl, reason, w, m)
        return m >= 1
    for dl in L_STEPS:
        if consider(hue, scale, dl, None if dl == 0 else f"lightness +{dl:.2f}"):
            return best[:5] + (best[5],)
    if mode == "photo":
        for c2 in sorted({min(scale * 1.25, 1.0), 1.0}):
            if c2 <= scale:
                continue
            for dl in L_STEPS:
                if consider(hue, c2, dl, f"chroma x{c2:.2f}" + (f", lightness +{dl:.2f}" if dl else "")):
                    return best[:5] + (best[5],)
        for dh in (10, -10, 20, -20, 30, -30):
            for c2 in (scale, 1.0):
                for dl in L_STEPS:
                    if consider((hue + dh) % 360, c2, dl, f"hue {dh:+d}" + (f", chroma x{c2:.2f}" if c2 != scale else "") + (f", lightness +{dl:.2f}" if dl else "")):
                        return best[:5] + (best[5],)
        for dl in NEUTRAL_L_STEPS:
            if consider(hue, 0.0, dl, f"neutral (lightness +{dl:.2f})"):
                return best[:5] + (best[5],)
    elif mode == "starlight":
        for dl in (0.20,):
            if consider(hue, scale, dl, f"lightness +{dl:.2f}"):
                return best[:5] + (best[5],)
    return best[:5] + (best[5],)


def accent_entry(dec, st, sb, raw_hue, raw_scale, star):
    px = region_pixels(stage_backgrounds(dec, st, sb))
    h, c, dl, why, worst, m = fix_accent(px, raw_hue, raw_scale, "photo")
    e = {
        "accent": stage_accent(h, c, "day", dl), "accentHue": round(h, 1), "accentChroma": round(c, 3), "accentDL": dl,
        "accentHueRaw": round(raw_hue, 1), "accentChromaRaw": round(raw_scale, 3), "accentRaw": stage_accent(raw_hue, raw_scale, "day"),
        "accentAdjusted": why, "accentWorst": worst, "accentPass": m >= 1,
    }
    if star:
        _, _, sdl, swhy, sworst, sm = fix_accent(px, star["hue"], star["chroma"], "starlight")
        e.update({
            "starlightDL": sdl, "starlightAdjusted": swhy, "starlightWorst": sworst, "starlightPass": sm >= 1,
            "starlight": stage_accent(star["hue"], star["chroma"], "day", sdl),
        })
    return e


def load_rgb(path):
    im = cv2.imread(path, cv2.IMREAD_COLOR)
    if im is None:
        raise SystemExit(f"cannot read {path}")
    return cv2.cvtColor(im, cv2.COLOR_BGR2RGB)


def resample(img, size_wh, scale):
    interp = cv2.INTER_AREA if scale < 1 else cv2.INTER_LANCZOS4
    out = cv2.resize(img, size_wh, interpolation=interp)
    if scale > 1.0:
        blur = cv2.GaussianBlur(out, (0, 0), 0.9)
        out = cv2.addWeighted(out, 1.25, blur, -0.25, 0)
    return out


def place_cover(img, p, name):
    h, w = img.shape[:2]
    zoom = float(p.get("zoom", 1.0))
    s = max(W / w, H / h) * zoom
    if s > MAX_UPSCALE + 1e-6:
        raise SystemExit(f"{name}: cover needs {s:.2f}x upscale (> {MAX_UPSCALE}x)")
    cw, ch = min(w, round(W / s)), min(h, round(H / s))
    fx, fy = float(p.get("fx", 0.5)), float(p.get("fy", 0.5))
    x0, y0 = round((w - cw) * fx), round((h - ch) * fy)
    crop = img[y0:y0 + ch, x0:x0 + cw]
    return resample(crop, (W, H), s), s


def luminance_srgb(px):
    return px[:, 0] * 0.2126 + px[:, 1] * 0.7152 + px[:, 2] * 0.0722


def place_pad(img, p, name):
    h, w = img.shape[:2]
    s = float(p["w"]) * W / w
    if s > MAX_UPSCALE + 1e-6:
        raise SystemExit(f"{name}: pad needs {s:.2f}x upscale (> {MAX_UPSCALE}x)")
    nw, nh = round(w * s), round(h * s)
    ax, ay = p.get("anchor", [0.5, 0.5])
    ox, oy = p.get("at", [0.5, 0.5])
    x0, y0 = round(ox * W - ax * nw), round(oy * H - ay * nh)
    e = max(2, round(min(w, h) * 0.004))
    strips = []
    if 0 < x0 < W: strips.append(("left", img[:, :e]))
    if 0 < x0 + nw < W: strips.append(("right", img[:, -e:]))
    if 0 < y0 < H: strips.append(("top", img[:e]))
    if 0 < y0 + nh < H: strips.append(("bottom", img[-e:]))
    edge_px = np.concatenate([s_.reshape(-1, 3) for _, s_ in strips]) if strips else np.zeros((1, 3), np.uint8)
    for label, st in strips:
        m = float(luminance_srgb(st.reshape(-1, 3)).mean())
        if m > PAD_EDGE_MAX_MEAN:
            raise SystemExit(f"{name}: pad edge '{label}' is not black (mean luma {m:.1f} > {PAD_EDGE_MAX_MEAN}); use cover")
    bg = np.median(edge_px, axis=0).astype(np.uint8) if strips else np.zeros(3, np.uint8)
    canvas = np.empty((H, W, 3), np.uint8)
    canvas[:] = bg
    scaled = resample(img, (nw, nh), s)
    far = 1e9
    yy, xx = np.mgrid[0:nh, 0:nw].astype(np.float32)
    dist = np.minimum.reduce([
        xx if 0 < x0 < W else np.full_like(xx, far),
        (nw - 1 - xx) if 0 < x0 + nw < W else np.full_like(xx, far),
        yy if 0 < y0 < H else np.full_like(yy, far),
        (nh - 1 - yy) if 0 < y0 + nh < H else np.full_like(yy, far),
    ])
    wgt = smoothstep(0, float(p.get("feather", PAD_FEATHER_PX)), dist)[..., None]
    scaled = np.clip(bg.astype(np.float32) + wgt * (scaled.astype(np.float32) - bg.astype(np.float32)), 0, 255).round().astype(np.uint8)
    sx0, sy0 = max(0, -x0), max(0, -y0)
    dx0, dy0 = max(0, x0), max(0, y0)
    cw_, ch_ = min(nw - sx0, W - dx0), min(nh - sy0, H - dy0)
    if cw_ > 0 and ch_ > 0:
        canvas[dy0:dy0 + ch_, dx0:dx0 + cw_] = scaled[sy0:sy0 + ch_, sx0:sx0 + cw_]
    return canvas, s


def encode_webp(rgb):
    im = Image.fromarray(rgb)
    q = WEBP_Q
    while True:
        bio = io.BytesIO()
        im.save(bio, "WEBP", quality=q, method=6)
        if bio.tell() <= WEBP_MAX_KB * 1024 or q <= WEBP_MIN_Q:
            return bio.getvalue(), q
        q -= 3


def stem_key(f):
    return int(os.path.splitext(f)[0])


def process_theme(theme, cfg):
    tdir = os.path.join(OUT, theme)
    os.makedirs(tdir, exist_ok=True)
    for old in os.listdir(tdir):
        if old.endswith(".webp") or old == "manifest.json":
            os.remove(os.path.join(tdir, old))
    excluded = cfg.get("exclude", {})
    files = sorted((f for f in os.listdir(SRC[theme]) if f[0].isdigit()), key=stem_key)
    entries, total = [], 0
    for seq, f in enumerate(files, start=1):
        if f in excluded:
            continue
        p = cfg.get("images", {}).get(f, {"mode": "cover"})
        mode = p.get("mode", "cover")
        img = load_rgb(os.path.join(SRC[theme], f))
        out, s = (place_cover if mode == "cover" else place_pad)(img, p, f"{theme}/{f}")
        name = "%02d.webp" % seq
        data, q = encode_webp(out)
        with open(os.path.join(tdir, name), "wb") as fh:
            fh.write(data)
        total += len(data)
        dec = cv2.cvtColor(cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR), cv2.COLOR_BGR2RGB).astype(float)
        st, ct = solve_scrim(dec, HEADER, CONTRAST_HEADER, "top")
        sb, cb = solve_scrim(dec, DOCK, CONTRAST_DOCK, "bottom", other=st)
        night = {}
        for stage, m in NIGHT_DIM.items():
            img_s = scrimmed(dec, st, sb) * m
            night[stage] = round(contrast_pct(img_s, HEADER, NIGHT_TEXT[stage]), 2)
        hue, scale, _ = pick_accent(dec)
        acc = accent_entry(dec, st, sb, hue, scale, cfg.get("starlight"))
        mean_luma = float(luminance_srgb(dec.reshape(-1, 3)).mean() / 255)
        entries.append({
            "file": name, "src": f, "mode": mode, **acc,
            "scrimTop": round(st, 3), "scrimBottom": round(sb, 3), "meanLuma": round(mean_luma, 3),
            "contrastHeader": {"raw": round(contrast_pct(dec, HEADER, TEXT_RGB), 2), "scrimmed": round(ct, 2), **night},
            "contrastDock": round(cb, 2), "webpQ": q, "kb": round(len(data) / 1024), "scale": round(s, 3),
        })
    manifest = {
        "theme": theme, "name": cfg.get("name", theme.title()),
        "defaults": {
            "frame": [W, H], "rotateMinutes": cfg.get("rotateMinutes", 30), "crossfadeMs": 2500,
            "accentMode": cfg.get("accentMode", "perPhoto"),
            "fixedAccent": accent_from(cfg["starlight"]["hue"], cfg["starlight"]["chroma"]) if "starlight" in cfg else None,
            "glass": {"darken": GLASS_DARKEN, "peakDp": 3.5},
            "wotd": False, "bouncer": False, "nightDim": NIGHT_DIM, "starlight": cfg.get("starlight"),
            "scrimShape": {"topPlateauPx": TOP_SHAPE[0], "topEndPx": TOP_SHAPE[1], "bottomStartPx": BOT_SHAPE[0], "bottomFullPx": BOT_SHAPE[1]},
            "contrastTarget": {"header": CONTRAST_HEADER, "dock": CONTRAST_DOCK, "textAlpha": TEXT_ALPHA},
        },
        "photos": entries,
    }
    with open(os.path.join(tdir, "manifest.json"), "w") as fh:
        json.dump(manifest, fh, indent=1)
        fh.write("\n")
    return entries, total


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--theme", choices=["earth", "space"])
    a = ap.parse_args()
    cfg = json.load(open(PLACE))
    for theme in ([a.theme] if a.theme else ["earth", "space"]):
        entries, total = process_theme(theme, cfg[theme])
        print(f"\n== {theme}: {len(entries)} frames, {total / 1024 / 1024:.2f} MB total, avg {total / max(1, len(entries)) / 1024:.0f} KB ==")
        print(f"{'file':8}{'src':8}{'mode':6}{'scale':>6}{'q':>4}{'KB':>5}{'luma':>6}{'scrimT':>7}{'scrimB':>7}{'cHdr':>6}{'dock':>6}  accent   pass")
        for e in entries:
            c = e["contrastHeader"]
            print(f"{e['file']:8}{e['src']:8}{e['mode']:6}{e['scale']:6.2f}{e['webpQ']:4d}{e['kb']:5d}{e['meanLuma']:6.2f}{e['scrimTop']:7.2f}{e['scrimBottom']:7.2f}{c['scrimmed']:6.1f}{e['contrastDock']:6.1f}  {e['accent']}  {e['accentPass']}")


if __name__ == "__main__":
    main()
