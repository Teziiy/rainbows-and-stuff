"""
Turns a folder of raw in-game frames into a graded, framed animated WebP: crop, colour grade, bloom, vignette,
rounded prism-edged frame with a glow, a speed badge worked out from the real tick spacing, and small print.
"""
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

from style import LABEL, pill, rounded_mask, save_webp, spectrum_at

TICKS_PER_SECOND = 20


def speed_badge(ticks_per_frame, ms_per_frame):
    """Honest label from how fast game time plays back."""
    speed = (ticks_per_frame / TICKS_PER_SECOND) / (ms_per_frame / 1000)
    if speed >= 3:
        return f"TIME LAPSE  {round(speed)}x"
    if speed > 1.2:
        return f"SPED UP  {speed:.1f}x".replace(".0x", "x")
    if speed < 0.85:
        return f"SLOW MO  {speed:.2g}x"
    return "REAL TIME"


def grade(img, warmth=1.0, bloom=0.35, contrast=1.08, sat=1.12, vignette=0.32):
    arr = np.asarray(img.convert("RGB"), np.float32) / 255
    # gentle S-curve contrast around mid grey
    arr = np.clip(0.5 + (arr - 0.5) * contrast, 0, 1)
    # saturation
    lum = (arr * [0.2126, 0.7152, 0.0722]).sum(-1, keepdims=True)
    arr = np.clip(lum + (arr - lum) * sat, 0, 1)
    # split tone: warm highlights, cool shadows
    arr[..., 0] += (lum[..., 0] - 0.5) * 0.04 * warmth
    arr[..., 2] -= (lum[..., 0] - 0.5) * 0.05 * warmth
    out = Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8), "RGB")
    if bloom:
        bright = np.clip((arr - 0.62) / 0.38, 0, 1)
        b = Image.fromarray((bright * 255).astype(np.uint8), "RGB").filter(ImageFilter.GaussianBlur(out.width / 60))
        arr = np.clip(arr + np.asarray(b, np.float32) / 255 * bloom, 0, 1)
    if vignette:
        h, w = arr.shape[:2]
        yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
        r = ((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2
        arr *= np.clip(1 - vignette * r ** 1.5, 0.4, 1)[..., None]
    return Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8), "RGB")


def crop_box(src_w, src_h, aspect, cx=0.5, cy=0.5, zoom=1.0):
    w = src_w / zoom
    h = w / aspect
    if h > src_h / zoom:
        h = src_h / zoom
        w = h * aspect
    x = min(max(cx * src_w - w / 2, 0), src_w - w)
    y = min(max(cy * src_h - h / 2, 0), src_h - h)
    return (int(x), int(y), int(x + w), int(y + h))


def frame_it(img, badge=None, note=None, radius=22, border=4, glow_px=16):
    """Prism border, rounded corners, outer glow, badge top-left, small print bottom-right."""
    w, h = img.size
    W, H = w + 2 * (border + glow_px), h + 2 * (border + glow_px)
    canvas = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    # prism ring: a sweep of the spectrum around the frame
    ring_w, ring_h = w + 2 * border, h + 2 * border
    yy, xx = np.mgrid[0:ring_h, 0:ring_w].astype(np.float32)
    ang = (np.arctan2(yy - ring_h / 2, xx - ring_w / 2) / (2 * math.pi) + 0.5)
    lut = np.array([spectrum_at(i / 255) for i in range(256)], np.float32)
    ring = Image.fromarray(lut[(ang * 255).astype(np.int32)].astype(np.uint8), "RGB").convert("RGBA")
    ring.putalpha(rounded_mask(ring_w, ring_h, radius + border))
    halo = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    halo.alpha_composite(ring, (glow_px, glow_px))
    halo = halo.filter(ImageFilter.GaussianBlur(glow_px / 2))
    a = np.asarray(halo, np.float32).copy()
    a[..., 3] *= 0.55
    canvas.alpha_composite(Image.fromarray(a.astype(np.uint8), "RGBA"))
    canvas.alpha_composite(ring, (glow_px, glow_px))
    body = img.convert("RGBA")
    body.putalpha(rounded_mask(w, h, radius))
    if badge:
        b = pill(badge, size=max(13, w // 52))
        body.alpha_composite(b, (int(w * 0.022), int(w * 0.022)))
    if note:
        font = ImageFont.truetype(LABEL, max(11, w // 78))
        d = ImageDraw.Draw(body)
        tw = font.getlength(note)
        x, y = w - tw - w * 0.02, h - font.size - w * 0.018
        d.text((x + 1, y + 1), note, font=font, fill=(0, 0, 0, 170))
        d.text((x, y), note, font=font, fill=(255, 255, 255, 215))
    canvas.alpha_composite(body, (glow_px + border, glow_px + border))
    return canvas


def plain(img, badge=None, note=None):
    """Gallery version: no border, just the badge and small print."""
    w, h = img.size
    body = img.convert("RGBA")
    if badge:
        body.alpha_composite(pill(badge, size=max(13, w // 52)), (int(w * 0.022), int(w * 0.022)))
    if note:
        font = ImageFont.truetype(LABEL, max(11, w // 78))
        d = ImageDraw.Draw(body)
        tw = font.getlength(note)
        x, y = w - tw - w * 0.02, h - font.size - w * 0.018
        d.text((x + 1, y + 1), note, font=font, fill=(0, 0, 0, 170))
        d.text((x, y), note, font=font, fill=(255, 255, 255, 215))
    return body.convert("RGB")


def load_frames(folder, first=0, last=None, every=1):
    folder = Path(folder)
    files = sorted(p for p in folder.glob("*.png"))
    files = files[first:last][::every]
    ticks = int((folder / "ticks.txt").read_text().strip()) if (folder / "ticks.txt").exists() else 1
    return [Image.open(p).convert("RGB") for p in files], ticks * every


def make_clip(folder, out, width, aspect, ms, first=0, last=None, every=1, cx=0.5, cy=0.5, zoom=1.0,
              zoom_end=None, badge=True, note=None, quality=68, grade_args=None, extra_badge=None, hold_last=0, framed=True):
    frames, ticks = load_frames(folder, first, last, every)
    n = len(frames)
    label = speed_badge(ticks, ms) if badge else None
    if extra_badge:
        label = f"{extra_badge}  ·  {label}" if label else extra_badge
    out_frames = []
    for i, f in enumerate(frames):
        z = zoom if zoom_end is None else zoom + (zoom_end - zoom) * (i / max(1, n - 1))
        box = crop_box(f.width, f.height, aspect, cx, cy, z)
        g = grade(f.crop(box), **(grade_args or {}))
        g = g.resize((width, int(width / aspect)), Image.LANCZOS)
        out_frames.append(frame_it(g, label, note) if framed else plain(g, label, note))
    if hold_last:
        out_frames += [out_frames[-1]] * hold_last
    size = save_webp(out_frames, out, ms, quality=quality)
    print(f"{Path(out).name}: {len(out_frames)} frames, {size // 1024} KB, badge={label!r}")
    return size
