"""Link badges for under the logo, in the page's prism-edged pill style. Output: media/b_*.png"""
from style import ROOT, pill

OUT = ROOT / "media"

BADGES = {
    "b_modrinth": "MODRINTH",
    "b_curseforge": "CURSEFORGE",
    "b_github": "SOURCE ON GITHUB",
    "b_issues": "REPORT A BUG",
    "b_licence": "MIT LICENCE",
    "b_client": "CLIENT-SIDE",
}

if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    for name, text in BADGES.items():
        img = pill(text, size=26)
        img.save(OUT / f"{name}.png")
        print(name, img.size)
