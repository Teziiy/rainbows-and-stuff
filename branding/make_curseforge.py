"""Builds branding/curseforge.html (the CurseForge description) from MODRINTH.md."""
import os, re, markdown
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
md = open(os.path.join(ROOT, "MODRINTH.md"), encoding="utf-8").read()
# On CurseForge the Modrinth badge points at the Modrinth project page instead of the profile.
md = md.replace('https://modrinth.com/user/Teziiy"><img src="https://img.shields.io/badge/Modrinth-Teziiy-',
                'https://modrinth.com/mod/rainbows-stuff"><img src="https://img.shields.io/badge/Modrinth-Download-')
md = md.replace('alt="Modrinth Teziiy"', 'alt="Modrinth Download"')
md += ("\n---\n\n*Made with AI assistance: the code, icon, hat texture and description were generated with Claude, "
       "an AI coding assistant. The ideas, design and in-game testing are by Teziiy. The mod doesn't use AI while it runs.*\n")
html = markdown.markdown(md, extensions=["tables"])
html = html.replace('<p align="center">', '<p style="text-align: center;">')
html = re.sub(r'<p><img alt="Rainbows &amp; Stuff" src="([^"]+)" /></p>',
              r'<p style="text-align: center;"><img src="\1" alt="Rainbows &amp; Stuff" width="100%" /></p>', html)
open(os.path.join(ROOT, "branding", "curseforge.html"), "w", encoding="utf-8").write(html)
print(len(html)); print(html[:900])
