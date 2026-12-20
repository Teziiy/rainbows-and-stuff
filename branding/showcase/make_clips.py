"""
Grades the raw footage from the showcase gametest (RAINBOWS_GALLERY_ONLY=showcase) into the page's clips.
Usage: python make_clips.py <footage dir> [clip names...]
Full-width clips are 960 px wide in a 2.2:1 crop; paired clips are 600 px wide in 16:10.
"""
import sys
from pathlib import Path

from PIL import Image

import grade
from style import ROOT

OUT = ROOT / "media"
FULL, HALF = 960, 600

# name: (source folder, settings). Speeds come from the real tick spacing, so the badge always tells the truth.
CLIPS = {
    "c_grow": ("grow", dict(width=FULL, aspect=2.2, ms=50, cy=0.42, note="Complementary Reimagined")),
    "c_storm": ("storm", dict(width=FULL, aspect=2.2, ms=80, cy=0.40, note="Natural spawn, default settings")),
    "c_chase": ("chase", dict(width=HALF, aspect=1.6, ms=50, cy=0.42, every=2, ms_override=100)),
    "c_double": ("double", dict(width=FULL, aspect=2.2, ms=50, cy=0.33)),
    "c_giant": ("type_giant", dict(width=HALF, aspect=1.6, ms=50, cy=0.40)),
    "c_small": ("type_small", dict(width=HALF, aspect=1.6, ms=50, cy=0.45, zoom=1.5)),
    "c_half": ("type_half", dict(width=HALF, aspect=1.6, ms=50, cy=0.42)),
    "c_quarter": ("type_quarter", dict(width=HALF, aspect=1.6, ms=50, cy=0.42)),
    "c_onecloud": ("type_onecloud", dict(width=FULL, aspect=2.2, ms=50, cy=0.40)),
    "c_pig": ("pig_run", dict(width=FULL, aspect=2.2, ms=50, cy=0.5, grade_args=dict(bloom=0.06, contrast=1.2, sat=1.22, vignette=0.22))),
    "c_wave": ("pig_wave", dict(width=HALF, aspect=1.6, ms=100, cx=0.45, cy=0.3, zoom=2.0, grade_args=dict(bloom=0.06, contrast=1.2, sat=1.22, vignette=0.22))),
    "c_sparkles": ("sparkles", dict(width=HALF, aspect=1.6, ms=50, cy=0.5)),
    "c_macro": ("macro", dict(width=HALF, aspect=1.6, ms=50, cy=0.5, zoom=1.8, grade_args=dict(bloom=0.06, contrast=1.2, sat=1.22, vignette=0.22))),
    "c_reflect": ("reflect", dict(width=FULL, aspect=2.2, ms=50, cy=0.5, note="Brightness 140%")),
    "c_sink": ("sink", dict(width=HALF, aspect=1.6, ms=60, cy=0.45)),
    "c_clear": ("clear", dict(width=HALF, aspect=1.6, ms=60, cy=0.5)),
}


