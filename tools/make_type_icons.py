"""Draws the pin-type icons ES gives types that have none (``type_<name>.png``).

64x64 white, the shape of LDLib2's own type icons (float.png, int.png): a rounded square with the glyph cut out of
it, tinted with the type's colour where it is registered (EsTypeHandles). Drawn four times larger and scaled down, for
the soft edge LDLib2's have.

Re-run after changing a shape:
python tools/make_type_icons.py
"""
import os

from PIL import Image, ImageDraw

OUT = os.path.join("src", "main", "resources", "assets", "es", "textures", "gui", "icon")
N = 64
K = 4


def icon(cut):
    mask = Image.new("L", (N * K, N * K), 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle([4 * K, 4 * K, 60 * K - 1, 60 * K - 1], radius=7 * K, fill=255)
    cut(draw)
    alpha = mask.resize((N, N), Image.LANCZOS)
    img = Image.new("RGBA", (N, N), (255, 255, 255, 0))
    img.putalpha(alpha)
    return img


def scaled(points):
    return [(x * K, y * K) for x, y in points]


def vector_2d(draw):
    # two axes, each with its arrowhead: a value with an x and a y
    draw.rectangle(scaled([(15, 18), (23, 49)]), fill=0)
    draw.rectangle(scaled([(15, 41), (46, 49)]), fill=0)
    draw.polygon(scaled([(19, 8), (8, 22), (30, 22)]), fill=0)
    draw.polygon(scaled([(57, 45), (43, 34), (43, 56)]), fill=0)


def save(img, name):
    os.makedirs(OUT, exist_ok=True)
    img.save(os.path.join(OUT, name + ".png"))
    print("wrote", name)


if __name__ == "__main__":
    save(icon(vector_2d), "type_vector_2d")
