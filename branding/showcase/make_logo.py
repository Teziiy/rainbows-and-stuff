"""
Animated logo: "RAINBOWS & STUFF" in cloud lettering on a stormy-to-golden sky. A rainbow arc rises behind the words,
the colours flow through the letters, and glints twinkle across them. Output: out/logo.webp (seamless loop).
"""
import math
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

from style import (NAVY, NAVY_2, ROOT, cloud_letters, glow, ring_fill, rounded_mask, save_webp, spectrum_at, star,
                   vertical_gradient)

W, H = 1200, 520
FRAMES = 36
OUT = ROOT / "media"


def sky():
    bg = vertical_gradient(W, H, (14, 18, 44), (92, 70, 112)).convert("RGBA")
    # Warm sunrise glow low on the right, cool storm on the left.
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    warm = np.exp(-(((xx - W * 0.85) / (W * 0.45)) ** 2 + ((yy - H * 1.05) / (H * 0.6)) ** 2))
    arr = np.array(bg, np.float32)
    arr[..., 0] += warm * 120
    arr[..., 1] += warm * 70
    arr[..., 2] += warm * 10
    return Image.fromarray(arr.clip(0, 255).astype(np.uint8), "RGBA")


def arc_layer(progress, phase):
    """A soft rainbow arc centred under the logo; progress 0..1 is how much of the arc is drawn."""
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    cx, cy, r0, band = W / 2, H * 1.25, W * 0.46, 70
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    r = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2)
    ang = np.degrees(np.arctan2(-(yy - cy), xx - cx))  # 180 left .. 0 right
    t = (r - r0) / band
    inside = (t > 0) & (t < 1)
    soft = np.clip(np.minimum(t, 1 - t) * 6, 0, 1) * inside
    # reveal from the left foot towards the right
    reveal = np.clip((180 - ang) / 180 * 1.0, 0, 1)
    vis = np.clip((progress * 1.15 - reveal) * 8, 0, 1)
    rgb = np.zeros((H, W, 3), np.float32)
    tt = np.clip(t, 0, 0.999)
    for c in range(3):
        rgb[..., c] = 0
    cols = np.array([spectrum_at(i / 64 * 0.875) for i in range(64)], np.float32)
    idx = (tt * 63).astype(np.int32)
    rgb = cols[idx]
    a = soft * vis * 0.62
    out = np.dstack([rgb, a * 255]).clip(0, 255).astype(np.uint8)
    layer = Image.fromarray(out, "RGBA")
    return Image.alpha_composite(glow(layer, 22, 0.8), layer)


def clouds(seed, t):
    rnd = random.Random(seed)
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for i in range(14):
        base_x = rnd.uniform(-100, W + 100)
        y = rnd.uniform(H * 0.72, H * 1.05)
        speed = rnd.choice([-1, 1]) * rnd.uniform(4, 9)
        x = (base_x + speed * t * 2 * math.pi) % (W + 300) - 150
        for k in range(5):
            r = rnd.uniform(40, 90)
            ox, oy = rnd.uniform(-90, 90), rnd.uniform(-20, 20)
            shade = int(rnd.uniform(150, 210))
            d.ellipse((x + ox - r, y + oy - r, x + ox + r, y + oy + r), fill=(shade - 40, shade - 30, min(255, shade + 10), 110))
    return layer.filter(ImageFilter.GaussianBlur(10))


def main():
    OUT.mkdir(exist_ok=True)
    base = sky()
    rnd = random.Random(7)
    glints = [(rnd.uniform(0.08, 0.92), rnd.uniform(0.12, 0.88), rnd.uniform(0, 1), rnd.uniform(14, 30)) for _ in range(22)]
    frames = []
    for f in range(FRAMES):
        p = f / FRAMES
        img = base.copy()
        img.alpha_composite(arc_layer(1.0, p))
        img.alpha_composite(clouds(3, p))

        top, mtop = cloud_letters("RAINBOWS", 168, p, seed=5, tracking=4)
        bot, mbot = cloud_letters("& STUFF", 118, (p + 0.25) % 1, seed=9, tracking=6)
        # gentle bob, opposite phases
        b1 = math.sin(p * 2 * math.pi) * 5
        b2 = math.sin(p * 2 * math.pi + 1.6) * 4
        tx, ty = (W - top.width) // 2, int(48 + b1)
        bx, by = (W - bot.width) // 2, int(ty + top.height - 92 + b2)
        img.alpha_composite(bot, (bx, by))
        img.alpha_composite(top, (tx, ty))

        # glints over the letters, twinkling on and off within the loop
        gl = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        d = ImageDraw.Draw(gl)
        for gx, gy, ph, size in glints:
            a = max(0.0, math.sin((p + ph) * 2 * math.pi)) ** 6
            x = W * 0.12 + gx * W * 0.76
            y = 70 + gy * 340
            star(d, x, y, size * (0.6 + 0.4 * a), a)
        img.alpha_composite(glow(gl, 6, 1.6))
        img.alpha_composite(gl)

        # vignette + rounded corners
        yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
        v = 1 - 0.38 * (((xx - W / 2) / (W / 2)) ** 2 + ((yy - H / 2) / (H / 2)) ** 2) ** 1.4
        arr = np.array(img, np.float32)
        arr[..., :3] *= np.clip(v, 0.55, 1)[..., None]
        img = Image.fromarray(arr.clip(0, 255).astype(np.uint8), "RGBA")
        img.putalpha(rounded_mask(W, H, 28))
        frames.append(img)
        print("frame", f)
    size = save_webp(frames, OUT / "logo.webp", 70, quality=80)
    frames[0].save(OUT / "logo_still.png")
    print("logo.webp", size // 1024, "KB")


if __name__ == "__main__":
    main()