def wipe(folder, out, width=FULL, aspect=2.2, cy=0.4, frames=40, ms=60):
    """Before/after: frame 0000 (shaders off) and 0001 (shaders on) of the same moment, a prism line sweeping."""
    import math
    from PIL import ImageDraw
    from style import spectrum_at
    a = Image.open(Path(folder) / "0000.png").convert("RGB")
    b = Image.open(Path(folder) / "0001.png").convert("RGB")
    box = grade.crop_box(a.width, a.height, aspect, 0.5, cy)
    size = (width, int(width / aspect))
    ga = grade.grade(a.crop(box), bloom=0.0).resize(size, Image.LANCZOS)
    gb = grade.grade(b.crop(box), bloom=0.18).resize(size, Image.LANCZOS)
    out_frames = []
    for i in range(frames):
        k = 0.5 - 0.5 * math.cos(i / frames * 2 * math.pi)
        x = int(size[0] * (0.08 + 0.84 * k))
        img = ga.copy()
        img.paste(gb.crop((0, 0, x, size[1])), (0, 0))
        d = ImageDraw.Draw(img)
        for j in range(6):
            d.line((x - 3 + j, 0, x - 3 + j, size[1]), fill=spectrum_at(j / 6))
        framed = grade.frame_it(img, "SHADERS ON  |  SHADERS OFF", "Complementary Reimagined vs. vanilla")
        out_frames.append(framed)
    from style import save_webp
    s = save_webp(out_frames, out, ms, quality=85)
    print(Path(out).name, s // 1024, "KB")


def still(folder, out, width=FULL, aspect=16 / 9, cy=0.5, badge=None, note=None, box=None):
    f = Image.open(Path(folder) / "0000.png").convert("RGB")
    box = box or grade.crop_box(f.width, f.height, aspect, 0.5, cy)
    g = grade.grade(f.crop(box), bloom=0.0, vignette=0.1).resize((width, int(width / aspect)), Image.LANCZOS)
    img = grade.frame_it(g, badge, note)
    img.save(out, "WEBP", quality=88)
    print(Path(out).name, Path(out).stat().st_size // 1024, "KB")


# Gallery: 16:9, unframed (Modrinth frames gallery images itself), 960 px. name: (folder, title, description, opts)
GALLERY = {
    "g_grow": ("grow", dict(ms=50, cy=0.40)),
    "g_storm": ("storm", dict(ms=80, cy=0.40)),
    "g_double": ("double", dict(ms=50, cy=0.36)),
    "g_pig": ("pig_run", dict(ms=50, cy=0.5, grade_args=dict(bloom=0.06, contrast=1.2, sat=1.22, vignette=0.22))),
    "g_wave": ("pig_wave", dict(ms=100, cx=0.45, cy=0.3, zoom=1.8, grade_args=dict(bloom=0.06, contrast=1.2, sat=1.22, vignette=0.22))),
    "g_giant": ("type_giant", dict(ms=50, cy=0.42)),
    "g_reflect": ("reflect", dict(ms=50, cy=0.5, note="Brightness 140%")),
    "g_sparkles": ("sparkles", dict(ms=50, cy=0.5)),
    "g_sink": ("sink", dict(ms=60, cy=0.45)),
    "g_chase": ("chase", dict(ms=100, cy=0.42, every=2)),
}


def gallery(footage, only):
    for name, (src, opts) in GALLERY.items():
        if only and name not in only:
            continue
        if not (footage / src).exists():
            print("missing", src)
            continue
        opts.setdefault("grade_args", dict(bloom=0.18))
        grade.make_clip(footage / src, OUT / "gallery" / f"{name}.webp", width=960, aspect=16 / 9, quality=80,
                        framed=False, **opts)


def main():
    footage = Path(sys.argv[1])
    only = set(sys.argv[2:])
    OUT.mkdir(exist_ok=True)
    if "gallery" in only or any(o.startswith("g_") for o in only):
        gallery(footage, {o for o in only if o.startswith("g_")})
        return
    for name, (src, opts) in CLIPS.items():
        if only and name not in only:
            continue
        if not (footage / src).exists():
            print("missing", src)
            continue
        opts = dict(opts)
        ms_override = opts.pop("ms_override", None)
        if ms_override:
            opts["ms"] = ms_override
        opts.setdefault("quality", 82)
        opts.setdefault("grade_args", dict(bloom=0.18))
        grade.make_clip(footage / src, OUT / f"{name}.webp", **opts)
    if (not only or "c_shaders" in only) and (footage / "shaders").exists():
        wipe(footage / "shaders", OUT / "c_shaders.webp")
    if (not only or "c_settings" in only) and (footage / "settings").exists():
        still(footage / "settings", OUT / "c_settings.webp", width=HALF, aspect=1.6, badge="/rainbow settings", box=(0, 0, 854, 534))


if __name__ == "__main__":
    main()
