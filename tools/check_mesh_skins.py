"""Which cached meshes carry joint influences, and which are static?

The importer now picks MeshRendererComponent for a mesh with no skin and SkinnedMeshRendererComponent
for one with. This says which of the library's meshes will land on which side, so a test can be
written against a model that really is static rather than one assumed to be.

Reads the raw NBT bytes and looks for the "joints" key MeshCodec writes per submesh.
"""
import gzip
import pathlib
import sys

root = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "runs/client/ldlib2")
static = []
skinned = []
for path in sorted(root.rglob("*.es_mesh.nbt")):
    try:
        data = gzip.open(path, "rb").read()
    except OSError:
        data = path.read_bytes()
    (skinned if b"joints" in data else static).append(path)

print("SKINNED:")
for path in skinned:
    print(f"  {path}")
print("STATIC:")
for path in static:
    print(f"  {path}")
print(f"\n{len(skinned)} skinned, {len(static)} static")
