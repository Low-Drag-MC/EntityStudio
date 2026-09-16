"""Measure how fast a clip's feet walk the ground, straight out of a .glb. Read-only.

Stride Warping needs one number per locomotion clip: the speed the animation itself depicts, so
the graph can divide the body's real speed by it and ask for that much more stride. Playing a clip
at rate R depicts R times this.

The measurement is the backward plateau: while a foot is planted it travels backwards under the
body at exactly the ground speed, and while it swings it travels forwards, faster. So the foot's
velocity along the travel axis is sampled over the whole clip and the median of its negative half
is taken — the median rather than the extreme, because the first and last frames of a plant are a
ramp and the extreme would read the swing's overshoot.

⚠️ It reads the IK marker joints (hf_man: Leg_ik_L/R), which sit beside the root under the
armature rather than under it, so their translation keys already are the foot's path in model
space — no forward kinematics needed. On a rig without such markers this says nothing.

    python tools/glb_stride.py <file.glb> --clip 收刀走路 --joint Leg_ik_L,Leg_ik_R [--axis z]
"""
import argparse
import json
import statistics
import struct
import sys


def read_glb(path):
    data = open(path, "rb").read()
    magic, version, length = struct.unpack_from("<III", data, 0)
    if magic != 0x46546C67 or length != len(data):
        sys.exit("not a glb, or truncated")
    json_len, json_type = struct.unpack_from("<II", data, 12)
    if json_type != 0x4E4F534A:
        sys.exit("first chunk is not JSON")
    gltf = json.loads(data[20:20 + json_len])
    bin_off = 20 + json_len
    bin_len, bin_type = struct.unpack_from("<II", data, bin_off)
    if bin_type != 0x004E4942:
        sys.exit("second chunk is not BIN")
    return gltf, data, bin_off + 8


def floats(gltf, data, bin_start, acc_index, components):
    acc = gltf["accessors"][acc_index]
    view = gltf["bufferViews"][acc["bufferView"]]
    base = bin_start + view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    stride = view.get("byteStride", 4 * components)
    out = []
    for i in range(acc["count"]):
        at = base + i * stride
        out.append(struct.unpack_from("<" + "f" * components, data, at))
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("glb")
    ap.add_argument("--clip", required=True, help="the animation's name in the file")
    ap.add_argument("--joint", default="Leg_ik_L,Leg_ik_R")
    ap.add_argument("--axis", default="z", choices=["x", "y", "z"], help="the axis the body travels along")
    args = ap.parse_args()

    gltf, data, bin_start = read_glb(args.glb)
    axis = "xyz".index(args.axis)
    wanted = {}
    for name in args.joint.split(","):
        found = [i for i, n in enumerate(gltf["nodes"]) if n.get("name") == name]
        if len(found) != 1:
            sys.exit(f"expected one node called {name}, found {len(found)}")
        wanted[found[0]] = name

    animations = [a for a in gltf.get("animations", []) if a.get("name") == args.clip]
    if len(animations) != 1:
        sys.exit(f"expected one animation called {args.clip}, found {len(animations)}")
    animation = animations[0]

    speeds = []
    for channel in animation["channels"]:
        target = channel["target"]
        if target["path"] != "translation" or target["node"] not in wanted:
            continue
        sampler = animation["samplers"][channel["sampler"]]
        times = [t[0] for t in floats(gltf, data, bin_start, sampler["input"], 1)]
        values = floats(gltf, data, bin_start, sampler["output"], 3)
        backwards = []
        for i in range(1, len(times)):
            dt = times[i] - times[i - 1]
            if dt <= 0:
                continue
            velocity = (values[i][axis] - values[i - 1][axis]) / dt
            if velocity < 0:
                backwards.append(-velocity)
        name = wanted[target["node"]]
        if not backwards:
            print(f"{name}: never travels backwards along {args.axis}")
            continue
        plateau = statistics.median(backwards)
        speeds.append(plateau)
        print(f"{name}: {len(times)} keys over {times[-1] - times[0]:.3f}s, "
              f"backward median {plateau:.3f}, peak {max(backwards):.3f} units/s")
    if speeds:
        print(f"\nstride speed of '{args.clip}' at play rate 1: {statistics.mean(speeds):.3f} units per second")


if __name__ == "__main__":
    main()
