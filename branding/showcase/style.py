"""
Shared look for the Rainbows & Stuff page: puffy cloud lettering filled with a flowing rainbow, prism-edged frames,
storm-navy and sunrise-gold colours. Used by make_logo.py, make_headers.py, make_clips.py and make_icon.py.
"""
import math
import random
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent
FONTS = Path("C:/Windows/Fonts")
DISPLAY = str(FONTS / "COOPBL.TTF")      # soft, round, heavy: reads like a cloud
LABEL = str(FONTS / "ARLRDBD.TTF")       # rounded sans for badges and small print

# The mod's own spectrum (violet inside ... red outside, as in RainbowRenderer.SPECTRUM).
SPECTRUM = [(140, 77, 242), (82, 97, 255), (51, 179, 255), (64, 235, 115),
            (217, 242, 64), (255, 204, 51), (255, 133, 38), (247, 56, 56)]
NAVY = (18, 24, 54)
NAVY_2 = (34, 44, 92)
GOLD = (255, 205, 120)
CLOUD = (250, 251, 255)
CLOUD_SHADE = (176, 190, 222)


def spectrum_at(t):
    """Colour at t in [0, 1) around the spectrum, wrapping red back into violet."""
    t = t % 1.0
    n = len(SPECTRUM)
    f = t * n
    i = int(f) % n
    j = (i + 1) % n
    k = f - int(f)
    k = k * k * (3 - 2 * k)
    a, b = SPECTRUM[i], SPECTRUM[j]
    return tuple(int(a[c] + (b[c] - a[c]) * k) for c in range(3))


def spectrum_lut(size=1024):
    return np.array([spectrum_at(i / size) for i in range(size)], dtype=np.float32)


_LUT = spectrum_lut()


def ring_fill(w, h, cx, cy, period, phase):
    """A big rainbow made of concentric rings around (cx, cy); phase in [0, 1) makes it flow outwards."""
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    r = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2)
    t = (r / period - phase) % 1.0
    idx = (t * (len(_LUT) - 1)).astype(np.int32)
    return Image.fromarray(_LUT[idx].clip(0, 255).astype(np.uint8), "RGB")


def text_mask(text, font_path, size, pad=60, tracking=0):
    font = ImageFont.truetype(font_path, size)
    widths = [font.getbbox(ch)[2] - font.getbbox(ch)[0] if ch != " " else size * 0.28 for ch in text]
    asc, desc = font.getmetrics()
    w = int(sum(font.getlength(ch) for ch in text) + tracking * (len(text) - 1) + pad * 2)
    h = int(asc + desc + pad * 2)
    m = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(m)
    x = pad
    for ch in text:
        d.text((x, pad), ch, font=font, fill=255)
        x += font.getlength(ch) + tracking
    bbox = m.getbbox()
    return m.crop((max(0, bbox[0] - pad), max(0, bbox[1] - pad), min(w, bbox[2] + pad), min(h, bbox[3] + pad)))


def puffy(mask, grow, bumps, seed=1):
    """The letter shape grown outwards with round cloud bumps along its edge."""
    rnd = random.Random(seed)
    big = mask.filter(ImageFilter.MaxFilter(grow * 2 + 1 if grow * 2 + 1 <= 31 else 31))
    if grow > 15:
        for _ in range((grow - 15) // 15):
            big = big.filter(ImageFilter.MaxFilter(31))
    edge = ImageChops.subtract(big, big.filter(ImageFilter.MinFilter(5)))
    pts = np.argwhere(np.array(edge) > 128)
    d = ImageDraw.Draw(big)
    if len(pts):
        for _ in range(bumps):
            y, x = pts[rnd.randrange(len(pts))]
            r = rnd.uniform(grow * 0.35, grow * 0.75)
            d.ellipse((x - r, y - r, x + r, y + r), fill=255)
    return big.filter(ImageFilter.GaussianBlur(1.2))


def vertical_gradient(w, h, top, bottom):
    g = np.linspace(0, 1, h, dtype=np.float32)[:, None, None]
    a = np.array(top, np.float32)[None, None, :]
    b = np.array(bottom, np.float32)[None, None, :]
    arr = np.broadcast_to(a + (b - a) * g, (h, w, 3))
    return Image.fromarray(arr.clip(0, 255).astype(np.uint8), "RGB")


def star(draw, cx, cy, size, alpha, colour=(255, 255, 255)):
    """Four-point glint with a soft core."""
    if alpha <= 0:
        return
    a = int(255 * alpha)
    s = size
    w = max(1.0, s * 0.16)
    draw.polygon([(cx, cy - s), (cx + w, cy), (cx, cy + s), (cx - w, cy)], fill=colour + (a,))
    draw.polygon([(cx - s, cy), (cx, cy - w), (cx + s, cy), (cx, cy + w)], fill=colour + (a,))
    r = s * 0.22
    draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=colour + (a,))


def glow(img, radius, strength):
    """Additive bloom of an RGBA layer."""
    blur = img.filter(ImageFilter.GaussianBlur(radius))
    arr = np.array(blur, np.float32)
    arr[..., 3] *= strength
    return Image.fromarray(arr.clip(0, 255).astype(np.uint8), "RGBA")


