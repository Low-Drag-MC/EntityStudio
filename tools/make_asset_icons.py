"""Draws the asset-type icons of the Resources panel and the component icons (``component_<name>.png``).

32x32 pixel art, drawn at the size the editor shows them: a type-strip or list icon is 16 GUI units, 32 screen
pixels at GUI scale 2, and Minecraft samples GUI textures nearest — a larger icon loses whole rows and columns there,
its one-pixel outlines flickering in and out. (The hand-drawn 48-pixel icons beside these — skeleton, blueprint,
abp, animation_clip, blend_space — are left as they are.)

Every shape is built from clean pixel primitives, never from a rasterised polygon or ellipse: circles from a
per-pixel distance test (symmetric, even steps), slopes only at 1:1, 1:2, 2:1 or 3:4, small organic shapes (heart,
star) drawn out as pixel art below. The hand-drawn icons' look: an outlined figure is flat — outline, fill, a
highlight along its top — and only an unoutlined node box (the blueprint's) sits on a shadow.

An asset icon is written twice: ``<name>.png`` (type strip, pickers, editor tabs) with corner brackets, and
``<name>_bg.png`` (the same over the grey square a resource cell shows). A component icon has neither.

Re-run after changing a shape:
python tools/make_asset_icons.py
"""
import glob
import io
import os
import zipfile

from PIL import Image

OUT = os.path.join("src", "main", "resources", "assets", "es", "textures", "gui", "icon")
S = 32

CLEAR = (0, 0, 0, 0)
SHADOW = (39, 46, 56, 255)
INK = (9, 9, 17, 255)
LINE = (190, 190, 190, 255)
WHITE = (236, 236, 236, 255)
CELL_BG = (77, 79, 89, 255)
# the hand-drawn icons' corner bracket, its gradient from the corner out
BRACKET = [(146, 168, 184, 255), (109, 126, 139, 255), (74, 98, 115, 255), (61, 81, 95, 255)]

# (fill, highlight) — the blueprint nodes' colours, and a few more in the same muted key
BLUE = ((62, 79, 110, 255), (108, 128, 157, 255))
GREEN = ((68, 106, 59, 255), (105, 143, 96, 255))
PURPLE = ((81, 63, 111, 255), (133, 120, 163, 255))
ORANGE = ((127, 54, 27, 255), (163, 112, 92, 255))
RED = ((168, 50, 50, 255), (222, 112, 104, 255))
YELLOW = ((214, 166, 52, 255), (246, 220, 128, 255))
AMBER = ((206, 122, 50, 255), (240, 178, 112, 255))
GRAY = ((136, 136, 136, 255), (176, 176, 177, 255))
LIGHT = ((176, 176, 177, 255), (218, 218, 218, 255))
STEEL = ((96, 98, 104, 255), (128, 130, 136, 255))
DARK = ((58, 62, 72, 255), (88, 94, 106, 255))
GLASS = ((126, 156, 174, 255), (196, 218, 230, 255))
CORK = ((118, 82, 50, 255), (158, 118, 78, 255))
WOOD_TOP = ((158, 118, 78, 255), (190, 152, 106, 255))
WOOD_DARK = ((86, 58, 34, 255), (118, 82, 50, 255))
CYAN = ((78, 137, 172, 255), (150, 198, 222, 255))
PINK = ((178, 56, 128, 255), (226, 120, 184, 255))
SKY = ((112, 176, 208, 255), (176, 222, 240, 255))
SKY_LEFT = ((66, 122, 160, 255), (150, 198, 222, 255))
SKY_RIGHT = ((44, 84, 118, 255), (108, 160, 190, 255))
LEAF = ((92, 142, 74, 255), (132, 180, 108, 255))
LEAF_LEFT = ((62, 100, 52, 255), (62, 100, 52, 255))
LEAF_RIGHT = ((44, 74, 40, 255), (44, 74, 40, 255))
GRASS = ((98, 152, 76, 255), (138, 190, 110, 255))
# a slab's two sides, left then right
GRASS_LIP = ((74, 118, 60, 255), (56, 92, 48, 255))
DIRT = ((118, 82, 50, 255), (86, 58, 34, 255))
DIRT_FLECK = ((146, 106, 68, 255), (66, 44, 26, 255))
VOLUME = (110, 200, 104)
VOLUME_EDGE = (176, 240, 160, 255)

# the animation clip's film, for the montage
FILM_EDGE = (106, 106, 106, 255)
FILM = (58, 58, 58, 255)
FILM_HOLE = (27, 27, 27, 255)
FILM_INSIDE = (41, 41, 41, 255)
TICK = (52, 52, 52, 255)


def darken(color, k=0.72):
    return tuple(int(c * k) for c in color[:3]) + (255,)


# ------------------------------------------------------------------------------------------- masks
# a mask is a set of (x, y) pixels

def rect(x0, y0, x1, y1):
    return {(x, y) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1)}


def disc(x0, y0, d):
    """A filled circle d pixels across with its bounding box at (x0, y0)."""
    c = (d - 1) / 2
    r2 = (d / 2) ** 2
    return {(x0 + i, y0 + j) for i in range(d) for j in range(d) if (i - c) ** 2 + (j - c) ** 2 < r2}


def ring(x0, y0, d, width):
    return disc(x0, y0, d) - disc(x0 + width, y0 + width, d - 2 * width)


def rbox(x0, y0, x1, y1, r):
    """A box with its corners rounded by a circle of radius r."""
    out = set()
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            cx = min(max(x + 0.5, x0 + r), x1 + 1 - r)
            cy = min(max(y + 0.5, y0 + r), y1 + 1 - r)
            if (x + 0.5 - cx) ** 2 + (y + 0.5 - cy) ** 2 <= r * r:
                out.add((x, y))
    return out


