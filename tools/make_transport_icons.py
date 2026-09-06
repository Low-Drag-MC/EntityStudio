"""Draws the transport-bar icons (Unreal's Persona transport, left to right):

    to_start  |<     step_back  <|     play  >     pause  ||
    step_forward  |>     to_end  >|     loop  (circular arrow)

Dark glyphs on transparent — they sit on LDLib2's light buttons, beside black button text — 32x32
like LDLib2's own icon set, drawn at 8x and downscaled so the edges are anti-aliased. Re-run after
changing a shape:  python tools/make_transport_icons.py
"""
from PIL import Image, ImageDraw
import math
import os

OUT = os.path.join("src", "main", "resources", "assets", "entitystudio", "textures", "gui", "icon")
SIZE = 32
SS = 8  # supersample
W = SIZE * SS
WHITE = (28, 28, 28, 255)   # the glyph colour; named for the shape helpers below, which predate the choice


def canvas():
    return Image.new("RGBA", (W, W), (0, 0, 0, 0))


def save(img, name):
    os.makedirs(OUT, exist_ok=True)
    img.resize((SIZE, SIZE), Image.LANCZOS).save(os.path.join(OUT, name + ".png"))
    print("wrote", name)


def tri(draw, x0, x1, cy, h, right=True):
    """A triangle spanning x0..x1, centred on cy with height h, pointing right or left."""
    if right:
        draw.polygon([(x0, cy - h / 2), (x1, cy), (x0, cy + h / 2)], fill=WHITE)
    else:
        draw.polygon([(x1, cy - h / 2), (x0, cy), (x1, cy + h / 2)], fill=WHITE)


def bar(draw, x, cy, h, w):
    draw.rectangle([x, cy - h / 2, x + w, cy + h / 2], fill=WHITE)


def s(v):
    return v * SS


CY = s(16)
H = s(16)   # triangle / bar height
BAR = s(3)  # bar width

img = canvas(); d = ImageDraw.Draw(img)
tri(d, s(8), s(24), CY, H, right=True)
save(img, "transport_play")

img = canvas(); d = ImageDraw.Draw(img)
bar(d, s(9), CY, H, s(4)); bar(d, s(19), CY, H, s(4))
save(img, "transport_pause")

# |<  : bar on the left, triangle pointing left
img = canvas(); d = ImageDraw.Draw(img)
bar(d, s(7), CY, H, BAR); tri(d, s(12), s(25), CY, H, right=False)
save(img, "transport_to_start")

# >| : triangle pointing right, bar on the right
img = canvas(); d = ImageDraw.Draw(img)
tri(d, s(7), s(20), CY, H, right=True); bar(d, s(22), CY, H, BAR)
save(img, "transport_to_end")

# <| : triangle pointing left with the bar on its right (one frame back)
img = canvas(); d = ImageDraw.Draw(img)
tri(d, s(7), s(20), CY, H * 0.8, right=False); bar(d, s(21), CY, H * 0.8, BAR)
save(img, "transport_step_back")

# |> : bar on the left, triangle pointing right (one frame forward)
img = canvas(); d = ImageDraw.Draw(img)
bar(d, s(8), CY, H * 0.8, BAR); tri(d, s(12), s(25), CY, H * 0.8, right=True)
save(img, "transport_step_forward")

# loop: a 300-degree arc with an arrowhead at its end
img = canvas(); d = ImageDraw.Draw(img)
r = s(9); cx = s(16); cy = s(16); width = s(3)
d.arc([cx - r, cy - r, cx + r, cy + r], start=-60, end=240, fill=WHITE, width=width)
# arrowhead at the arc's start (-60 degrees), pointing along the arc's tangent (clockwise)
a = math.radians(-60)
tip = (cx + r * math.cos(a), cy + r * math.sin(a))
tangent = (-math.sin(a), math.cos(a))          # direction of increasing angle
back = (-tangent[0], -tangent[1])              # the arrow points against it, closing the loop
normal = (tangent[1], -tangent[0])
size = s(6)
head = [
    (tip[0] + back[0] * -size * 0.2, tip[1] + back[1] * -size * 0.2),
    (tip[0] + back[0] * size + normal[0] * size * 0.7, tip[1] + back[1] * size + normal[1] * size * 0.7),
    (tip[0] + back[0] * size - normal[0] * size * 0.7, tip[1] + back[1] * size - normal[1] * size * 0.7),
]
d.polygon(head, fill=WHITE)
save(img, "transport_loop")
