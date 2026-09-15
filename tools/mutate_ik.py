"""Mutation check for the skeletal controls (doc 36: the base every bone controller shares — the
three alpha recipes, the LOD gate, the bone check, the component-space write-back and its partial
blend — and the nodes on it, starting with Observe Bone).

    python tools/mutate_ik.py             # the JUnit table   (seconds each)
    python tools/mutate_ik.py --gametest  # the GameTest table (one full run each, ~35 s)

Same runner as tools/mutate_notify.py; only the tables are ours.

⚠️ What this does NOT claim to cover, so a green sweep is not read for more than it is:

  * **The alpha pin following the input type.** ``SkeletalControlEditorNode.onDefinePorts`` shows
    ``alpha`` for Float, ``enabled`` for Bool and nothing for Curve. Observe Bone hides its alpha
    (``hasAlpha`` = false), so until a control that has one exists (I1's Modify Bone) no test
    creates those pins from the editor.
  * **The readout and the gizmo.** ``ObserveBoneEditorNode.observedRows`` polls the live preview
    and ``ObserveBoneGizmo`` draws the triad; both are editor-only and only a UI scenario can see
    them (I5).
  * **The rig→world push.** ``AnimationBlueprintComponent.preUpdateAnimDynamics`` hands the
    instance its world matrix every frame; the JUnit sets it by hand. Whether the runtime's matrix
    is the right one is what a World-space control in a scenario would show.
"""
import pathlib
import importlib.util
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/"
IK = "src/main/java/com/lowdragmc/entitystudio/core/ik/"
EDITOR = "src/main/java/com/lowdragmc/entitystudio/gui/editor/"
BASE = CORE + "nodes/SkeletalControlNode.java"
OBSERVE = CORE + "nodes/ObserveBoneNode.java"
MODIFY = CORE + "nodes/ModifyBoneNode.java"
TWO_BONE_NODE = CORE + "nodes/TwoBoneIKNode.java"
LEG_NODE = CORE + "nodes/LegIKNode.java"
CLAMP = CORE + "control/InputScaleBiasClamp.java"
BOOL = CORE + "control/InputAlphaBoolBlend.java"
SPACES = CORE + "control/BoneSpaces.java"
TRANSFORMS = CORE + "control/BoneTransforms.java"
LIMB = CORE + "control/LimbChain.java"
OPTIONS = CORE + "compile/SettingsOptions.java"
COMPILER = CORE + "compile/AnimGraphCompiler.java"
TWO_BONE = IK + "TwoBoneIK.java"
CHAIN = IK + "IKChain.java"
IKMATH = IK + "IkMath.java"
ROWS = EDITOR + "animgraph/nodes/SettingsRows.java"
CONTROL_EDITOR = EDITOR + "animgraph/nodes/SkeletalControlEditorNode.java"
FRONTEND = EDITOR + "animgraph/AnimGraphFrontend.java"
RIG = EDITOR + "animgraph/RigValidation.java"

SUITE = "*SkeletalControlNodeTest*"
SOLVER = "*TwoBoneIKTest*"
CHAIN_SUITE = "*IKChainTest*"
NODES = "*IKNodesTest*"

