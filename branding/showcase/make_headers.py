"""
Animated section headers. Each is the section title in cloud lettering on a sky strip, with its own little animation:
rain that clears for the weather section, arcs that draw for the shapes, glints for close-ups, a sun that climbs for
optics, a trotting pig, a shader wipe, sliding settings, a typed command and ticking requirements.
Output: out/h_<name>.webp
"""
import math
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

from style import (LABEL, ROOT, cloud_letters, glow, rounded_mask, save_webp, spectrum_at, star, vertical_gradient)

W, H = 1000, 170
N = 30
MS = 80
OUT = ROOT / "media"


def strip(top=(16, 20, 48), bottom=(56, 50, 96)):
    return vertical_gradient(W, H, top, bottom).convert("RGBA")


def arc(d, cx, cy, r, band, progress=1.0, alpha=255, start=180, sweep=180):
    """Draws a rainbow arc as stacked coloured strokes (violet inside, red outside)."""
    end = start + sweep * progress
    steps = 8
    for i in range(steps):
        c = spectrum_at(i / steps * 0.875)
        rr = r + band * i / steps
        d.arc((cx - rr, cy - rr, cx + rr, cy + rr), start, end, fill=c + (alpha,), width=max(2, int(band / steps) + 1))


def letters(text, p, size=86):
    img, _ = cloud_letters(text, size, p, seed=len(text) * 7 + 1, tracking=3)
    return img


def place(bg, word, p, bob=True):
    x = (W - word.width) // 2
    y = (H - word.height) // 2 + (int(math.sin(p * 2 * math.pi) * 3) if bob else 0)
    bg.alpha_composite(word, (x, y))
    return x, y


def finish(img):
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    v = 1 - 0.3 * (((xx - W / 2) / (W / 2)) ** 2) ** 1.5
    arr = np.asarray(img, np.float32).copy()
    arr[..., :3] *= v[..., None]
    img = Image.fromarray(arr.clip(0, 255).astype(np.uint8), "RGBA")
    img.putalpha(rounded_mask(W, H, 24))
    return img


# ---------------------------------------------------------------- themes

def h_weather(p, f):
    """Rain falls, lightning flickers, then the rain stops and a bow blooms behind the word."""
    phase = p
    bg = strip((20, 24, 40), (60, 64, 84)) if phase < 0.45 else strip((20, 30, 64), (96, 120, 170))
    d = ImageDraw.Draw(bg)
    if 0.45 <= phase:
        k = min(1, (phase - 0.45) / 0.35)
        lay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        arc(ImageDraw.Draw(lay), W / 2, H * 1.25, 150, 40, k, 200)
        bg.alpha_composite(glow(lay, 8, 0.9))
        bg.alpha_composite(lay)
    if 0.18 < phase < 0.22:
        bg.alpha_composite(Image.new("RGBA", (W, H), (230, 235, 255, 90)))
    word = letters("AFTER THE STORM", p, 72)
    place(bg, word, p)
    if phase < 0.5:
        rain = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        rd = ImageDraw.Draw(rain)
        rnd = random.Random(4)
        fade = 1 if phase < 0.38 else max(0, 1 - (phase - 0.38) / 0.12)
        for _ in range(140):
            x0 = rnd.uniform(0, W + 60)
            sp = rnd.uniform(0.8, 1.3)
            y0 = (rnd.uniform(0, H) + f * 26 * sp) % (H + 30) - 15
            rd.line((x0 - y0 * 0.25, y0, x0 - y0 * 0.25 - 5, y0 + 18), fill=(190, 205, 255, int(150 * fade)), width=2)
        bg.alpha_composite(rain)
    return finish(bg)


def h_shapes(p, f):
    bg = strip()
    lay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    specs = [(110, 150, 60, 14, 180, 180), (250, 165, 90, 18, 180, 90), (760, 165, 80, 16, 270, 90),
             (890, 160, 55, 12, 180, 180), (500, 230, 210, 26, 180, 180)]
    for i, (cx, cy, r, b, st, sw) in enumerate(specs):
        k = (p * 1.4 - i * 0.08) % 1.0
        prog = min(1, k / 0.5)
        alpha = int(220 * (1 if k < 0.8 else (1 - k) / 0.2))
        arc(d, cx, cy, r, b, prog, alpha, st, sw)
    bg.alpha_composite(glow(lay, 6, 0.8))
    bg.alpha_composite(lay)
    place(bg, letters("EVERY SHAPE", p), p)
    return finish(bg)


