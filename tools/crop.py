"""Crop a region out of an autotest screenshot so UI detail can actually be inspected.

The screenshots are 3840x2054; anything viewed whole gets downscaled ~2x and fine detail
(node borders, insets, 1px outlines) becomes unjudgeable. Usage:

    python tools/crop.py <png> <x> <y> <w> <h> [out.png] [scale]

Coordinates are in the screenshot's own pixel space.
"""
import sys
from PIL import Image

def main():
    if len(sys.argv) < 6:
        print(__doc__)
        return 1
    src = sys.argv[1]
    x, y, w, h = (int(v) for v in sys.argv[2:6])
    out = sys.argv[6] if len(sys.argv) > 6 else "crop.png"
    scale = float(sys.argv[7]) if len(sys.argv) > 7 else 1.0
    image = Image.open(src).crop((x, y, x + w, y + h))
    if scale != 1.0:
        image = image.resize((int(image.width * scale), int(image.height * scale)), Image.NEAREST)
    image.save(out)
    print(f"{out} {image.width}x{image.height}")
    return 0

if __name__ == "__main__":
    sys.exit(main())
