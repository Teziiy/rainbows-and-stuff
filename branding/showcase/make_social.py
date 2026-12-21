"""GitHub social preview (1280x640, under 1 MB): the logo artwork on a taller canvas. Output: media/social.png"""
import make_logo as logo
from style import cloud_letters

logo.W, logo.H = W, H = 1280, 640

if __name__ == "__main__":
    img = logo.sky()
    img.alpha_composite(logo.arc_layer(1.0, 0))
    img.alpha_composite(logo.clouds(3, 0))
    top, _ = cloud_letters("RAINBOWS", 176, 0, seed=5, tracking=4)
    bot, _ = cloud_letters("& STUFF", 124, 0.25, seed=9, tracking=6)
    y = (H - (top.height + bot.height - 96)) // 2
    img.alpha_composite(bot, ((W - bot.width) // 2, y + top.height - 96))
    img.alpha_composite(top, ((W - top.width) // 2, y))
    out = logo.OUT / "social.png"
    img.convert("RGB").save(out, optimize=True)
    print("social.png", out.stat().st_size // 1024, "KB")