def cloud_letters(text, size, phase, period=None, grow=None, seed=3, tracking=0, fill=None):
    """
    The signature lettering: rainbow-filled letters inside a fluffy white cloud outline with a soft blue underside,
    a glassy highlight and a drop shadow. Returns an RGBA image. phase (0..1) flows the rainbow; fill can override
    the rainbow with any RGB image the size of the result.
    """
    m = text_mask(text, DISPLAY, size, pad=int(size * 0.45), tracking=tracking)
    w, h = m.size
    grow = grow or max(6, int(size * 0.11))
    outline = puffy(m, grow, bumps=int(w / max(8, size * 0.09)), seed=seed)

    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    # Shadow under the whole cloud.
    sh = outline.filter(ImageFilter.GaussianBlur(size * 0.08))
    shadow = Image.new("RGBA", (w, h), (8, 10, 30, 0))
    shadow.putalpha(sh.point(lambda v: int(v * 0.55)))
    out.alpha_composite(shadow, (0, int(size * 0.06)))

    # Thickness: the cloud is extruded downwards in deepening blue, giving the word depth.
    depth = max(4, int(size * 0.07))
    for k in range(depth, 0, -1):
        c = tuple(int(v * (0.55 + 0.25 * (1 - k / depth))) for v in (150, 165, 230))
        side = Image.new("RGBA", (w, h), c + (0,))
        side.putalpha(outline)
        out.alpha_composite(side, (0, k))
    # Cloud: white on top shading to soft blue underneath.
    cl = vertical_gradient(w, h, CLOUD, (205, 216, 245)).convert("RGBA")
    cl.putalpha(outline)
    out.alpha_composite(cl)
    # Soft inner shading near the letters so the cloud looks puffy.
    inner = m.filter(ImageFilter.MaxFilter(9)).filter(ImageFilter.GaussianBlur(grow * 0.6))
    shade = Image.new("RGBA", (w, h), (120, 140, 190, 0))
    shade.putalpha(ImageChops.multiply(inner, outline).point(lambda v: int(v * 0.22)))
    out.alpha_composite(shade)

    # Letters: a window onto a flowing rainbow (rings centred far below the word).
    if fill is None:
        fill = ring_fill(w, h, w / 2, h * 2.4, period or size * 0.9, phase)
    letters = fill.convert("RGBA")
    letters.putalpha(m)
    out.alpha_composite(letters)
    # Inner edge darkening (bevel) and top gloss.
    edge = ImageChops.subtract(m, m.filter(ImageFilter.MinFilter(7))).filter(ImageFilter.GaussianBlur(1.5))
    dark = Image.new("RGBA", (w, h), (20, 20, 60, 0))
    dark.putalpha(edge.point(lambda v: int(v * 0.45)))
    out.alpha_composite(dark)
    gloss_mask = Image.new("L", (w, h), 0)
    gm = np.array(m, np.float32)
    ys = np.linspace(1, 0, h, dtype=np.float32)[:, None]
    shifted = np.roll(gm, int(size * 0.07), axis=0)
    g = (gm * (shifted < 128) * 0 + gm * np.clip((ys - 0.45) * 2.2, 0, 1) * 0.35)
    gloss_mask = Image.fromarray(g.clip(0, 255).astype(np.uint8), "L").filter(ImageFilter.GaussianBlur(2))
    gloss = Image.new("RGBA", (w, h), (255, 255, 255, 0))
    gloss.putalpha(gloss_mask)
    out.alpha_composite(gloss)
    return out, m


def rounded_mask(w, h, r):
    m = Image.new("L", (w, h), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w - 1, h - 1), r, fill=255)
    return m


def pill(text, size=22, colour=(255, 255, 255), bg=(18, 24, 54, 215), edge=True):
    """A small rounded badge with a prism edge."""
    font = ImageFont.truetype(LABEL, size)
    tw = font.getlength(text)
    pad = int(size * 0.75)
    w, h = int(tw + pad * 2), int(size * 1.75)
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    if edge:
        ring = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        grad = Image.new("RGB", (w, 1))
        for i in range(w):
            grad.putpixel((i, 0), spectrum_at(i / w * 0.95))
        grad = grad.resize((w, h)).convert("RGBA")
        grad.putalpha(rounded_mask(w, h, h // 2))
        img.alpha_composite(grad)
    body = Image.new("RGBA", (w - 4, h - 4), bg)
    body.putalpha(rounded_mask(w - 4, h - 4, (h - 4) // 2).point(lambda v: int(v * bg[3] / 255)))
    img.alpha_composite(body, (2, 2))
    d = ImageDraw.Draw(img)
    d.text((pad, (h - size) / 2 - size * 0.08), text, font=font, fill=colour + (255,))
    return img


def save_webp(frames, path, ms, quality=72, lossless=False):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    frames[0].save(path, save_all=True, append_images=frames[1:], duration=ms, loop=0,
                   quality=quality, method=5, lossless=lossless, minimize_size=True)
    return path.stat().st_size