# (suites, label, path, old, new) — suites is one --tests pattern or a list of them
MUTATIONS = [
    # ---- the base: Unreal's Update_AnyThread, in its order ----
    (SUITE,
     "the LOD gate is never closed",
     BASE,
     "        return alpha.lodThreshold < 0 || instance.lodLevel() <= alpha.lodThreshold;",
     "        return true;"),
    (SUITE,
     "a gated-off control freezes the animation below it",
     BASE,
     "        source.update(instance, weight, dt);\n"
     "        S s = state(instance);\n"
     "        s.deltaSeconds = dt;\n"
     "        s.actualAlpha = 0f;\n"
     "        s.valid = false;\n"
     "        if (!lodEnabled(instance)) {\n"
     "            return;   // ⚠️ not even the pins: Unreal evaluates the exposed inputs inside the gate (:80)\n"
     "        }",
     "        S s = state(instance);\n"
     "        s.deltaSeconds = dt;\n"
     "        s.actualAlpha = 0f;\n"
     "        s.valid = false;\n"
     "        if (!lodEnabled(instance)) {\n"
     "            return;\n"
     "        }\n"
     "        source.update(instance, weight, dt);"),
    (SUITE,
     "a Float alpha skips the clamp table",
     BASE,
     "            case Float -> alpha.alphaScaleBias.applyTo(\n"
     "                    alpha.alphaScaleBiasClamp.applyTo(s.clamp, alphaPin.eval(instance), dt));",
     "            case Float -> alpha.alphaScaleBias.applyTo(alphaPin.eval(instance));"),
    (SUITE,
     "the alpha is not clamped to 0..1 at the end",
     BASE,
     "        s.actualAlpha = clamp01(value);",
     "        s.actualAlpha = value;"),
    (SUITE,
     "a Curve alpha goes through the outer scale/bias too",
     BASE,
     "            case Curve -> alpha.alphaScaleBiasClamp.applyTo(s.clamp, instance.curveValue(s.curveIndex), dt);",
     "            case Curve -> alpha.alphaScaleBias.applyTo(\n"
     "                    alpha.alphaScaleBiasClamp.applyTo(s.clamp, instance.curveValue(s.curveIndex), dt));"),
    (SUITE,
     "the curve name is never interned, so a Curve alpha reads 0",
     BASE,
     "                ? instance.internCurve(alpha.alphaCurveName) : -1;",
     "                ? -1 : -1;"),
    (SUITE,
     "a bone the rig lacks is solved anyway",
     BASE,
     "        if (s.actualAlpha < RELEVANCY_EPS || !s.valid) {",
     "        if (s.actualAlpha < RELEVANCY_EPS) {"),
    # ---- the write-back ----
    (SUITE,
     "an unwritten bone between two written ones keeps its stale matrix",
     BASE,
     "            } else if (parent >= first) {",
     "            } else if (false) {"),
    (SUITE,
     "a partial alpha snaps the written bones to the solve",
     BASE,
     "        if (s.actualAlpha < 1f - RELEVANCY_EPS) {\n"
     "            float back = 1f - s.actualAlpha;",
     "        if (false) {\n"
     "            float back = 1f - s.actualAlpha;"),
    (SUITE,
     "the partial blend runs the wrong way",
     BASE,
     "                out.blendJoint(writes.joint(i), s.saved, back);",
     "                out.blendJoint(writes.joint(i), s.saved, 1f - back);"),
    (SUITE,
     "writing a joint twice adds a second slot",
     TRANSFORMS,
     "        if (existing >= 0) {\n"
     "            return transforms[existing];\n"
     "        }\n",
     ""),
    # ---- the alpha tables ----
    (SUITE,
     "the map range is ignored",
     CLAMP,
     "        if (mapRange) {",
     "        if (false) {"),
    (SUITE,
     "the interp speeds are swapped",
     CLAMP,
     "                float speed = result >= state.interpolatedResult ? interpSpeedIncreasing : interpSpeedDecreasing;",
     "                float speed = result >= state.interpolatedResult ? interpSpeedDecreasing : interpSpeedIncreasing;"),
    (SUITE,
     "the first eased frame climbs up from zero",
     CLAMP,
     "            if (state.initialized) {",
     "            if (true) {"),
    (SUITE,
     "the blend in and out times are swapped",
     BOOL,
     "            blend.setBlendTime(enabled ? blendInTime : blendOutTime);",
     "            blend.setBlendTime(enabled ? blendOutTime : blendInTime);"),
    (SUITE,
     "a control that starts enabled fades in from nothing",
     BOOL,
     "            blend.setBlendTime(0f);",
     "            blend.setBlendTime(blendInTime);"),
    # ---- the spaces ----
    (SUITE,
     "parent bone space forgets to invert the parent",
     SPACES,
     "                    model.matrix(parent).invertAffine(scratch).mulAffine(inOut, inOut);",
     "                    model.matrix(parent).mulAffine(inOut, inOut);"),
    (SUITE,
     "relative to ref pose is ignored",
     OBSERVE,
     "        if (relativeToRefPose) {",
     "        if (false) {"),
    # ---- I1: the solvers ----
    (SOLVER,
     "the upper bone is never reversed, so a close goal puts the joint on the wrong side",
     TWO_BONE,
     "            if (reverseUpperBone) {\n                projJointDist = -projJointDist;\n            }\n",
     ""),
    (SOLVER,
     "a goal beyond reach is chased rather than clamped",
     TWO_BONE,
     "        if (desiredLength >= maxLimbLength) {",
     "        if (false) {"),
    (SOLVER,
     "stretching never happens",
     TWO_BONE,
     "                if (scalingFactor > IkMath.KINDA_SMALL) {",
     "                if (false) {"),
    (SOLVER,
     "the transforms version leaves the bones pointing the old way",
     TWO_BONE,
     "        s.delta.mul(rot, rot);",
     ""),
    (SOLVER,
     "opposite directions get no rotation at all",
     IKMATH,
     "            dest.set(a.y() * bz - a.z() * by,\n"
     "                    a.z() * bx - a.x() * bz,\n"
     "                    a.x() * by - a.y() * bx, 0f);",
     "            dest.identity();\n            return dest;"),
    (SOLVER,
     "the soft zone is never entered",
     IKMATH,
     "        if (delta <= KINDA_SMALL || softDistance <= KINDA_SMALL) {",
     "        if (true) {"),
    (CHAIN_SUITE,
     "the bend direction is never remembered",
     CHAIN,
     "            if (bendDir.lengthSquared() > 0f && kneeBendDot < 0.99f) {",
     "            if (false) {"),
    # ⚠️ Two mutations were tried here and found EQUIVALENT, so they are not in the table: "two links
    # are solved as a triangle" (a two-link chain can only point, and FABRIK on it lands where the
    # straight line does), and "the twist offset turns the foot and the hip too" (both sit ON the
    # axis of the twist, so turning them moves nothing).
    (CHAIN_SUITE,
     "the rotation limit is never enforced",
     CHAIN,
     "        enableRotationLimit = rotationLimit;",
     "        enableRotationLimit = false;"),
    # ---- I1: the nodes ----
    (NODES,
     "a marker's tail offset is taken in the wrong frame",
     LIMB,
     "            scratchA.transformPosition(tailLocal);\n",
     ""),
    (NODES,
     "the virtual foot is written to the marker",
     TWO_BONE_NODE,
     "        if (!chain.footIsVirtual) {\n            if (effectorInBoneSpace",
     "        if (true) {\n            if (effectorInBoneSpace"),
    (NODES,
     "a bone-space effector ignores its target bone",
     TWO_BONE_NODE,
     "                boneMatrix.transformPosition(offset, outPos);",
     "                outPos.set(offset);"),
    # ⚠️ "Modify Bone applies the translation before the rotation" was tried and is EQUIVALENT: every
    # space is the POSE's frame (Unreal reads MeshBases, which the node has not written yet), and the
    # three channels are independent components of one relative transform, so the order of the three
    # blocks cannot be observed. IKNodesTest.modifyBoneAddsATranslationAlongTheAnimatedBonesAxes pins
    # the semantics that make it so.
    (NODES,
     "Modify Bone's additive rotation is applied on the wrong side",
     MODIFY,
     "                turn.mul(state.q, state.q);",
     "                state.q.mul(turn);"),
    (NODES,
     "Modify Bone's bone space is read as component space",
     MODIFY,
     "            BoneSpaces.toBoneSpace(rigToWorld, skeleton, model, work, joint, settings.translationSpace, state.scratch);",
     ""),
    (NODES,
     "a number wired into a vector pin is accepted",
     COMPILER,
     "        if (result.program().resultWidth() != 3) {",
     "        if (false) {"),
    (NODES,
     "Leg IK never gives the foot the IK foot's rotation",
     LEG_NODE,
     "            if (!leg.chain.footIsVirtual && (modified || !leg.rot[0].equals(leg.ikFootRot, 1e-6f))) {",
     "            if (false) {"),
    (NODES,
     "Leg IK keeps a leg of two joints",
     LEG_NODE,
     "            leg.numBones = resolved && leg.ikFoot.isValid() && leg.chain.count >= 3 ? leg.chain.count : 0;",
     "            leg.numBones = resolved && leg.ikFoot.isValid() ? leg.chain.count : 0;"),
    (NODES,
     "the knee twist correction is never applied",
     LEG_NODE,
     "            boolean twisted = leg.definition.enableKneeTwistCorrection && adjustKneeTwist(leg, s);",
     "            boolean twisted = false;"),
]

