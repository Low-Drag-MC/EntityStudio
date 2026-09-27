"""Draws the viewport overlay icons:

    overlay_pin  a pushpin: an overlay that stays up when its object is no longer selected
                 (Unreal's actor preview has the same button)

White glyphs on transparent, like tools/make_transport_icons.py and LDLib2's own set, so a button
carrying ``__white_icon__`` has its theme recolour them. 32x32, drawn at 8x and downscaled.
Re-run after changing a shape:
python tools/make_overlay_icons.py
"""
from PIL import Image, ImageDraw
import os

OUT = os.path.join("src", "main", "resources", "assets", "entitystudio", "textures", "gui", "icon")
SIZE = 32
SS = 8  # supersample
W = SIZE * SS
WHITE = (255, 255, 255, 255)


def s(v):
    return v * SS


def save(img, name):
    os.makedirs(OUT, exist_ok=True)
    img.resize((SIZE, SIZE), Image.LANCZOS).save(os.path.join(OUT, name + ".png"))
    print("wrote", name)


img = Image.new("RGBA", (W, W), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
# the head, a collar wider than it, and the needle under both — upright, the way the button reads
d.rounded_rectangle([s(11), s(3), s(21), s(14)], radius=s(2), fill=WHITE)
d.polygon([(s(7), s(19)), (s(25), s(19)), (s(21), s(14)), (s(11), s(14))], fill=WHITE)
d.rectangle([s(15), s(19), s(17), s(29)], fill=WHITE)
save(img, "overlay_pin")