def spans(first_row, widths, centre2):
    """Rows of the given half-widths, symmetric about x = centre2 / 2 (an even centre2 = a pixel boundary)."""
    out = set()
    for i, hw in enumerate(widths):
        for x in range(centre2 // 2 - hw, (centre2 + 1) // 2 + hw):
            out.add((x, first_row + i))
    return out


def ellipse(cx, cy, a, b):
    return {(x, y) for x in range(S) for y in range(S) if ((x + 0.5 - cx) / a) ** 2 + ((y + 0.5 - cy) / b) ** 2 < 1}


def art(rows, x0, y0, ch="#"):
    return {(x0 + x, y0 + y) for y, row in enumerate(rows) for x, c in enumerate(row) if c == ch}


def line(x0, y0, x1, y1, w):
    """A line w pixels thick; give it a 1:1, 1:2, 2:1 or straight slope for even steps."""
    out = set()
    dx, dy = abs(x1 - x0), -abs(y1 - y0)
    sx, sy = (1 if x0 < x1 else -1), (1 if y0 < y1 else -1)
    err, x, y = dx + dy, x0, y0
    lo = -(w // 2)
    while True:
        out |= rect(x + lo, y + lo, x + lo + w - 1, y + lo + w - 1)
        if (x, y) == (x1, y1):
            return out
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            x += sx
        if e2 <= dx:
            err += dx
            y += sy


def walk(points):
    """Every pixel along a polyline of straight, 1:1 and 2:1 legs, in order."""
    out = []
    for (ax, ay), (bx, by) in zip(points, points[1:]):
        n = max(abs(bx - ax), abs(by - ay))
        out += [(ax + round((bx - ax) * i / n), ay + round((by - ay) * i / n)) for i in range(n)]
    return out + [points[-1]]


def dotted(points, step=3, size=2):
    return set().union(*(rect(x, y, x + size - 1, y + size - 1) for x, y in walk(points)[::step]))


def turned(mask, quarters):
    """The mask turned by quarter turns about the canvas centre."""
    for _ in range(quarters):
        mask = {(S - 1 - y, x) for x, y in mask}
    return mask


def dot3(x, y):
    """A three-pixel round dot."""
    return rect(x, y, x + 2, y + 2) - {(x, y), (x + 2, y), (x, y + 2), (x + 2, y + 2)}


def grow(mask):
    return mask | {(x + a, y + b) for x, y in mask for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))}


def shifted(mask, dx, dy):
    return {(x + dx, y + dy) for x, y in mask}


# ------------------------------------------------------------------------------------------- painting

class Part:
    def __init__(self, mask, colors, outline=INK, shadow=True):
        self.mask, self.colors, self.outline, self.shadow = mask, colors, outline, shadow


def put(img, mask, color):
    for x, y in mask:
        if 0 <= x < S and 0 <= y < S:
            img.putpixel((x, y), color)


def fill(img, mask, colors):
    """The fill, a highlight along the top edge."""
    face, hl = colors
    for x, y in mask:
        put(img, {(x, y)}, hl if (x, y - 1) not in mask else face)


def draw(img, *parts):
    """The node boxes' shadows first, then each part's outline and fill in order — a later part over an earlier one,
    its outline the seam between them."""
    for p in parts:
        if p.shadow and not p.outline:
            put(img, shifted(p.mask, 1, 1), SHADOW)
    for p in parts:
        if p.outline:
            put(img, grow(p.mask) - p.mask, p.outline)
        fill(img, p.mask, p.colors)


def node(x0, y0, x1, y1, colors, shadow=True):
    """A blueprint node box: its corners cut by a pixel, no outline."""
    return Part(rect(x0 + 1, y0, x1 - 1, y1) | rect(x0, y0 + 1, x1, y1 - 1), colors, outline=None, shadow=shadow)


def canvas():
    return Image.new("RGBA", (S, S), CLEAR)


def brackets(img):
    for i, c in enumerate(BRACKET):
        for x, y in ((1 + i, 1), (1, 1 + i)):
            for mx, my in ((x, y), (S - 1 - x, y), (x, S - 1 - y), (S - 1 - x, S - 1 - y)):
                img.putpixel((mx, my), c)


# ------------------------------------------------------------------------------------------- shapes

HEART = [
    ".###...###.",
    "#####.#####",
    "###########",
    "###########",
    ".#########.",
    "..#######..",
    "...#####...",
    "....###....",
    ".....#.....",
]

STAR = [
    ".....#.....",
    ".....#.....",
    "....###....",
    "###########",
    ".#########.",
    "..#######..",
    "..#######..",
    ".####.####.",
    ".##.....##.",
]

SPARKLE_MID = [6, 4, 2, 1, 1, 0, 0]
SPARKLE_SMALL = [4, 2, 1, 0, 0]


def sparkle(cx, cy, hw):
    """A four-pointed sparkle centred on a pixel, the same turned a quarter: the half-width list must be its own
    inverse, or the arms come out uneven."""
    n = len(hw) - 1
    out = {(cx + dx, cy + dy) for dy in range(-n, n + 1) for dx in range(-n, n + 1) if abs(dx) <= hw[abs(dy)]}
    assert all((cx + (y - cy), cy + (x - cx)) in out for x, y in out), "sparkle half-widths are not symmetric"
    return out


# A lightning bolt as rows, each edge at one steady slope: the long edges 3:4, the top's right edge 1:2, the tail's
# left 1:3 — a narrow head leaning right, the right notch, the left notch, a long tail to a point.
# (top-left x, top-right x, right notch row, right notch x, left notch row, left notch x, tip row)
BOLT_BIG = (11, 14, 9, 16, 15, 7, 25)
BOLT_SMALL = (6, 7, 5, 9, 8, 4, 13)


def bolt(x0, y0, spec):
    left_top, right_top, notch_r, right_low, notch_l, left_low, tip = spec
    out = set()
    for y in range(tip + 1):
        a = left_top - y * 3 // 4 if y < notch_l else left_low - (y - notch_l) // 3
        b = right_top - y // 2 if y < notch_r else right_low - (y - notch_r) * 3 // 4
        out |= {(x0 + x, y0 + y) for x in range(a, b + 1)}
    return out


def diamond(cx, cy, r):
    return {(x, y) for x in range(cx - r, cx + r + 1) for y in range(cy - r, cy + r + 1) if abs(x - cx) + abs(y - cy) <= r}


