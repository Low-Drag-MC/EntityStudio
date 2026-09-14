#!/usr/bin/env python3
"""Drop animations from a .glb, and rename the ones that are kept.

Why this exists: a Blender file that has been exported more than once carries every
take twice -- once per NLA arrangement -- under two naming schemes, and glTF has no
notion of "this action supersedes that one".  withered.glb is such a file: 73
animations of which 43 are the current set (named ``wither_queen|wither_queen_X``)
and 30 are an older, shorter export of the same actions (named ``wither_queen_X``,
one frame short, with the tendril simulation baked from a different run).  Importing
both would put 73 clips in the library, 30 of them subtly wrong, under names nobody
can tell apart at a glance.

Deleting animations is not a matter of dropping entries from ``animations``: their
samplers own accessors, which own bufferViews, which own most of the BIN chunk.  So
this rebuilds the buffer from whatever is still referenced -- which is also why it
halves the file.

⚠️ The original is kept as ``<file>.bak`` (the same convention ``glb_lift_root.py``
uses), because "which takes are redundant" is a judgement about the file and the
evidence for it lives outside this script.

    python tools/glb_strip_anims.py path/to.glb --keep-prefix "wither_queen|" \
        --rename-strip "wither_queen|wither_queen_"
    python tools/glb_strip_anims.py path/to.glb --keep-prefix "x" --dry-run
"""

import argparse
import json
import os
import shutil
import struct
import sys

GLTF_MAGIC = 0x46546C67
CHUNK_JSON = 0x4E4F534A
CHUNK_BIN = 0x004E4942


def read_glb(path):
    with open(path, "rb") as handle:
        data = handle.read()
    magic, version, length = struct.unpack_from("<III", data, 0)
    if magic != GLTF_MAGIC:
        raise SystemExit("%s is not a .glb (magic %#x)" % (path, magic))
    if version != 2:
        raise SystemExit("%s is glTF %d; this tool only knows version 2" % (path, version))
    gltf = None
    binary = b""
    offset = 12
    while offset < length:
        chunk_length, chunk_type = struct.unpack_from("<II", data, offset)
        offset += 8
        if chunk_type == CHUNK_JSON:
            gltf = json.loads(data[offset:offset + chunk_length].decode("utf-8"))
        elif chunk_type == CHUNK_BIN:
            binary = data[offset:offset + chunk_length]
        offset += chunk_length
    if gltf is None:
        raise SystemExit("%s has no JSON chunk" % path)
    return gltf, binary


def write_glb(path, gltf, binary):
    """⚠️ Both chunks are padded to four bytes, and with different bytes: the spec
    asks for trailing spaces on the JSON chunk and zeros on the binary one."""
    text = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    text += b" " * (-len(text) % 4)
    binary += b"\0" * (-len(binary) % 4)
    total = 12 + 8 + len(text) + (8 + len(binary) if binary else 0)
    out = bytearray()
    out += struct.pack("<III", GLTF_MAGIC, 2, total)
    out += struct.pack("<II", len(text), CHUNK_JSON) + text
    if binary:
        out += struct.pack("<II", len(binary), CHUNK_BIN) + binary
    with open(path, "wb") as handle:
        handle.write(out)


