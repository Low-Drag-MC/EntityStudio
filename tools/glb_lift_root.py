"""Lift a joint's translation keys in a .glb, in place, for the clips whose mean height is below a threshold.

The exporter's mistake this fixes: some actions were authored with the root joint several blocks
under the floor (hf_man.glb: 26 clips, Root ~5 blocks down). The importer keeps a clip's vertical
motion in the pose on purpose, so the fix belongs in the file, not downstream.

Only the BIN chunk's float values change; the JSON chunk is untouched, so the file keeps its size
and every other accessor its bytes. Refuses to run when the accessor carries min/max bounds
(which would need the JSON rewritten) or is shared with a joint outside the set named.

    python tools/glb_lift_root.py <file.glb> --joint Root --below -2 --lift 5.0 [--dry-run]

⚠️ The root is not the only joint an action like that sinks: the rig's IK helpers (hf_man:
Leg_ik_L/R, IK_tool_L/R, bei_L/R, Tool_s_L/R, tuoshou_L/R) sit beside the root under the armature,
not under it, so lifting Root alone leaves them five blocks down — unseen by the skinned mesh,
seen by every skeletal control that reads them (foot placement reads Leg_ik_*). Lift the whole
top level together; a comma-separated set does that in one pass, and an accessor two of them
share (Tool_s_L/tuoshou_L in LT45) is then allowed:

    python tools/glb_lift_root.py hf_man.glb --joint Leg_ik_L,Leg_ik_R,IK_tool_L,IK_tool_R,bei_L,bei_R,Tool_s_L,Tool_s_R,tuoshou_L,tuoshou_R
"""
import argparse
import json
import shutil
import struct
import sys


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("glb")
    ap.add_argument("--joint", default="Root",
                    help="the joint, or a comma-separated set — an accessor shared between joints of the set is fine")
    ap.add_argument("--below", type=float, default=-2.0, help="patch clips whose mean Y of the joint is below this")
    ap.add_argument("--lift", type=float, default=5.0)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    data = bytearray(open(args.glb, "rb").read())
    magic, version, length = struct.unpack_from("<III", data, 0)
    if magic != 0x46546C67 or length != len(data):
        sys.exit("not a glb, or truncated")
    json_len, json_type = struct.unpack_from("<II", data, 12)
    if json_type != 0x4E4F534A:
        sys.exit("first chunk is not JSON")
    gltf = json.loads(bytes(data[20:20 + json_len]))
    bin_off = 20 + json_len
    bin_len, bin_type = struct.unpack_from("<II", data, bin_off)
    if bin_type != 0x004E4942:
        sys.exit("second chunk is not BIN")
    bin_start = bin_off + 8

    nodes = gltf["nodes"]
    joint_set = set()
    for name in args.joint.split(","):
        found = [i for i, n in enumerate(nodes) if n.get("name") == name]
        if len(found) != 1:
            sys.exit(f"expected one node called {name}, found {len(found)}")
        joint_set.add(found[0])
    accessors = gltf["accessors"]
    views = gltf["bufferViews"]

    # every accessor that feeds the joint's translation, and who else uses it
    users = {}
    for anim in gltf.get("animations", []):
        for ch in anim["channels"]:
            s = anim["samplers"][ch["sampler"]]
            users.setdefault(s["output"], set()).add((anim.get("name"), ch["target"]["node"], ch["target"]["path"]))

    patched = []
    for acc_index, who in users.items():
        if not any(n in joint_set and p == "translation" for (_, n, p) in who):
            continue
        if any(not (n in joint_set and p == "translation") for (_, n, p) in who):
            sys.exit(f"accessor {acc_index} is shared with another target: {who}")
        acc = accessors[acc_index]
        if acc["componentType"] != 5126 or acc["type"] != "VEC3":
            sys.exit(f"accessor {acc_index} is not float VEC3")
        if "min" in acc or "max" in acc:
            sys.exit(f"accessor {acc_index} carries min/max; the JSON would have to be rewritten")
        view = views[acc["bufferView"]]
        base = bin_start + view.get("byteOffset", 0) + acc.get("byteOffset", 0)
        stride = view.get("byteStride", 12)
        ys = [struct.unpack_from("<f", data, base + i * stride + 4)[0] for i in range(acc["count"])]
        mean = sum(ys) / len(ys)
        if mean >= args.below:
            continue
        names = sorted({name for (name, _, _) in who})
        patched.append((names, acc_index, acc["count"], round(mean, 3), round(mean + args.lift, 3)))
        if not args.dry_run:
            for i in range(acc["count"]):
                at = base + i * stride + 4
                struct.pack_into("<f", data, at, struct.unpack_from("<f", data, at)[0] + args.lift)

    for names, acc_index, count, before, after in patched:
        print(f"{'would lift' if args.dry_run else 'lifted'} {names}: accessor {acc_index}, {count} keys, mean Y {before} -> {after}")
    print(f"{len(patched)} accessor(s) {'to patch' if args.dry_run else 'patched'}")
    if args.dry_run or not patched:
        return
    backup = args.glb + ".bak"
    if not __import__("os").path.exists(backup):
        shutil.copyfile(args.glb, backup)
        print(f"original kept as {backup}")
    open(args.glb, "wb").write(data)


if __name__ == "__main__":
    main()