def down_arrow(x0, y0, shaft_w, shaft_h, head_hw):
    """A downward arrow, centred on the pixel boundary at x0 + head_hw: its head narrowing 1:1 to a two-pixel tip."""
    cx = x0 + head_hw
    shaft = rect(cx - shaft_w // 2, y0, cx + shaft_w // 2 - 1, y0 + shaft_h - 1)
    head = {(x, y0 + shaft_h + i) for i in range(head_hw) for x in range(cx - head_hw + i, cx + head_hw - i)}
    return shaft | head


def iso_box(x0, half, top, depth):
    """A box seen from above at 2:1: its top face, left face and right face, centred on x0 + half."""
    faces = (set(), set(), set())
    c = x0 + half - 0.5
    for x in range(x0, x0 + 2 * half):
        u = int(abs(x - c))
        y0, y1 = top + u // 2, top + half - 1 - u // 2
        faces[0].update((x, y) for y in range(y0, y1 + 1))
        faces[1 if x < x0 + half else 2].update((x, y) for y in range(y1 + 1, y1 + 1 + depth))
    return faces


def block(img, x0, half, top, depth, colors, outline=True):
    """An iso_box painted: its top's colours, its left side's, its right side's."""
    faces = iso_box(x0, half, top, depth)
    whole = set().union(*faces)
    if outline:
        put(img, grow(whole) - whole, INK)
    for face, pair in zip(faces, colors):
        fill(img, face, pair)


def ground(img, x0, half, top, depth):
    """A slab of ground: grass hanging unevenly over dirt."""
    face, *sides = iso_box(x0, half, top, depth)
    whole = face.union(*sides)
    put(img, grow(whole) - whole, INK)
    fill(img, face, GRASS)
    for side, lip, dirt, fleck in zip(sides, GRASS_LIP, DIRT, DIRT_FLECK):
        for x, y in side:
            down = y - min(yy for xx, yy in side if xx == x)
            hang = 3 if x // 2 % 3 == 0 else 2
            speck = down > hang and (x * 5 + down * 3) % 11 == 0
            put(img, {(x, y)}, lip if down < hang else fleck if speck else dirt)


def volume(img, faces, inner_x):
    """A see-through box: its faces tinted, its edges drawn."""
    top, left, right = faces
    put(img, top, VOLUME + (150,))
    put(img, left, VOLUME + (105,))
    put(img, right, VOLUME + (70,))
    whole = top | left | right
    edges = {(x, y) for x, y in whole if any((x + a, y + b) not in whole for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))}
    edges |= {(x, y) for x, y in top if (x, y + 1) not in top} | {(x, y) for x, y in left if x == inner_x}
    put(img, edges, VOLUME_EDGE)


# ------------------------------------------------------------------------------------------- the asset icons

def prefab():
    """Blocks put together into one object, the last one going into its place."""
    img = canvas()
    s = 5
    back, right, left, front = (11, 10), (16, 12), (6, 12), (11, 15)
    lower = [(x, y + s) for x, y in (back, right, left, front)]
    blocks = lower + [back, right, left]
    whole = set().union(*(face for x, y in blocks for face in iso_box(x, s, y, s)))
    put(img, grow(whole) - whole, INK)
    stone = (LIGHT, GRAY, STEEL)
    # every other block a shade darker, which is all that parts them
    worn = [(darken(face, 0.9), light) for face, light in stone]
    for i, (x, y) in enumerate(blocks):
        block(img, x, s, y, s, worn if i in (1, 2, 4) else stone, outline=False)
    block(img, 11, s, 3, s, (SKY, SKY_LEFT, SKY_RIGHT))
    return img


def scene():
    """A piece of ground with a tree and an object on it."""
    img = canvas()
    ground(img, 2, 14, 13, 4)
    draw(img, Part(rect(11, 12, 13, 19), CORK))
    put(img, rect(13, 12, 13, 19), WOOD_DARK[0])
    block(img, 5, 7, 1, 7, (LEAF, LEAF_LEFT, LEAF_RIGHT))
    block(img, 17, 6, 12, 6, (SKY, SKY_LEFT, SKY_RIGHT))
    return img


def source_model():
    img = canvas()
    top, left, right = iso_box(8, 8, 14, 8)
    draw(img, Part(top | left | right, GRAY))
    fill(img, top, LIGHT)
    fill(img, left, GRAY)
    fill(img, right, STEEL)
    draw(img, Part(down_arrow(11, 2, 4, 5, 5), GREEN))
    return img


def physics_asset():
    img = canvas()
    # a ragdoll: each body its own capsule, the seams between them dark, a pin on every joint
    draw(img,
         Part(disc(12, 1, 8), AMBER),
         Part(rbox(11, 10, 20, 16, 2), AMBER), Part(rbox(12, 18, 19, 20, 1), AMBER),
         Part(rbox(6, 11, 9, 13, 1), AMBER), Part(rbox(1, 11, 4, 13, 1), AMBER),
         Part(rbox(22, 11, 25, 13, 1), AMBER), Part(rbox(27, 11, 30, 13, 1), AMBER),
         Part(rbox(12, 22, 14, 25, 1), AMBER), Part(rbox(17, 22, 19, 25, 1), AMBER),
         Part(rbox(12, 27, 14, 30, 1), AMBER), Part(rbox(17, 27, 19, 30, 1), AMBER))
    put(img, {(10, 12), (21, 12), (5, 12), (26, 12), (13, 21), (18, 21), (13, 26), (18, 26)}, WHITE)
    return img


def chain_preset():
    img = canvas()
    joints = [(6, 5), (6, 11), (9, 17), (15, 23), (25, 28)]
    rods = set()
    for (ax, ay), (bx, by) in zip(joints, joints[1:]):
        rods |= line(ax, ay, bx, by, 3)
    draw(img, Part(rbox(2, 2, 10, 4, 1), STEEL), Part(rods, GREEN))
    draw(img, *[Part(disc(x - 1, y - 1, 4), LIGHT) for x, y in joints[1:]])
    return img


def physical_material():
    img = canvas()
    draw(img, Part(rect(3, 24, 28, 27), GRAY))
    for x in range(5, 27, 4):
        put(img, {(x + i, 27 - i) for i in range(3)}, darken(GRAY[0]))
    for i, rise in enumerate((0, 5, 8, 10, 11)):
        x, y = 4 + i * 3, 21 - rise
        put(img, rect(x, y, x + 1, y + 1), LINE)
    draw(img, Part(disc(18, 4, 11), CYAN))
    put(img, {(21, 6), (22, 6), (20, 7)}, WHITE)
    return img


def cloth():
    img = canvas()
    # a cloth hung from a rod: pinned along its top, flaring a little, its hem in three scallops, two folds down it
    widths = [9, 9, 9, 10, 10, 10, 10, 11, 11, 11, 11, 11, 12, 12, 12, 12]
    top = 7
    hem = top + len(widths) - 1
    sheet = spans(top, widths, 32)
    # the scallops: a notch two rows deep between each third of the hem, its corners rounded off
    sheet -= {(x, y) for x in (11, 12, 19, 20) for y in (hem - 1, hem)} | {(4, hem), (27, hem)}
    rod = rbox(3, 4, 28, 6, 1)
    draw(img, Part(sheet, RED), Part(rod, STEEL))
    fold = darken(RED[0])
    put(img, {(x, y) for x in (11, 20) for y in range(top + 3, hem - 1)}, fold)
    put(img, {(7, top), (16, top), (24, top)}, WHITE)
    return img


