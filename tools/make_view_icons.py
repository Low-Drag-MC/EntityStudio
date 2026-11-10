"""Draws the editor's view tab icons:

    runtime  the running world's hierarchy: an outliner's rows, and a green play mark beside them

24x24 pixel art in the palette of LDLib2's own tab icons (model.png: grey faces, a (33,33,40) outline), at the size a
tab draws them, so nothing is lost to the game's nearest sampling. Outlined all round, so it reads on a tab's light face
and on its green one alike. Re-run after changing a shape:
python tools/make_view_icons.py
"""
from PIL import Image
import os

OUT = os.path.join("src", "main", "resources", "assets", "entitystudio", "textures", "gui", "icon")
N = 24
INK = (33, 33, 40, 255)
HI = (200, 200, 200, 255)
FILL = (138, 138, 138, 255)
# the Play button's green (PlayButton)
GREEN = (46, 170, 70, 255)
GREEN_HI = (110, 214, 120, 255)


def save(img, name):
    os.makedirs(OUT, exist_ok=True)
    img.save(os.path.join(OUT, name + ".png"))
    print("wrote", name)


def runtime():
    img = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    px = img.load()

    def rect(x0, y0, x1, y1, c):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                px[x, y] = c

    def box(x0, y0, x1, y1):
        rect(x0, y0, x1, y1, INK)
        rect(x0 + 1, y0 + 1, x1 - 1, y1 - 1, FILL)
        rect(x0 + 1, y0 + 1, x1 - 1, y0 + 1, HI)

    # a root row, and two children on the tree's line
    box(1, 1, 6, 6)
    box(8, 2, 22, 5)
    rect(3, 7, 4, 18, INK)
    rect(5, 10, 6, 11, INK)
    box(7, 8, 11, 12)
    box(13, 9, 22, 12)
    rect(5, 17, 6, 18, INK)
    box(7, 15, 11, 19)

    # the play mark: two across for each one down, so its edges step evenly
    fill = set()
    cy, xl, half = 18, 14, 3
    for dy in range(-half, half + 1):
        for x in range(xl, xl + 2 * (half - abs(dy)) + 2):
            fill.add((x, cy + dy))
    for x, y in fill:
        for ox in (-1, 0, 1):
            for oy in (-1, 0, 1):
                q = (x + ox, y + oy)
                if q not in fill and 0 <= q[0] < N and 0 <= q[1] < N:
                    px[q] = INK
    for x, y in fill:
        px[x, y] = GREEN_HI if (x, y - 1) not in fill or (x - 1, y) not in fill else GREEN
    save(img, "runtime")


runtime()
