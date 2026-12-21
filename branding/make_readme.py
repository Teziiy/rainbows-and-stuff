"""Builds README.md (the GitHub page) from MODRINTH.md: same showcase, plus download links and build notes."""
import os, re
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO = "https://github.com/Teziiy/rainbows-and-stuff"
MEDIA = "branding/showcase/media/"
md = open(os.path.join(ROOT, "MODRINTH.md"), encoding="utf-8").read()

# Images and the licence come from the repo itself, so every branch and commit shows its own copies.
md = re.sub(r"https://raw\.githubusercontent\.com/Teziiy/rainbows-and-stuff/main/([^\"?]+)\?v=\d+", r"\1", md)
md = md.replace(f"{REPO}/blob/main/LICENSE", "LICENSE")

# Download links take the place of the "source on GitHub" badge.
def badge(url, name, alt):
    return f'<a href="{url}"><img src="{MEDIA}{name}.png" alt="{alt}" height="34"></a>'
stores = "\n".join([
    badge("https://modrinth.com/user/Teziiy", "b_modrinth", "Modrinth"),
    badge("https://www.curseforge.com/minecraft/mc-mods/rainbows-stuff", "b_curseforge", "CurseForge"),
])
md, n = re.subn(rf'<a href="{re.escape(REPO)}"><img [^>]*b_github[^>]*></a>', stores, md)
assert n == 1

building = """## Building

Requires Java 25.

```
./gradlew build
```

The mod jar is written to `build/libs/`.

`./gradlew runClient` starts a test game. `./gradlew runClientGameTest` plays through the rainbow types by itself and captures screenshots. The capture code is in `src/gametest` and isn't part of the released mod.

The artwork and clips on this page are built by the scripts in [`branding/showcase`](branding/showcase). This README is generated from `MODRINTH.md` by `branding/make_readme.py`.

## Licence

[MIT](LICENSE): free to use, change and share, as long as the copyright notice is kept.

"""
credits = md.index(f'<p align="center"><img src="{MEDIA}h_credits.webp')
md = md[:credits] + building + md[credits:]
open(os.path.join(ROOT, "README.md"), "w", encoding="utf-8", newline="\n").write(md)
missing = [p for p in re.findall(r'src="([^"]+)"', md) if not os.path.exists(os.path.join(ROOT, p))]
print("images", md.count("<img"), "missing", missing)
