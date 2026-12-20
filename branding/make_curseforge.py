"""Builds branding/curseforge.html (the CurseForge description) from MODRINTH.md."""
import os, re, markdown
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
md = open(os.path.join(ROOT, "MODRINTH.md"), encoding="utf-8").read()
# On CurseForge, leave out the Modrinth badge.
md = re.sub(r'<a href="https://modrinth\.com[^\n]*\n', "", md)
md += ("\n---\n\n*Made with AI assistance: the code, icon, logo and header artwork, hat texture and description "
       "were generated with Claude, an AI coding assistant. The clips are real in-game footage of the mod. The ideas, design and in-game testing are by Teziiy. The mod doesn't use AI while it runs.*\n")
html = markdown.markdown(md, extensions=["tables"])
html = html.replace('<p align="center">', '<p style="text-align: center;">')
html = re.sub(r'<p><img alt="Rainbows &amp; Stuff" src="([^"]+)" /></p>',
              r'<p style="text-align: center;"><img src="\1" alt="Rainbows &amp; Stuff" width="100%" /></p>', html)
# CurseForge keeps an image's width but drops its height, so size the badges by width instead.
from PIL import Image
MEDIA = os.path.join(ROOT, "branding", "showcase", "media")
def by_width(m):
    w, h = Image.open(os.path.join(MEDIA, m.group(2))).size
    return f'{m.group(1)}width="{round(w * int(m.group(3)) / h)}"'
html = re.sub(r'(<img src="[^"]*/media/(b_\w+\.png)\?[^"]*" alt="[^"]*" )height="(\d+)"', by_width, html)
open(os.path.join(ROOT, "branding", "curseforge.html"), "w", encoding="utf-8").write(html)
print(len(html)); print(html[:900])