def h_closeup(p, f):
    bg = strip((10, 14, 36), (40, 34, 80))
    word = letters("UP CLOSE", p, 92)
    place(bg, word, p)
    gl = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(gl)
    rnd = random.Random(11)
    for _ in range(26):
        x, y, ph, s = rnd.uniform(40, W - 40), rnd.uniform(15, H - 15), rnd.random(), rnd.uniform(7, 18)
        a = max(0.0, math.sin((p + ph) * 2 * math.pi)) ** 5
        star(d, x, y, s * (0.5 + 0.5 * a), a, (255, 248, 220))
    bg.alpha_composite(glow(gl, 5, 1.8))
    bg.alpha_composite(gl)
    return finish(bg)


def h_optics(p, f):
    """The sun climbs on the left; the bow opposite it sinks on the right, as in the real thing."""
    t = 0.5 - 0.5 * math.cos(p * 2 * math.pi)
    bg = strip((18, 28, 66), (110, 96, 130))
    lay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    sy = H * 0.95 - t * 110
    d.ellipse((70 - 26, sy - 26, 70 + 26, sy + 26), fill=(255, 224, 140, 255))
    arc(d, W - 160, H * 0.9 + t * 110, 95, 26, 1, 220)
    bg.alpha_composite(glow(lay, 14, 1.0))
    bg.alpha_composite(lay)
    place(bg, letters("REAL OPTICS", p), p)
    return finish(bg)


PIG = [
    "..pp......pp..",
    ".pPPp....pPPp.",
    "pPPPPPPPPPPPPp",
    "pPPPPPPPPPPPPp",
    "pPPeePPPPeePPp",
    "pPPPPPPPPPPPPp",
    "pPPPPSSSSPPPPp",
    "pPPPPSnnSPPPPp",
    "pPPPPSSSSPPPPp",
    ".pPPPPPPPPPPp.",
    "..pppppppppp..",
    "..ll......ll..",
]
PIG_COL = {"p": (196, 106, 120), "P": (240, 160, 172), "e": (30, 20, 30), "S": (255, 190, 196), "n": (150, 70, 90),
           "l": (196, 106, 120)}


