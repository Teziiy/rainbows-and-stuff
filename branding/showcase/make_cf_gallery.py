"""CurseForge gallery copies: the same clips, re-encoded where needed to stay under its 2 MB upload limit."""
from pathlib import Path

from PIL import Image, ImageSequence

from style import ROOT

SRC, OUT, LIMIT = ROOT / "media" / "gallery", ROOT / "media" / "gallery_cf", 1_900_000

OUT.mkdir(exist_ok=True)
for f in sorted(SRC.glob("g_*.webp")):
    im = Image.open(f)
    frames = [fr.convert("RGB") for fr in ImageSequence.Iterator(im)]
    ms = im.info.get("duration", 50)
    target = OUT / f.name
    if f.stat().st_size <= LIMIT:
        target.write_bytes(f.read_bytes())
    else:
        for q in (72, 66, 60, 55, 50):
            frames[0].save(target, save_all=True, append_images=frames[1:], duration=ms, loop=0, quality=q, method=5)
            if target.stat().st_size <= LIMIT:
                break
    print(f.name, len(frames), "frames", target.stat().st_size // 1024, "KB")
