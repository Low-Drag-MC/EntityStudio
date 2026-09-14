"""Does any cached mesh carry vertex colours?

Phase 1 of the renderer refactor starts honouring SubMesh.colors() on the GPU path, which the
interleaved format had no room for. That is a fix, but it changes the picture for any mesh that
actually has them — so this answers whether it changes the picture for OURS.

Reads the raw NBT bytes and looks for the "color" key MeshCodec writes; no NBT parser needed,
because a false positive here only means "look closer" and a false negative is impossible.
"""
import gzip
import pathlib
import sys

root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "runs/client/ldlib2")
found = 0
checked = 0
for path in sorted(root.rglob("*.es_mesh.nbt")):
    try:
        data = gzip.open(path, "rb").read()
    except OSError:
        data = path.read_bytes()
    checked += 1
    if b"color" in data:
        found += 1
        print(f"HAS COLOUR  {len(data):>9}  {path}")
    else:
        print(f"no colour   {len(data):>9}  {path}")
print(f"\n{found} of {checked} cached meshes carry vertex colours")