def montage():
    img = canvas()
    for top in (5, 22):
        put(img, rect(0, top, 31, top + 4), FILM)
        put(img, rect(0, top, 31, top) | rect(0, top + 4, 31, top + 4), FILM_EDGE)
        for x in range(1, 31, 4):
            put(img, rect(x, top + 1, x + 1, top + 2), FILM_HOLE)
    put(img, rect(0, 10, 31, 21), FILM_INSIDE)
    for (x0, x1), colors in (((1, 9), ORANGE), ((11, 20), GREEN), ((22, 30), PURPLE)):
        draw(img, node(x0, 13, x1, 19, colors))
        put(img, {(x0, 10), (x0 + 1, 10), (x0, 11)}, WHITE)
    put(img, rect(15, 10, 15, 21), WHITE)
    return img


def sequence():
    """A timeline: three tracks with a stretch on each, a clapper's stripes along the top, and the playhead."""
    img = canvas()
    put(img, rect(1, 3, 30, 7), FILM)
    put(img, rect(1, 3, 30, 3) | rect(1, 7, 30, 7), FILM_EDGE)
    for x in range(3, 30, 6):
        put(img, line(x, 6, x + 2, 4, 2), WHITE)
    put(img, rect(1, 10, 30, 28), FILM_INSIDE)
    for y in (15, 21):
        put(img, rect(1, y, 30, y), TICK)
    for (x0, x1), y0, colors in (((3, 14), 11, CYAN), ((10, 26), 17, ORANGE), ((6, 18), 23, GREEN)):
        draw(img, node(x0, y0, x1, y0 + 3, colors, shadow=False))
    put(img, rect(20, 9, 20, 29), WHITE)
    put(img, {(19, 9), (21, 9), (19, 8), (20, 8), (21, 8)}, WHITE)
    return img


def move_graph():
    img = canvas()
    put(img, rect(12, 6, 20, 7), LINE)
    draw(img, node(3, 4, 12, 9, BLUE), node(20, 4, 28, 9, ORANGE))
    put(img, rect(3, 16, 8, 17) | rect(5, 19, 9, 20) | rect(7, 22, 10, 23), LINE)
    head = {(21 + c, y) for c in range(7) for y in range(13 + c, 27 - c)}
    draw(img, Part(rect(12, 17, 21, 22) | head, GREEN))
    return img


def ability():
    img = canvas()
    draw(img, Part(bolt(8, 3, BOLT_BIG), YELLOW))
    return img


def ability_set():
    img = canvas()
    draw(img, Part(rbox(12, 2, 28, 21, 2), PURPLE), Part(rbox(8, 6, 24, 25, 2), BLUE), Part(rbox(4, 10, 20, 29, 2), LIGHT))
    draw(img, Part(bolt(8, 13, BOLT_SMALL), YELLOW))
    return img


def attribute_set():
    img = canvas()
    draw(img, Part(art(HEART, 10, 3), RED))
    put(img, {(12, 4), (11, 5)}, WHITE)
    for row, (colors, full) in enumerate(((RED, 0.85), (BLUE, 0.6), (GREEN, 0.4))):
        y = 15 + row * 5
        draw(img, Part(rect(5, y, 26, y + 2), DARK))
        fill(img, rect(5, y, 5 + int(21 * full), y + 2), colors)
    return img


def gameplay_effect():
    img = canvas()
    draw(img, Part(disc(7, 11, 18) | rect(13, 5, 18, 12), GLASS))
    fill(img, {(x, y) for x, y in disc(9, 13, 14) if y >= 19}, PURPLE)
    put(img, {(10, 20), (10, 21), (11, 19)}, (222, 212, 238, 255))
    draw(img, Part(rbox(12, 2, 19, 5, 1), CORK))
    return img


def calculation():
    img = canvas()
    draw(img, Part(rbox(6, 2, 25, 29, 2), STEEL))
    put(img, rect(8, 4, 23, 10), SHADOW)
    fill(img, rect(9, 5, 22, 9), GREEN)
    put(img, art(["###", "#.#", "#.#", "#.#", "###"], 18, 5), (40, 64, 36, 255))
    for row in range(4):
        for col in range(3):
            x, y = 9 + col * 5, 13 + row * 4
            draw(img, node(x, y, x + 3, y + 2, ORANGE if (row, col) == (3, 2) else LIGHT))
    return img