# label, path, old, new — each is one full GameTest run
GAMETEST_MUTATIONS = [
    ("a nested table's options are read under the wrong prefix, so every nested value is its default",
     OPTIONS,
     "            String key = prefix.isEmpty() ? field.getName() : prefix + NESTED + field.getName();",
     "            String key = field.getName();"),
    ("a drawn curve option is not parsed, so a Custom blend is always linear",
     OPTIONS,
     "            field.set(settings, BlendCurve.parse(node.stringOption(key, \"\"), (BlendCurve) field.get(settings)));",
     "            field.set(settings, (BlendCurve) field.get(settings));"),
    ("the editor's nested option ids drop the prefix, so two tables' fields collide",
     ROWS,
     "    private static void collectIds(String prefix, Field field, List<String> into) {\n"
     "        String id = prefix.isEmpty() ? field.getName() : prefix + SettingsOptions.NESTED + field.getName();",
     "    private static void collectIds(String prefix, Field field, List<String> into) {\n"
     "        String id = field.getName();"),
    ("a bone a node names that the rig lacks is never reported",
     RIG,
     "            checkBoneReferences(rig, node, problems);\n",
     ""),
    ("a blank bone is reported as missing",
     RIG,
     "            if (!ref.bone().isEmpty() && rig.indexOf(ref.bone()) < 0) {",
     "            if (rig.indexOf(ref.bone()) < 0) {"),
    # ---- I1 ----
    ("the Bool alpha shows the float pin",
     CONTROL_EDITOR,
     "                case Bool -> context.addInputPort(\"enabled\", TypeHandles.BOOL)",
     "                case Bool -> context.addInputPort(\"alpha\", TypeHandles.BOOL)"),
    ("a vector pin's default never reaches the IR",
     FRONTEND,
     "                options.putIfAbsent(key, new float[]{v.x, v.y, v.z});",
     "                options.putIfAbsent(key, \"\");"),
    ("a leg row's named fields are written by position",
     CORE + "control/SettingsRowCodec.java",
     "            text.append(field.getName()).append('=').append(writeValue(get(field, row)));",
     "            text.append(writeValue(get(field, row)));"),
    ("an IK node's target bone is never checked against the rig",
     EDITOR + "animgraph/nodes/TwoBoneIKEditorNode.java",
     "        if (needsBone(readStringOption(\"effectorLocationSpace\", DEFAULTS.effectorLocationSpace.name()))) {",
     "        if (false) {"),
]


def main(only=None):
    table = _mod.select(MUTATIONS, only, 1)
    if not table:
        print("no mutation label contains", repr(only))
        return
    every = sorted({p for suites, *_ in table
                    for p in (suites if isinstance(suites, list) else [suites])})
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
