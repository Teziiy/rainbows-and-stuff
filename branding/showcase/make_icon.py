"""
Animated project icon (GIF, under 256 KB): a fat rainbow arc rising out of a puffy cloud on a night-sky tile, a glint
twinkling on top. Drawn big and bold so it still reads at 64 px and smaller. Output: out/icon.gif, out/icon.png
"""
import math

from PIL import Image, ImageDraw, ImageFilter

from style import ROOT, SPECTRUM, glow, rounded_mask, star, vertical_gradient

S = 4          # supersample
SIZE = 128
N = 16
OUT = ROOT / "media"
BANDS = [SPECTRUM[7], SPECTRUM[6], SPECTRUM[5], SPECTRUM[3], SPECTRUM[2], SPECTRUM[0]]  # red outside .. violet in


def frame(p):
    big = SIZE * S
    img = vertical_gradient(big, big, (24, 30, 74), (70, 58, 120)).convert("RGBA")
    lay = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    # arc grows in, holds, the colours shimmer (brightness ripple running along the bands)
    grow = min(1.0, p / 0.35)
    grow = 1 - (1 - grow) ** 3
    cx, cy = big * 0.5, big * 0.80
    r_out, band = big * 0.43, big * 0.052
    sweep = 180 * grow
    for i, c in enumerate(BANDS):
        rr = r_out - band * i
        shimmer = 1.0 + 0.12 * max(0.0, math.sin((p * 2 - i / len(BANDS)) * 2 * math.pi))
        col = tuple(min(255, int(v * shimmer)) for v in c)
        d.arc((cx - rr, cy - rr, cx + rr, cy + rr), 180, 180 + sweep, fill=col + (255,), width=int(band + 2))
    img.alpha_composite(glow(lay, 10 * S / 4, 0.7))
    img.alpha_composite(lay)
    # cloud at the left foot and a smaller one at the right
    cl = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    cd = ImageDraw.Draw(cl)
    bob = math.sin(p * 2 * math.pi) * big * 0.01

    def puff(x, y, r):
        cd.ellipse((x - r, y - r + bob, x + r, y + r + bob), fill=(250, 251, 255, 255))

    for x, y, r in [(0.18, 0.80, 0.13), (0.32, 0.78, 0.15), (0.45, 0.86, 0.11), (0.10, 0.88, 0.10),
                    (0.30, 0.90, 0.12)]:
        puff(big * x, big * y, big * r)
    if grow > 0.95:
        for x, y, r in [(0.80, 0.83, 0.10), (0.91, 0.86, 0.09), (0.71, 0.88, 0.08)]:
            puff(big * x, big * y, big * r)
    shade = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    sd = ImageDraw.Draw(shade)
    for k in range(40):
        y0 = big * (0.80 + k * 0.005)
        sd.rectangle((0, y0, big, y0 + big * 0.005 + 1), fill=(150, 165, 215, int(255 * k / 39)))
    alpha = cl.getchannel("A")
    shade.putalpha(Image.composite(shade.getchannel("A"), Image.new("L", (big, big), 0), alpha))
    img.alpha_composite(cl)
    img.alpha_composite(shade.filter(ImageFilter.GaussianBlur(S * 3)))
    # glint on the top of the arc
    g = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    a = max(0.0, math.sin((p - 0.45) / 0.55 * math.pi)) if p > 0.45 else 0
    star(ImageDraw.Draw(g), cx + big * 0.12, cy - r_out - band * 0.2, big * 0.12 * (0.4 + 0.6 * a), a, (255, 250, 225))
    img.alpha_composite(glow(g, S * 3, 1.5))
    img.alpha_composite(g)
    return img.resize((SIZE, SIZE), Image.LANCZOS)


def main():
    OUT.mkdir(exist_ok=True)
    frames = [frame(i / N) for i in range(N)]
    # Open on the finished bow (held), then replay the grow: sites that make still thumbnails take the first frame.
    frames = frames[-1:] + frames[:-1]
    durations = [1400] + [60] * (N - 1)
    # GIF: flatten onto the page colour around the rounded corners (Modrinth dark theme card)
    pal_frames = []
    for f in frames:
        bgc = Image.new("RGBA", f.size, (0, 0, 0, 0))
        bgc.alpha_composite(f)
        pal_frames.append(bgc)
    first = pal_frames[0]
    first.save(OUT / "icon.gif", save_all=True, append_images=pal_frames[1:], duration=durations, loop=0,
               disposal=2, optimize=True)
    # CurseForge flattens GIF logos to one frame in its thumbnails but shows a WebP logo as-is, still animated.
    big = [f.resize((256, 256), Image.LANCZOS) for f in frames]
    big[0].save(OUT / "icon.webp", save_all=True, append_images=big[1:], duration=durations, loop=0, quality=90)
    frames[0].save(OUT / "icon.png")
    frames[0].resize((64, 64), Image.LANCZOS).save(OUT / "icon_64.png")
    frames[0].resize((32, 32), Image.LANCZOS).save(OUT / "icon_32.png")
    print("icon.gif", (OUT / "icon.gif").stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