def collect_referenced_accessors(gltf, animations):
    """Every accessor the kept file still needs, by index.

    Animation samplers are the interesting half; the rest is everything that is not
    an animation at all and is therefore kept wholesale -- the mesh's attributes and
    indices, its morph targets, and the skin's inverse bind matrices.
    """
    used = set()
    for mesh in gltf.get("meshes", []):
        for primitive in mesh.get("primitives", []):
            used.update(primitive.get("attributes", {}).values())
            if "indices" in primitive:
                used.add(primitive["indices"])
            for target in primitive.get("targets", []):
                used.update(target.values())
    for skin in gltf.get("skins", []):
        if "inverseBindMatrices" in skin:
            used.add(skin["inverseBindMatrices"])
    for animation in animations:
        for sampler in animation.get("samplers", []):
            used.add(sampler["input"])
            used.add(sampler["output"])
    return used


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("glb")
    parser.add_argument("--keep-prefix", action="append", default=[],
                        help="keep animations whose name starts with this; repeatable. "
                             "With none given every animation is kept and only renaming happens.")
    parser.add_argument("--drop-prefix", action="append", default=[],
                        help="drop animations whose name starts with this; repeatable. "
                             "Applied after --keep-prefix.")
    parser.add_argument("--rename-strip", default=None,
                        help="remove this leading text from every kept animation's name")
    parser.add_argument("--dry-run", action="store_true",
                        help="say what would happen and write nothing")
    args = parser.parse_args(argv)

    gltf, binary = read_glb(args.glb)
    animations = gltf.get("animations", [])
    if not animations:
        raise SystemExit("%s has no animations" % args.glb)

    kept = []
    dropped = []
    for animation in animations:
        name = animation.get("name", "")
        keep = not args.keep_prefix or any(name.startswith(p) for p in args.keep_prefix)
        if keep and any(name.startswith(p) for p in args.drop_prefix):
            keep = False
        (kept if keep else dropped).append(animation)

    if not kept:
        raise SystemExit("every animation would be dropped; refusing")

    # ⚠️ Renaming before the collision check, not after: two takes that differ only by
    # the prefix being stripped would silently become one name, and a clip library
    # with two entries called "walk" is the problem this tool is meant to remove.
    renamed = {}
    for animation in kept:
        name = animation.get("name", "")
        if args.rename_strip and name.startswith(args.rename_strip):
            new = name[len(args.rename_strip):]
            if not new:
                raise SystemExit("stripping %r leaves %r with an empty name"
                                 % (args.rename_strip, name))
            renamed.setdefault(new, []).append(name)
            animation["name"] = new
        else:
            renamed.setdefault(name, []).append(name)
    clashes = {new: old for new, old in renamed.items() if len(old) > 1}
    if clashes:
        raise SystemExit("renaming would collide: %s" % clashes)

    print("keeping %d animation(s), dropping %d" % (len(kept), len(dropped)))
    for animation in kept:
        print("  keep  %s" % animation["name"])
    for animation in dropped:
        print("  drop  %s" % animation.get("name", "<unnamed>"))

    used_accessors = collect_referenced_accessors(gltf, kept)
    accessors = gltf.get("accessors", [])
    views = gltf.get("bufferViews", [])

    used_views = set()
    for index in used_accessors:
        view = accessors[index].get("bufferView")
        if view is not None:
            used_views.add(view)
    for image in gltf.get("images", []):
        if "bufferView" in image:
            used_views.add(image["bufferView"])

    # rebuild the binary chunk out of the views that survived, four-byte aligned
    view_map = {}
    new_views = []
    blob = bytearray()
    for index in sorted(used_views):
        view = views[index]
        start = view.get("byteOffset", 0)
        chunk = binary[start:start + view["byteLength"]]
        blob += b"\0" * (-len(blob) % 4)
        rebuilt = {"buffer": 0, "byteOffset": len(blob), "byteLength": view["byteLength"]}
        # ⚠️ Carried over verbatim, because an accessor's own byteOffset is relative to
        # the view and its stride is how it walks it: change either and every vertex
        # after the first reads from the wrong place.
        for key in ("byteStride", "target", "name"):
            if key in view:
                rebuilt[key] = view[key]
        view_map[index] = len(new_views)
        new_views.append(rebuilt)
        blob += chunk

    accessor_map = {}
    new_accessors = []
    for index in sorted(used_accessors):
        accessor = dict(accessors[index])
        if "bufferView" in accessor:
            accessor["bufferView"] = view_map[accessor["bufferView"]]
        if "sparse" in accessor:
            raise SystemExit("accessor %d is sparse; this tool does not rewrite those" % index)
        accessor_map[index] = len(new_accessors)
        new_accessors.append(accessor)

    def remap_accessor(index):
        return accessor_map[index]

    for mesh in gltf.get("meshes", []):
        for primitive in mesh.get("primitives", []):
            primitive["attributes"] = {k: remap_accessor(v)
                                       for k, v in primitive.get("attributes", {}).items()}
            if "indices" in primitive:
                primitive["indices"] = remap_accessor(primitive["indices"])
            if "targets" in primitive:
                primitive["targets"] = [{k: remap_accessor(v) for k, v in target.items()}
                                        for target in primitive["targets"]]
    for skin in gltf.get("skins", []):
        if "inverseBindMatrices" in skin:
            skin["inverseBindMatrices"] = remap_accessor(skin["inverseBindMatrices"])
    for image in gltf.get("images", []):
        if "bufferView" in image:
            image["bufferView"] = view_map[image["bufferView"]]
    for animation in kept:
        for sampler in animation.get("samplers", []):
            sampler["input"] = remap_accessor(sampler["input"])
            sampler["output"] = remap_accessor(sampler["output"])

    gltf["animations"] = kept
    gltf["accessors"] = new_accessors
    gltf["bufferViews"] = new_views
    gltf["buffers"] = [{"byteLength": len(blob)}]

    before = os.path.getsize(args.glb)
    print("accessors %d -> %d, bufferViews %d -> %d, BIN %.1f MB -> %.1f MB"
          % (len(accessors), len(new_accessors), len(views), len(new_views),
             len(binary) / 1e6, len(blob) / 1e6))
    if args.dry_run:
        print("dry run: %s left alone" % args.glb)
        return 0

    backup = args.glb + ".bak"
    if not os.path.exists(backup):
        shutil.copy2(args.glb, backup)
        print("original kept as %s" % backup)
    else:
        print("%s already exists; left as it was" % backup)
    write_glb(args.glb, gltf, bytes(blob))
    print("%s: %.1f MB -> %.1f MB" % (args.glb, before / 1e6, os.path.getsize(args.glb) / 1e6))
    return 0


if __name__ == "__main__":
    sys.exit(main())
