"""Draws the weather buttons of the Game view's bar while simulating: clear (a sun), rain (a cloud and drops),
thunder (a dark cloud and a bolt).

In colour, unlike the transport's white glyphs: the bar shows the weather the sandbox has in full colour and the
other two tinted grey, as the select tool beside them shows its cursor. 32x32, drawn at 8x and downscaled so the
edges are anti-aliased, the glyph filling most of the canvas as the transport's does. Re-run after changing a shape:
python tools/make_weather_icons.py
"""
from PIL import Image, ImageDraw
import math
import os

OUT = os.path.join("src", "main", "resources", "assets", "es", "textures", "gui", "icon")
SIZE = 32
SS = 8  # supersample
W = SIZE * SS

SUN = (255, 204, 64, 255)
CLOUD = (226, 230, 238, 255)
STORM_CLOUD = (138, 145, 160, 255)
DROP = (92, 162, 236, 255)
BOLT = (255, 214, 72, 255)


def s(v):
    return v * SS


def canvas():
    img = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def save(img, name):
    os.makedirs(OUT, exist_ok=True)
    img.resize((SIZE, SIZE), Image.LANCZOS).save(os.path.join(OUT, name + ".png"))
    print("wrote", name)


def circle(d, cx, cy, r, color):
    d.ellipse([s(cx - r), s(cy - r), s(cx + r), s(cy + r)], fill=color)


def stroke(d, x0, y0, x1, y1, width, color):
    """A line with round ends."""
    d.line([s(x0), s(y0), s(x1), s(y1)], fill=color, width=round(s(width)))
    circle(d, x0, y0, width / 2, color)
    circle(d, x1, y1, width / 2, color)


def cloud(d, top, color):
    """A cloud with a flat bottom, its highest point at y = top."""
    circle(d, 11, top + 9, 5, color)
    circle(d, 18.5, top + 6.5, 6.5, color)
    circle(d, 24, top + 10.5, 4, color)
    d.rounded_rectangle([s(6), s(top + 8), s(28), s(top + 15)], radius=s(3.5), fill=color)


# clear: a sun, its disc and eight rays
img, d = canvas()
circle(d, 16, 16, 6.5, SUN)
for i in range(8):
    a = math.radians(i * 45)
    stroke(d, 16 + 9.5 * math.cos(a), 16 + 9.5 * math.sin(a), 16 + 13 * math.cos(a), 16 + 13 * math.sin(a), 2.6, SUN)
save(img, "weather_clear")

# rain: a cloud, and three drops slanting down from under it
img, d = canvas()
cloud(d, 3, CLOUD)
for x in (11, 17, 23):
    stroke(d, x, 22, x - 2, 28, 2.4, DROP)
save(img, "weather_rain")

# thunder: a darker cloud, and a bolt coming out of it
img, d = canvas()
cloud(d, 2, STORM_CLOUD)
d.polygon([(s(x), s(y)) for x, y in [(19, 14), (11.5, 23), (15.5, 23), (12.5, 31), (21.5, 20.5), (17.5, 20.5), (21, 14)]],
          fill=BOLT)
save(img, "weather_thunder")