def pixel_pig(scale, hop):
    h = len(PIG)
    w = len(PIG[0])
    img = Image.new("RGBA", (w * scale, h * scale), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for y, row in enumerate(PIG):
        for x, ch in enumerate(row):
            if ch in PIG_COL:
                yy = y + (1 if ch == "l" and hop else 0) * 0
                d.rectangle((x * scale, yy * scale, x * scale + scale - 1, yy * scale + scale - 1), fill=PIG_COL[ch])
    # tiny leprechaun hat
    hat = Image.new("RGBA", (w * scale, 5 * scale), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hat)
    hd.rectangle((4 * scale, 0, 10 * scale - 1, 3 * scale - 1), fill=(40, 150, 70))
    hd.rectangle((4 * scale, 2 * scale, 10 * scale - 1, 3 * scale - 1), fill=(30, 30, 30))
    hd.rectangle((6 * scale, 2 * scale, 8 * scale - 1, 3 * scale - 1), fill=(250, 210, 80))
    hd.rectangle((2 * scale, 3 * scale, 12 * scale - 1, 4 * scale - 1), fill=(40, 150, 70))
    full = Image.new("RGBA", (w * scale, (h + 4) * scale), (0, 0, 0, 0))
    full.alpha_composite(hat, (0, 0))
    full.alpha_composite(img, (0, 4 * scale))
    return full


def h_pig(p, f):
    bg = strip((24, 22, 56), (70, 56, 100))
    lay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    cx, cy, r = W / 2, H * 2.3, 330
    arc(d, cx, cy, r, 34, 1, 150, 200, 140)
    # pig position along the top of the arc
    ang = math.radians(200 + 140 * p)
    px, py = cx + (r + 40) * math.cos(ang), cy + (r + 40) * math.sin(ang)
    # sparkle trail behind it
    for k in range(1, 14):
        q = p - k * 0.012
        if q < 0:
            continue
        a2 = math.radians(200 + 140 * q)
        tx, ty = cx + (r + 40) * math.cos(a2), cy + (r + 40) * math.sin(a2)
        star(d, tx + random.Random(k * 31 + f).uniform(-8, 8), ty - 8 + random.Random(k * 7 + f).uniform(-8, 8),
             9 - k * 0.5, max(0, 1 - k / 14), (255, 235, 150))
    bg.alpha_composite(glow(lay, 5, 0.9))
    bg.alpha_composite(lay)
    word = letters("THE PIG", p, 92)
    place(bg, word, p)
    pig = pixel_pig(4, f % 2 == 0)
    bob = -abs(math.sin(f * math.pi / 2)) * 6
    bg.alpha_composite(pig, (int(px - pig.width / 2), int(py - pig.height + bob)))
    return finish(bg)


def h_shaders(p, f):
    """A wipe sweeps across: flat grey on one side, shaded colour on the other."""
    k = 0.5 - 0.5 * math.cos(p * 2 * math.pi)
    x = int(-40 + k * (W + 80))
    colour = strip((16, 26, 70), (120, 80, 130))
    word = letters("SHADER READY", p)
    place(colour, word, p, bob=False)
    lay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    arc(ImageDraw.Draw(lay), W / 2, H * 1.6, 230, 30, 1, 140)
    colour.alpha_composite(glow(lay, 10, 1.2), (0, 0))
    grey = colour.convert("L").convert("RGBA")
    out = colour.copy()
    out.paste(grey.crop((x, 0, W, H)), (x, 0)) if x < W else None
    d = ImageDraw.Draw(out)
    for i in range(6):
        d.line((x + i - 3, 0, x + i - 3, H), fill=spectrum_at(i / 6) + (255,))
    return finish(out)


def h_settings(p, f):
    bg = strip()
    d = ImageDraw.Draw(bg)
    rows = [(60, 0.3), (100, 0.7), (140, 0.5)]
    for i, (y, ph) in enumerate(rows):
        for xs in (40, W - 190):
            d.rounded_rectangle((xs, y - 3, xs + 150, y + 3), 3, fill=(255, 255, 255, 60))
            k = 0.5 + 0.45 * math.sin((p + ph + (0.5 if xs > 100 else 0)) * 2 * math.pi)
            kx = xs + k * 150
            d.rounded_rectangle((xs, y - 3, kx, y + 3), 3, fill=spectrum_at(i / 3 + (0.4 if xs > 100 else 0)) + (220,))
            d.ellipse((kx - 8, y - 8, kx + 8, y + 8), fill=(255, 255, 255, 255))
    place(bg, letters("SETTINGS", p, 92), p)
    return finish(bg)


def h_commands(p, f):
    bg = strip((12, 14, 30), (36, 36, 70))
    word = letters("COMMANDS", p, 92)
    x, y = place(bg, word, p)
    font = ImageFont.truetype("C:/Windows/Fonts/consolab.ttf", 22)
    text = "/rainbow double 60"
    shown = text[:min(len(text), int(p * 1.6 * len(text)))]
    d = ImageDraw.Draw(bg)
    tx = 40
    d.rounded_rectangle((W - 290, H - 44, W - 24, H - 12), 8, fill=(0, 0, 0, 150))
    d.text((W - 278, H - 40), shown + ("_" if f % 4 < 2 else ""), font=font, fill=(235, 240, 255))
    return finish(bg)


def h_requirements(p, f):
    bg = strip()
    d = ImageDraw.Draw(bg)
    items = 3
    for i in range(items):
        k = min(1, max(0, (p * 1.5 - i * 0.18) / 0.15))
        cx, cy = 70 + i * 0 + (0 if i == 0 else 0), 0
    for i, side in enumerate((90, W - 90)):
        k = min(1, max(0, (p * 1.6 - i * 0.3) / 0.2))
        d.rounded_rectangle((side - 22, H / 2 - 22, side + 22, H / 2 + 22), 10, outline=(255, 255, 255, 180), width=3)
        if k > 0:
            pts = [(side - 11, H / 2), (side - 3, H / 2 + 9), (side + 13, H / 2 - 10)]
            n = 1 + int(k * 2)
            d.line(pts[:n + 1] if n < 2 else pts, fill=(110, 240, 140), width=6, joint="curve")
    place(bg, letters("REQUIREMENTS", p, 80), p)
    return finish(bg)


def h_credits(p, f):
    bg = strip((16, 20, 48), (44, 40, 86))
    lay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    arc(ImageDraw.Draw(lay), W / 2, H * 1.9, 260, 22, 1, int(90 + 60 * math.sin(p * 2 * math.pi)))
    bg.alpha_composite(glow(lay, 10, 1))
    bg.alpha_composite(lay)
    place(bg, letters("CREDITS", p, 88), p)
    return finish(bg)


THEMES = {
    "weather": h_weather, "shapes": h_shapes, "closeup": h_closeup, "optics": h_optics, "pig": h_pig,
    "shaders": h_shaders, "settings": h_settings, "commands": h_commands, "requirements": h_requirements,
    "credits": h_credits,
}


def main(only=None):
    OUT.mkdir(exist_ok=True)
    for name, fn in THEMES.items():
        if only and name not in only:
            continue
        frames = [fn(i / N, i) for i in range(N)]
        size = save_webp(frames, OUT / f"h_{name}.webp", MS, quality=78)
        frames[N // 3].save(OUT / f"h_{name}_still.png")
        print(name, size // 1024, "KB")


if __name__ == "__main__":
    import sys
    main(sys.argv[1:] or None)
