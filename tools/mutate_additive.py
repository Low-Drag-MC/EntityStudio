"""Mutation check for the additive and morph target work (docs 30 and 31).

Applies one deliberate defect at a time, runs the suites that claim to cover it, and reports
whether they noticed. A mutation that SURVIVES is a claim the tests do not actually make.

Run from the repository root:  python tools/mutate_additive.py

What only a real entity can judge — an animation curve reaching a renderer's morph weight through
a live frame — is only reachable from GameTest, and has its own table:

    python tools/mutate_additive.py --gametest

Each GameTest entry is one full runGameTestServer (~30 s).

The runner (launcher, compile-failure guard, the JUnit and GameTest runs, the sweep, ``--only``)
is borrowed from tools/mutate_notify.py, the way every other mutate_*.py in this directory does.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

POSE = "src/main/java/com/lowdragmc/entitystudio/core/skeleton/LocalPose.java"
SAMPLER = "src/main/java/com/lowdragmc/entitystudio/core/clip/AdditiveSampler.java"
APPLY = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/ApplyAdditiveNode.java"
DYNAMIC = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/MakeDynamicAdditiveNode.java"
SLOT = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/SlotNode.java"
BINDING = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/AnimGraphBinding.java"
PLAYER = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/SequencePlayerNode.java"
DEFORMER = "src/main/java/com/lowdragmc/entitystudio/core/mesh/MorphDeformer.java"
RENDERER = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/MeshRendererBase.java"
IMPORTER = "src/main/java/com/lowdragmc/entitystudio/gui/editor/importer/GltfImporter.java"
ABP = "src/main/java/com/lowdragmc/entitystudio/runtime/prefab/AnimationBlueprintComponent.java"
CODEC = "src/main/java/com/lowdragmc/entitystudio/runtime/asset/MeshCodec.java"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    # ---------------------------------------------------------------- the pose arithmetic (doc 30 §3.1)
    #
    # ⚠️ The neutral scale of an additive pose is ZERO. Reset it the ordinary way and every joint's
    # scale doubles the first time anything accumulates onto it.
    (["*PoseAdditiveTest*"],
     "an additive identity has unit scale like the ordinary one",
     POSE,
     "            sx[i] = 0; sy[i] = 0; sz[i] = 0;\n",
     "            sx[i] = 1; sy[i] = 1; sz[i] = 1;\n"),

    # the delta goes on the LEFT: base first, then delta. The other order applies the offset in the
    # parent's frame, and the two agree exactly when either is identity — so in every trivial test
    (["*PoseAdditiveTest*", "*AdditiveGraphTest*"],
     "the delta is composed on the wrong side",
     POSE,
     "        float qw = dqw * bw - dqx * bx - dqy * by - dqz * bz;\n"
     "        float qx = dqw * bx + dqx * bw + dqy * bz - dqz * by;\n"
     "        float qy = dqw * by - dqx * bz + dqy * bw + dqz * bx;\n"
     "        float qz = dqw * bz + dqx * by - dqy * bx + dqz * bw;\n",
     "        float qw = bw * dqw - bx * dqx - by * dqy - bz * dqz;\n"
     "        float qx = bw * dqx + bx * dqw + by * dqz - bz * dqy;\n"
     "        float qy = bw * dqy - bx * dqz + by * dqw + bz * dqx;\n"
     "        float qz = bw * dqz + bx * dqy - by * dqx + bz * dqw;\n"),

    # scale is applied as (1 + delta), because the delta is "how much bigger"
    (["*PoseAdditiveTest*"],
     "an additive scale is added rather than applied as one plus the delta",
     POSE,
     "        sx[i] *= 1f + dsx; sy[i] *= 1f + dsy; sz[i] *= 1f + dsz;\n",
     "        sx[i] += dsx; sy[i] += dsy; sz[i] += dsz;\n"),

    # ⚠️ a partial weight blends the delta down from the additive identity; scaling the quaternion's
    # components instead is a different curve, and half of a 90° delta stops being 45°
    (["*PoseAdditiveTest*"],
     "a partial weight scales the quaternion instead of blending from identity",
     POSE,
     "            dqx *= w; dqy *= w; dqz *= w; dqw = 1f + (dqw - 1f) * w;\n",
     "            dqx *= w; dqy *= w; dqz *= w; dqw *= w;\n"),

    (["*PoseAdditiveTest*", "*AdditiveClipTest*"],
     "the scale delta is a ratio rather than a ratio minus one",
     POSE,
     "        return base == 0f ? 0f : target / base - 1f;\n",
     "        return base == 0f ? 0f : target / base;\n"),

    # ⚠️ mesh-space: parents first going down, children first coming back. Either walk in the wrong
    # order composes a joint against a parent that has already moved
    (["*PoseAdditiveTest*", "*AdditiveGraphTest*"],
     "the mesh rotation walk goes the wrong way round",
     POSE,
     "        for (int i = size - 1; i >= 0; i--) {\n",
     "        for (int i = 0; i < size; i++) {\n"),

    # ---------------------------------------------------------------- the clip's delta (doc 30 §3.2)
    (["*AdditiveClipTest*", "*AdditiveGraphTest*"],
     "an additive clip is sampled as an absolute pose",
     SAMPLER,
     "        dest.convertToAdditive(baseAt(time, cursors));\n",
     ""),

    (["*AdditiveClipTest*"],
     "the base pose of a frame mode is the rig's rather than the frame's",
     SAMPLER,
     "            if (mode.needsFrame()) {\n",
     "            if (false) {\n"),

    # ⚠️ ANIM_SCALED follows the base clip at the same NORMALIZED time, not the same seconds
    (["*AdditiveClipTest*"],
     "a scaled base pose is sampled at the same seconds instead of the same fraction",
     SAMPLER,
     "        baseClip.sample(baseClip.duration() * fraction, baseBinding, base,\n",
     "        baseClip.sample(clip.normalizeTime(time), baseBinding, base,\n"),

    (["*AdditiveClipTest*"],
     "a mesh space additive measures its delta in local space",
     SAMPLER,
     "        if (settings.type().isMeshSpaceRotation()) {\n            dest.toMeshRotation(rig);\n        }\n",
     ""),

    (["*AdditiveGraphTest*"],
     "an additive clip's curve carries its base's value as well as its own",
     SAMPLER,
     "            return own - constantCurveBase[curveIndex];\n",
     "            return own;\n"),

    (["*AdditiveClipTest*", "*CodecRoundTripTest*"],
     "a missing base clip is silently treated as the rig's pose with nothing said",
     SAMPLER,
     "            issue = \"additive clip '\" + clip.name() + \"' wanted base pose \" + mode + \" from '\"\n"
     "                    + settings.baseClipRef() + \"', which is not here — measuring from the bind pose instead\";\n",
     "            issue = \"\";\n"),

    # ---------------------------------------------------------------- the nodes (doc 30 §3.3)
    (["*AdditiveGraphTest*"],
     "Apply Additive ignores its alpha and applies the delta in full",
     APPLY,
     "            out.accumulateAdditive(delta, al);\n        }\n",
     "            out.accumulateAdditive(delta, 1f);\n        }\n"),

    (["*AdditiveGraphTest*", "*AimOffsetGraphTest*"],
     "Apply Mesh Space Additive applies its delta in local space",
     APPLY,
     "        if (meshSpaceRotation) {\n"
     "            out.toMeshRotation(instance.binding().skeleton());\n"
     "            out.accumulateAdditive(delta, al);\n"
     "            out.meshRotationToLocal(instance.binding().skeleton());\n"
     "        } else {\n"
     "            out.accumulateAdditive(delta, al);\n"
     "        }\n",
     "        out.accumulateAdditive(delta, al);\n"),

    (["*AimOffsetGraphTest*"],
     "Make Dynamic Additive hands on the source pose without subtracting the base",
     DYNAMIC,
     "        out.convertToAdditive(basePose);\n",
     ""),

    # ---------------------------------------------------------------- the binding's diagnostics
    (["*AimOffsetGraphTest*"],
     "a clip that is not additive under an additive input is not reported",
     BINDING,
     "            diagnostics.add(\"clip \" + clip.name() + \" feeds an additive input but is not marked additive\"\n"
     "                    + \" — it will be added to the base pose as if it were a delta\");\n"
     "            return;\n",
     "            return;\n"),

    (["*AimOffsetGraphTest*"],
     "a local space additive under a mesh space node is not reported",
     BINDING,
     "        if (type.isMeshSpaceRotation() != wantsMeshSpace) {\n",
     "        if (false) {\n"),

    (["*AimOffsetGraphTest*"],
     "the check walks past a Make Dynamic Additive into the ordinary poses it subtracted",
     APPLY,
     "        if (node instanceof MakeDynamicAdditiveNode) {\n            return;\n        }\n",
     ""),

    # ---------------------------------------------------------------- the additive slot (doc 30 §3.4)
    #
    # ⚠️ an additive montage must not take weight away from the graph's pose
    (["*AdditiveSlotTest*"],
     "an additive montage counts against the source's weight",
     SLOT,
     "            if (state.montage().isValidSlot(slotName)\n"
     "                    && !MontageAdditive.kindOf(state, slotName).isAdditive()) {\n"
     "                total += state.weight();\n"
     "            }\n",
     "            if (state.montage().isValidSlot(slotName)) {\n"
     "                total += state.weight();\n"
     "            }\n"),

    (["*AdditiveSlotTest*"],
     "an additive montage is blended into the slot instead of added on top of it",
     SLOT,
     "            if (w <= RELEVANCY_EPS || !contributes(state)\n"
     "                    || MontageAdditive.kindOf(state, slotName).isAdditive()) {\n",
     "            if (w <= RELEVANCY_EPS || !contributes(state)) {\n"),

    (["*AdditiveSlotTest*"],
     "the additive pass never runs",
     SLOT,
     "        accumulateAdditives(instance, s, montages, out, sample, null, scale);\n",
     ""),

    (["*AdditiveSlotTest*"],
     "an additive montage under a per-bone table lands with its scalar weight",
     SLOT,
     "            if (perJoint != null) {\n"
     "                MontageBoneBlend.fill(perJoint.weights, profileOf(instance, s, state), state);\n"
     "                out.accumulateAdditivePerJoint(sample, perJoint.weights);\n"
     "            } else {\n"
     "                out.accumulateAdditive(sample, state.weight() * scale);\n"
     "            }\n",
     "            out.accumulateAdditive(sample, state.weight() * scale);\n"),

    (["*AdditiveSlotTest*"],
     "the server's graph-less pose leaves the additive montages out",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontagePose.java",
     "        return accumulateAdditives(montages, skeleton, mode, out, sample, cache, null, scale) || any;\n",
     "        return any;\n"),

    (["*AdditiveSlotTest*", "*SlotNodeTest*"],
     "a segment's additive kind is read from the montage's first track instead of the playhead's",
     "src/main/java/com/lowdragmc/entitystudio/core/montage/MontageAdditive.java",
     "        AdditiveType kind = slotIndex < 0 ? null : kindOfTrack(state, slotIndex);\n",
     "        AdditiveType kind = slotIndex < 0 ? null : kindOfTrack(state, 0);\n"),

    # ---------------------------------------------------------------- the sequence player
    (["*AdditiveGraphTest*"],
     "a sequence player samples an additive clip through the ordinary absolute path",
     PLAYER,
     "        if (additive != null) {\n",
     "        if (false) {\n"),

    # ---------------------------------------------------------------- morph targets (doc 31)
    (["*MorphDeformerTest*"],
     "a morph weight is applied in full whatever it says",
     DEFORMER,
     "                positions[out] += deltas[in] * weight;\n"
     "                positions[out + 1] += deltas[in + 1] * weight;\n"
     "                positions[out + 2] += deltas[in + 2] * weight;\n",
     "                positions[out] += deltas[in];\n"
     "                positions[out + 1] += deltas[in + 1];\n"
     "                positions[out + 2] += deltas[in + 2];\n"),

    (["*MorphDeformerTest*"],
     "two shapes on one vertex replace each other instead of adding up",
     DEFORMER,
     "        System.arraycopy(submesh.positions(), 0, positions, 0, floats);\n",
     "        java.util.Arrays.fill(positions, 0, floats, 0f);\n"),

    (["*MorphDeformerTest*"],
     "a moved normal is left unnormalised",
     DEFORMER,
     "                if (touched[v]) {\n                    normalize(normals, v * 3);\n                }\n",
     ""),

    (["*MorphDeformerTest*", "*MorphWeightsTest*"],
     "a weight below the threshold is still applied",
     DEFORMER,
     "            if (Math.abs(weight) <= WEIGHT_EPS) {\n                continue;\n            }\n",
     ""),

    # ⚠️ the array is in the SUBMESH's target order — a renderer that handed back its own insertion
    # order would move an expression onto a different shape on any mesh with more than one
    (["*MorphWeightsTest*"],
     "the weights are not lined up with the submesh's own target order",
     RENDERER,
     "            float weight = morphWeight(submesh.morphTarget(i).name());\n",
     "            float weight = morphWeight(submesh.morphTarget(\n"
     "                    submesh.morphTargetCount() - 1 - i).name());\n"),

    (["*MorphWeightsTest*"],
     "a weight set back to zero is stored rather than removed",
     RENDERER,
     "        Float previous = Math.abs(weight) <= MorphDeformer.WEIGHT_EPS\n"
     "                ? morphWeights.remove(name)\n"
     "                : morphWeights.put(name, weight);\n",
     "        Float previous = morphWeights.put(name, weight);\n"),

    (["*MorphWeightsTest*"],
     "the version does not move when a weight changes, so a buffer is never re-deformed",
     RENDERER,
     "        if (changed) {\n            morphVersion++;\n            markStateDirty();\n        }\n",
     "        if (changed) {\n            markStateDirty();\n        }\n"),

    (["*MorphWeightsTest*"],
     "a curve driven weight loses to the scripted one",
     RENDERER,
     "        Float curve = curveMorphWeights.get(name);\n        if (curve != null) {\n            return curve;\n        }\n",
     ""),

    (["*MorphTargetTest*", "*MorphImportTest*"],
     "a mesh without morph targets writes an empty block for them",
     CODEC,
     "            if (submesh.morphTargetCount() > 0) {\n",
     "            if (true) {\n"),

    # ⚠️⚠️ the delta bake: a displacement goes through the linear part only
    (["*MorphImportTest*"],
     "a morph delta is baked as a point, so every shape carries the node's offset",
     IMPORTER,
     "                matrix.transformDirection(scratch.set(deltas[i], deltas[i + 1], deltas[i + 2]));\n",
     "                matrix.transformPosition(scratch.set(deltas[i], deltas[i + 1], deltas[i + 2]));\n"),

    (["*MorphImportTest*"],
     "the shapes come in dense, keeping every vertex whether it moved or not",
     IMPORTER,
     "                if (Math.abs(deltas[i * 3]) > MORPH_EPS || Math.abs(deltas[i * 3 + 1]) > MORPH_EPS\n"
     "                        || Math.abs(deltas[i * 3 + 2]) > MORPH_EPS) {\n",
     "                if (true) {\n"),

    (["*MorphImportTest*"],
     "the shapes lose their names and come in as morph_0..n",
     IMPORTER,
     "                String name = t < names.size() && !names.get(t).isEmpty() ? names.get(t) : \"morph_\" + t;\n",
     "                String name = \"morph_\" + t;\n"),
]

# What only a live entity can judge: the blueprint handing its curves to the renderers.
GAMETEST_MUTATIONS = [
    ("an animation curve never reaches the renderer's morph weights",
     ABP,
     "        pushMorphCurves();\n",
     ""),

    ("a curve drives every shape rather than the one of its own name",
     ABP,
     "                    int curve = graph.curveIndex(name);\n",
     "                    int curve = 0;\n"),

    # ⚠️ the curve has to be RELEASED when the animation carrying it stops, or a face stays frozen
    # in whatever expression the last clip left it in
    ("a curve that went away leaves its weight standing",
     ABP,
     "                    } else if (renderer.isCurveDriven(name)) {\n"
     "                        // the curve went away with the animation that carried it\n"
     "                        renderer.setCurveMorphWeight(name, 0f);\n"
     "                    }\n",
     "                    }\n"),

    ("Set Morph Weight sets nothing",
     "src/main/java/com/lowdragmc/entitystudio/runtime/script/EsMorphNodes.java",
     "                    renderer.setMorphWeight(name, value == null ? 0f : value);\n",
     ""),
]


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table for p in (suites if isinstance(suites, list) else [suites])})
    fails = _mod.run_tests(every)
    if fails:
        print("ABORTED: the suites do not pass unmutated, so nothing below would mean anything:",
              *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_tests(entry[0]), lambda entry: entry[1:])


def main_gametest(only=None):
    table = _mod.select(GAMETEST_MUTATIONS, only, 0)
    if not table:
        print("no GameTest mutation label contains", repr(only))
        return
    fails = _mod.run_gametests()
    if fails:
        print("ABORTED: GameTest does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: _mod.run_gametests(), lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    else:
        main(only)