def gameplay_cue():
    img = canvas()
    for d, color in ((15, CYAN[1]), (23, CYAN[0]), (31, CYAN[0])):
        r = d / 2
        o = 10 - (d - 1) // 2
        put(img, {(x, y) for x, y in ring(o, 16 - (d - 1) // 2, d, 2) if x >= 10 + r * 0.55 and abs(y - 16) <= r * 0.75},
            color)
    draw(img, Part(sparkle(10, 16, SPARKLE_MID), YELLOW))
    put(img, dot3(9, 15), WHITE)
    return img


def tag_table():
    img = canvas()

    def tag(x0, y0):
        tip = {(x0 + c, y0 + r) for r in range(13) for c in range(6) if c >= 6 - min(r, 12 - r)}
        return tip | rect(x0 + 6, y0, x0 + 22, y0 + 12)

    draw(img, Part(tag(6, 14), PURPLE), Part(tag(3, 5), ORANGE))
    put(img, rect(7, 10, 8, 11), INK)
    for x in range(12, 24, 2):
        put(img, {(x, 9)}, (214, 168, 148, 255))
    for x in range(12, 20, 2):
        put(img, {(x, 13)}, (214, 168, 148, 255))
    return img


def collision_settings():
    img = canvas()
    blue, orange = rect(3, 11, 18, 26), rect(13, 4, 28, 19)
    draw(img, Part(blue, BLUE), Part(orange, ORANGE), Part(blue & orange, YELLOW))
    put(img, rect(15, 12, 16, 17) | rect(13, 14, 18, 15), WHITE)
    return img


def team_settings():
    img = canvas()
    shield = spans(5, [10] * 10 + [9, 9, 8, 7, 6, 5, 4, 3, 2, 1], 32)
    draw(img, Part(shield, BLUE))
    fill(img, {(x, y) for x, y in shield if x >= 16}, RED)
    put(img, {(x, y) for x, y in shield if x in (15, 16)}, LINE)
    return img


def sense():
    img = canvas()
    cone = {(x, y) for x in range(13, 31) for y in range(16 - (x - 13) // 2, 17 + (x - 13) // 2)}
    draw(img, Part(cone, GREEN, outline=None))
    for x in range(18, 31, 3):
        put(img, {(x, y) for y in range(16 - (x - 13) // 2 + 1, 17 + (x - 13) // 2)}, GREEN[1])
    draw(img, Part(spans(11, [2, 4, 6, 7, 7, 7, 7, 7, 6, 4, 2], 22), (WHITE, WHITE)))
    fill(img, disc(7, 12, 8), BLUE)
    put(img, disc(9, 14, 4), INK)
    put(img, {(9, 14)}, WHITE)
    return img


def state_tree():
    img = canvas()
    put(img, rect(15, 9, 16, 12) | rect(7, 12, 24, 12) | rect(7, 12, 7, 15) | rect(24, 12, 24, 15) | rect(24, 22, 24, 24),
        LINE)
    draw(img, node(10, 4, 21, 9, ORANGE), node(2, 16, 12, 21, BLUE), node(19, 16, 29, 21, GREEN),
         node(19, 25, 29, 29, PURPLE))
    return img


def state_tree_node():
    img = canvas()
    draw(img, node(4, 5, 27, 27, DARK))
    draw(img, Part(rect(5, 5, 26, 5) | rect(4, 6, 27, 10), ORANGE, outline=None, shadow=False))
    put(img, rect(15, 16, 15, 17) | rect(11, 18, 20, 18) | rect(11, 18, 11, 19) | rect(20, 18, 20, 19), LINE)
    draw(img, *[Part(dot3(x, y), LIGHT, outline=None, shadow=False) for x, y in ((6, 14), (6, 20), (23, 17))],
         Part(rect(13, 13, 18, 15), ORANGE, outline=None, shadow=False),
         Part(rect(9, 20, 13, 22), BLUE, outline=None, shadow=False),
         Part(rect(18, 20, 22, 22), GREEN, outline=None, shadow=False))
    return img


def control_rig():
    img = canvas()
    # a limb of two bones, and what it is pulled by: a ring round the elbow, a box on the hand
    draw(img, Part(line(7, 25, 15, 17, 2) | line(15, 17, 23, 9, 2), LIGHT),
         Part(disc(4, 22, 6), GRAY))
    draw(img, Part(ring(9, 11, 13, 2), YELLOW),
         Part(rbox(19, 3, 28, 12, 1) - rect(22, 6, 25, 9), CYAN))
    return img


def ik_rig():
    img = canvas()
    # a 2-segment bone chain with root joint, mid joint and an amber IK goal diamond at the tip
    draw(img, Part(line(6, 24, 15, 16, 2) | line(15, 16, 23, 9, 2), LIGHT),
         Part(disc(4, 22, 6), BLUE),
         Part(disc(13, 14, 5), GRAY),
         Part(diamond(24, 8, 9) - diamond(24, 8, 3), AMBER))
    return img


def ik_retargeter():
    img = canvas()
    # two bone stems (source left in blue, target right in green) linked by a transfer arrow
    draw(img, Part(line(8, 25, 8, 9, 2), LIGHT),
         Part(disc(5, 6, 6), BLUE),
         Part(line(24, 25, 24, 7, 2), LIGHT),
         Part(disc(21, 4, 6), GREEN),
         Part(rect(12, 15, 19, 17) | line(17, 12, 20, 16, 1) | line(17, 20, 20, 16, 1), AMBER))
    return img


def combo_graph():
    img = canvas()
    put(img, line(6, 25, 14, 17, 2) | line(14, 17, 23, 8, 2), LINE)
    draw(img, Part(disc(3, 22, 7), BLUE), Part(disc(11, 14, 7), PURPLE), Part(art(STAR, 18, 3), YELLOW))
    return img


def input_action():
    img = canvas()
    draw(img, Part(rbox(5, 6, 26, 27, 2), STEEL))
    fill(img, rbox(7, 7, 24, 22, 2), LIGHT)
    put(img, down_arrow(11, 10, 4, 4, 5), STEEL[0])
    return img


def anim_layer_interface():
    img = canvas()
    # the layers it declares, hollow: a name and a pose pin each, no body
    for top in (4, 13, 22):
        draw(img, Part(rbox(4, top, 21, top + 5, 2) - rect(6, top + 2, 19, top + 3), BLUE),
             Part(rect(22, top + 2, 24, top + 3), LIGHT), Part(rect(25, top + 1, 28, top + 4), LIGHT))
    return img


def input_context():
    img = canvas()
    draw(img, Part(rbox(2, 9, 29, 24, 2), DARK))
    for row, (start, count) in enumerate(((5, 8), (6, 7), (7, 7))):
        y = 12 + row * 3
        for i in range(count):
            fill(img, rect(start + i * 3, y, start + i * 3 + 1, y + 1), LIGHT)
    fill(img, rect(10, 21, 21, 22), LIGHT)
    return img


def targeting_preset():
    img = canvas()
    ticks = [rect(15, 2, 16, 9), rect(15, 22, 16, 29), rect(2, 15, 9, 16), rect(22, 15, 29, 16)]
    draw(img, Part(ring(5, 5, 22, 3), RED), *[Part(t, LIGHT) for t in ticks], Part(rect(15, 15, 16, 16), RED))
    return img


def curve():
    img = canvas()
    draw(img, Part(rect(3, 4, 28, 28), (FILM_INSIDE, FILM)))
    for g in (10, 16, 22):
        put(img, rect(4, g, 27, g) | rect(g, 5, g, 27), TICK)
    stroke, last = set(), None
    for x in range(5, 27):
        t = (x - 5) / 21
        y = round(25 - 18 * t * t * (3 - 2 * t))
        lo, hi = (y, y) if last is None else (min(y, last), max(y, last))
        stroke |= {(x, yy) for yy in range(lo, hi + 2)}
        last = y
    fill(img, stroke, CYAN)
    draw(img, Part(diamond(5, 25, 2), (WHITE, WHITE)), Part(diamond(26, 7, 2), (WHITE, WHITE)))
    return img


def photon_icon(name):
    """One of Photon's 24-pixel GUI icons, out of the Photon jar at the version gradle.properties names (Gradle's
    cache, then Maven local)."""
    with open("gradle.properties", encoding="utf-8") as f:
        version = next(line.split("=", 1)[1].strip() for line in f if line.startswith("photon_version="))
    home = os.path.expanduser("~")
    jars = glob.glob(os.path.join(home, ".gradle", "caches", "modules-2", "files-2.1", "com.lowdragmc.photon",
                                  "photon-neoforge-*", version, "*", "photon-neoforge-*-" + version + "*.jar"))
    jars += glob.glob(os.path.join(home, ".m2", "repository", "com", "lowdragmc", "photon", "photon-neoforge-*",
                                   version, "photon-neoforge-*-" + version + "*.jar"))
    jars = [jar for jar in jars if not jar.endswith("-sources.jar")]
    if not jars:
        raise SystemExit("no Photon " + version + " jar; run a Gradle build first")
    with zipfile.ZipFile(jars[0]) as jar:
        return Image.open(io.BytesIO(jar.read("assets/photon/textures/gui/icon/" + name + ".png"))).convert("RGBA")


def shader_graph():
    # Photon's, so a shader graph looks the same in both editors; centred at its own size, which scaled to 32
    # would lose whole rows
    img = canvas()
    art = photon_icon("shadergraph")
    img.alpha_composite(art, ((S - art.width) // 2, (S - art.height) // 2))
    return img


ICONS = {
    "prefab": prefab,
    "scene": scene,
    "source_model": source_model,
    "ik_rig": ik_rig,
    "ik_retargeter": ik_retargeter,
    "physics_asset": physics_asset,
    "chain_preset": chain_preset,
    "physical_material": physical_material,
    "cloth": cloth,
    "montage": montage,
    "sequence": sequence,
    "move_graph": move_graph,
    "ability": ability,
    "ability_set": ability_set,
    "attribute_set": attribute_set,
    "gameplay_effect": gameplay_effect,
    "calculation": calculation,
    "gameplay_cue": gameplay_cue,
    "tag_table": tag_table,
    "collision_settings": collision_settings,
    "team_settings": team_settings,
    "sense": sense,
    "state_tree": state_tree,
    "state_tree_node": state_tree_node,
    "combo_graph": combo_graph,
    "control_rig": control_rig,
    "input_action": input_action,
    "input_context": input_context,
    "anim_layer_interface": anim_layer_interface,
    "targeting_preset": targeting_preset,
    "curve": curve,
    "shader_graph": shader_graph,
}


# ------------------------------------------------------------------------------------------- the component icons

def c_character_movement():
    img = canvas()
    arrow = rect(13, 8, 18, 15) | {(x, 2 + i) for i in range(6) for x in range(15 - i, 17 + i)}
    draw(img, Part(set().union(*(turned(arrow, q) for q in range(4))), GREEN))
    return img


def c_body_shape():
    img = canvas()
    figure = disc(12, 6, 8) | rbox(12, 15, 19, 22, 1) | rbox(12, 23, 14, 27, 1) | rbox(17, 23, 19, 27, 1)
    draw(img, Part(figure, GRAY), Part(rbox(7, 1, 24, 30, 8) - rbox(9, 3, 22, 28, 6), CYAN))
    return img


def c_collider():
    img = canvas()
    volume(img, iso_box(5, 11, 4, 12), 15)
    return img


def c_radial_force():
    img = canvas()
    arrow = rect(14, 6, 17, 10) | {(x, 2 + i) for i in range(4) for x in range(15 - i, 17 + i)}
    draw(img, Part(set().union(*(turned(arrow, q) for q in range(4))), YELLOW))
    for q in range(4):
        put(img, turned(rect(22, 8, 23, 9) | rect(25, 5, 26, 6), q), YELLOW[1])
    draw(img, Part(disc(11, 11, 10), ORANGE))
    return img


def c_player_input():
    img = canvas()
    draw(img, Part(rbox(2, 9, 29, 21, 5) | disc(2, 13, 11) | disc(19, 13, 11), STEEL))
    put(img, rect(5, 14, 10, 15) | rect(7, 12, 8, 17), DARK[0])
    for (x, y), colors in (((21, 10), GREEN), ((21, 16), RED), ((18, 13), BLUE), ((24, 13), YELLOW)):
        fill(img, dot3(x, y), colors)
    put(img, rect(13, 13, 14, 13) | rect(17, 13, 18, 13), LIGHT[0])
    return img


def c_controller():
    img = canvas()
    draw(img, Part(rbox(4, 22, 27, 29, 2), DARK), Part(rect(14, 9, 17, 23), LIGHT), Part(disc(10, 1, 12), RED))
    fill(img, rbox(21, 24, 24, 26, 1), ORANGE)
    put(img, rect(13, 4, 14, 5), WHITE)
    return img


def c_ai_controller():
    img = canvas()
    draw(img, Part(rect(2, 14, 4, 21) | rect(27, 14, 29, 21), STEEL), Part(rect(15, 4, 16, 8), STEEL),
         Part(rbox(5, 8, 26, 28, 3), GRAY), Part(disc(13, 0, 6), RED))
    for x0 in (8, 18):
        put(img, rect(x0, 13, x0 + 5, 18), INK)
        fill(img, rect(x0 + 1, 14, x0 + 4, 17), CYAN)
    put(img, rect(10, 22, 21, 25), INK)
    for x in (12, 15, 18):
        put(img, rect(x, 23, x, 24), LIGHT[0])
    return img


def c_path_following():
    img = canvas()
    put(img, dotted([(5, 27), (5, 21), (11, 15), (19, 15), (23, 13)]), LINE)
    draw(img, Part(disc(2, 25, 6), GREEN), Part(rect(23, 2, 23, 16), LIGHT), Part(rect(24, 3, 29, 7), RED))
    return img


def c_nav_mover():
    img = canvas()
    put(img, dotted([(2, 26), (9, 26), (15, 20)]), LINE)
    draw(img, Part(rect(14, 16, 21, 21) | {(21 + c, y) for c in range(7) for y in range(12 + c, 26 - c)}, GREEN))
    return img


def c_nav_invoker():
    img = canvas()
    put(img, disc(2, 2, 28), VOLUME + (60,))
    put(img, ring(2, 2, 28, 1), GREEN[1])
    tip = {(x, y) for y in range(18, 24) for x in range(16 - (6 - (y - 18)), 16 + (6 - (y - 18)))}
    draw(img, Part(disc(10, 6, 12) | tip, RED))
    put(img, disc(14, 10, 4), WHITE)
    return img


def c_nav_link():
    img = canvas()
    draw(img, Part(rect(2, 21, 9, 29), GRAY), Part(rect(22, 14, 29, 29), GRAY))
    for i in range(1, 6):
        t = i / 6
        x, y = round(6 + 19 * t), round(18 * (1 - t) + 11 * t - 16 * t * (1 - t))
        put(img, rect(x, y, x + 1, y + 1), LINE)
    draw(img, Part(disc(4, 17, 4), GREEN), Part(disc(24, 10, 4), GREEN))
    return img


def c_nav_modifier():
    img = canvas()
    patch = {(1, 1), (2, 1), (1, 2), (2, 2)}
    draw(img, *[node(3 + i * 7, 3 + j * 7, 8 + i * 7, 8 + j * 7, ORANGE if (i, j) in patch else GREEN)
                for i in range(4) for j in range(4)])
    return img


def c_stimuli_source():
    img = canvas()
    for d, color in ((16, CYAN[1]), (24, CYAN[0]), (32, CYAN[0])):
        o = 16 - d // 2
        put(img, {(x, y) for x, y in ring(o, o, d, 2) if abs(x - 15.5) > abs(y - 15.5) * 1.2}, color)
    draw(img, Part(disc(11, 11, 10), ORANGE))
    return img


def c_ability_system():
    img = canvas()
    draw(img, Part(disc(3, 3, 26), PURPLE))
    put(img, ring(6, 6, 20, 1), PURPLE[1])
    draw(img, Part(bolt(11, 9, BOLT_SMALL), YELLOW))
    return img


def c_boss_bar():
    img = canvas()
    crown = {(8 + x, 3 + y) for x in range(15) for y in range(9) if y >= min(abs(x), abs(x - 7), abs(x - 14))}
    draw(img, Part(crown, YELLOW))
    put(img, {(11, 9), (19, 9)}, RED[0])
    put(img, rect(15, 8, 15, 9), BLUE[1])
    draw(img, Part(rect(2, 17, 29, 23), DARK))
    fill(img, rect(2, 17, 21, 23), PINK)
    for x in range(7, 29, 5):
        put(img, rect(x, 22, x, 23), darken(PINK[0]))
    return img


def c_hud():
    """A screen with what a HUD lays over the game: a health bar, a crosshair, a minimap in the corner."""
    img = canvas()
    draw(img, Part(rect(2, 5, 29, 25), DARK))
    fill(img, rect(5, 21, 14, 22), RED)
    fill(img, rect(17, 21, 23, 22), CYAN)
    # four arms round a gap, so it reads as a crosshair rather than a plus
    put(img, rect(15, 9, 16, 11) | rect(15, 16, 16, 18) | rect(10, 13, 12, 14) | rect(19, 13, 21, 14), WHITE)
    draw(img, Part(rect(23, 8, 27, 12), GREEN))
    return img


def c_world_reticle():
    img = canvas()
    draw(img, Part(ellipse(16, 23.5, 14, 6.5) - ellipse(16, 23.5, 10, 3.5), CYAN))
    draw(img, Part(down_arrow(10, 2, 6, 7, 6), YELLOW))
    return img


def c_line_trace():
    img = canvas()
    draw(img, Part(rect(24, 3, 28, 28), GRAY))
    for y in (9, 16, 23):
        put(img, rect(25, y, 28, y), darken(GRAY[0]))
    put(img, set().union(*(rect(x, 15, x + 1, 16) for x in range(10, 21, 3))), RED[1])
    draw(img, Part(disc(2, 12, 8), CYAN), Part(sparkle(23, 15, SPARKLE_SMALL), YELLOW))
    return img


def c_ground_trace():
    img = canvas()
    draw(img, Part(rect(2, 25, 29, 29), GRAY))
    put(img, set().union(*(rect(15, y, 16, y + 1) for y in range(11, 21, 3))), RED[1])
    draw(img, Part(disc(12, 1, 8), CYAN), Part(ellipse(16, 24.5, 9, 3.5) - ellipse(16, 24.5, 6, 2), YELLOW, outline=None))
    return img


def c_radius_target():
    img = canvas()
    put(img, ring(2, 2, 28, 1), YELLOW[0])
    draw(img, Part(disc(13, 13, 6), ORANGE), *[Part(disc(x, y, 5), RED) for x, y in ((6, 7), (21, 20), (6, 20))])
    return img


def c_motion_warping():
    img = canvas()
    put(img, dotted([(8, 26), (29, 26)]), (120, 120, 120, 255))
    shaft = line(6, 25, 12, 25, 3) | line(12, 25, 20, 17, 3)
    head = line(22, 15, 16, 15, 3) | line(22, 15, 22, 21, 3)
    draw(img, Part(ring(21, 2, 9, 2), RED), Part(shaft | head, GREEN), Part(disc(2, 22, 6), BLUE))
    return img


def c_physical_animation():
    img = canvas()
    put(img, rect(8, 5, 8, 16) | rect(16, 5, 16, 7) | rect(23, 5, 23, 16), LINE)
    draw(img, Part(rect(6, 2, 25, 4) | rect(14, 1, 17, 5), CORK),
         Part(disc(12, 8, 8), AMBER), Part(rbox(12, 17, 19, 24, 1), AMBER),
         Part(rbox(6, 17, 9, 23, 1), AMBER), Part(rbox(22, 17, 25, 23, 1), AMBER),
         Part(rbox(12, 26, 14, 30, 1), AMBER), Part(rbox(17, 26, 19, 30, 1), AMBER))
    return img


def c_spring_arm():
    img = canvas()
    draw(img, Part(line(6, 25, 18, 13, 3), STEEL), Part(disc(2, 22, 8), GRAY),
         Part(rbox(16, 5, 29, 14, 2), DARK), Part(rect(20, 3, 24, 4), DARK))
    fill(img, disc(17, 6, 7), CYAN)
    put(img, disc(19, 8, 3), INK)
    return img


def c_rigid_body():
    img = canvas()
    # a crate falling: its sides each crossed by a plank's seam along the top edge
    top, left, right = iso_box(7, 9, 11, 9)
    draw(img, Part(top | left | right, CORK))
    fill(img, top, WOOD_TOP)
    fill(img, left, CORK)
    fill(img, right, WOOD_DARK)
    seam = set()
    for face in (left, right):
        for x in {x for x, _ in face}:
            seam.add((x, min(y for fx, y in face if fx == x) + 4))
    put(img, seam, darken(WOOD_DARK[0]))
    put(img, rect(10, 3, 10, 7) | rect(16, 1, 16, 7) | rect(22, 3, 22, 7), LINE)
    return img


def c_physics_constraint():
    img = canvas()
    # two bodies joined, the joint's pin between them
    draw(img, Part(line(9, 22, 22, 9, 3), STEEL),
         Part(rbox(2, 19, 11, 28, 2), GRAY), Part(rbox(20, 3, 29, 12, 2), GRAY),
         Part(disc(11, 11, 10), YELLOW))
    put(img, rect(15, 15, 16, 16), WHITE)
    return img


def c_temporary_mover():
    img = canvas()
    # the mover's arrows, lent for a while: a clock over them
    arrow = rect(13, 8, 18, 15) | {(x, 2 + i) for i in range(6) for x in range(15 - i, 17 + i)}
    draw(img, Part(set().union(*(turned(arrow, q) for q in range(4))), AMBER))
    draw(img, Part(disc(17, 17, 13), LIGHT))
    put(img, rect(23, 19, 23, 23) | rect(24, 23, 26, 23), INK)
    return img


def c_world_ui():
    img = canvas()
    # a panel standing in the world on a post
    put(img, ellipse(16, 28.5, 8, 2.5), SHADOW)
    draw(img, Part(rect(15, 21, 16, 28), STEEL), Part(rect(3, 3, 28, 20), DARK))
    fill(img, rect(3, 3, 28, 6), BLUE)
    put(img, rect(6, 10, 18, 11) | rect(6, 14, 14, 15), LIGHT[0])
    fill(img, rbox(19, 13, 25, 17, 1), GREEN)
    return img


def c_ability_grant():
    img = canvas()
    # an ability, and what it is given with
    draw(img, Part(bolt(3, 2, BOLT_BIG), YELLOW), Part(rect(18, 20, 28, 23) | rect(21, 17, 24, 26), GREEN))
    return img


def c_anim_layer_overlay():
    img = canvas()
    # layers stacked, the one laid over the rest on top in the layer interface's blue (green read as a grass block)
    for top, colors in ((15, STEEL), (10, GRAY), (5, BLUE)):
        faces = iso_box(4, 12, top, 1)
        draw(img, Part(faces[0] | faces[1] | faces[2], colors))
        fill(img, faces[1] | faces[2], (darken(colors[0]), darken(colors[0])))
    return img


def c_follow_pose():
    img = canvas()
    # a limb, and another in the same pose a step behind it

    def limb(dx, dy):
        return (line(5 + dx, 17 + dy, 11 + dx, 11 + dy, 2) | line(11 + dx, 11 + dy, 21 + dx, 6 + dy, 2),
                disc(2 + dx, 14 + dy, 6), disc(9 + dx, 9 + dy, 5))

    bones, root, elbow = limb(0, 0)
    draw(img, Part(bones, GRAY), Part(root | elbow, STEEL))
    bones, root, elbow = limb(6, 8)
    draw(img, Part(bones, LIGHT), Part(root, GRAY), Part(elbow, CYAN))
    return img


COMPONENTS = {
    "character_movement": c_character_movement,
    "body_shape": c_body_shape,
    "collider": c_collider,
    "radial_force": c_radial_force,
    "player_input": c_player_input,
    "controller": c_controller,
    "ai_controller": c_ai_controller,
    "path_following": c_path_following,
    "nav_mover": c_nav_mover,
    "nav_invoker": c_nav_invoker,
    "nav_link": c_nav_link,
    "nav_modifier": c_nav_modifier,
    "stimuli_source": c_stimuli_source,
    "ability_system": c_ability_system,
    "boss_bar": c_boss_bar,
    "hud": c_hud,
    "world_reticle": c_world_reticle,
    "line_trace": c_line_trace,
    "ground_trace": c_ground_trace,
    "radius_target": c_radius_target,
    "motion_warping": c_motion_warping,
    "physical_animation": c_physical_animation,
    "spring_arm": c_spring_arm,
    "rigid_body": c_rigid_body,
    "physics_constraint": c_physics_constraint,
    "temporary_mover": c_temporary_mover,
    "world_ui": c_world_ui,
    "ability_grant": c_ability_grant,
    "anim_layer_overlay": c_anim_layer_overlay,
    "follow_pose": c_follow_pose,
}


# ------------------------------------------------------------------------------------------- the rig element icons
# a row of the rig editor's hierarchy: drawn big and plain, since a row is a third of this size

def r_bone():
    img = canvas()
    draw(img, Part(line(10, 21, 21, 10, 5) | disc(3, 19, 10) | disc(19, 3, 10), LIGHT))
    return img


def r_null():
    img = canvas()
    # a locator: three arms, crossing
    draw(img, Part(rect(14, 3, 17, 28) | rect(3, 14, 28, 17) | line(8, 23, 23, 8, 3), CYAN))
    return img


def r_control():
    img = canvas()
    draw(img, Part(ring(3, 3, 26, 5), YELLOW), Part(disc(12, 12, 8), AMBER))
    return img


def r_curve():
    img = canvas()
    stroke, last = set(), None
    for x in range(3, 29):
        t = (x - 3) / 25
        y = round(26 - 21 * t * t * (3 - 2 * t))
        lo, hi = (y, y) if last is None else (min(y, last), max(y, last))
        stroke |= {(x, yy) for yy in range(lo - 1, hi + 3)}
        last = y
    draw(img, Part(stroke, GREEN))
    return img


def r_socket():
    img = canvas()
    draw(img, Part(diamond(16, 16, 12) - diamond(16, 16, 6), PINK), Part(disc(13, 13, 6), LIGHT))
    return img


def r_reference():
    img = canvas()
    draw(img, Part(rbox(4, 4, 27, 27, 5) - rbox(9, 9, 22, 22, 2), PURPLE), Part(rect(14, 14, 17, 17), LIGHT))
    return img


def r_connector():
    img = canvas()
    # a plug and what it goes into
    draw(img, Part(rbox(3, 10, 13, 21, 2), GRAY), Part(rect(14, 12, 17, 14) | rect(14, 17, 17, 19), LIGHT),
         Part(rbox(20, 8, 28, 23, 2) - rect(20, 12, 22, 14) - rect(20, 17, 22, 19), BLUE))
    return img


RIG_ELEMENTS = {
    "bone": r_bone,
    "null": r_null,
    "control": r_control,
    "curve": r_curve,
    "socket": r_socket,
    "reference": r_reference,
    "connector": r_connector,
}


def render(name):
    """An asset icon and its cell version, both with the corner brackets."""
    icon = ICONS[name]()
    framed = icon.copy()
    brackets(framed)
    cell = Image.new("RGBA", (S, S), CELL_BG)
    cell.alpha_composite(icon)
    brackets(cell)
    return framed, cell


def main():
    os.makedirs(OUT, exist_ok=True)
    for name in ICONS:
        framed, cell = render(name)
        framed.save(os.path.join(OUT, name + ".png"))
        cell.save(os.path.join(OUT, name + "_bg.png"))
        print("wrote", name)
    for name, make in COMPONENTS.items():
        make().save(os.path.join(OUT, "component_" + name + ".png"))
        print("wrote component", name)
    for name, make in RIG_ELEMENTS.items():
        make().save(os.path.join(OUT, "rig_" + name + ".png"))
        print("wrote rig element", name)


if __name__ == "__main__":
    main()
