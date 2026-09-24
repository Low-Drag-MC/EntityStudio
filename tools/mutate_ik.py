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
  * **The out-of-reach shortcut in FABRIK.** ``Fabrik.solve`` branches before the loop when the
    goal is further than the chain is long and lays the links in a straight line. Removing the
    branch is an EQUIVALENT mutant: the iteration converges on the same straight line, it just
    burns every iteration getting there. It is a cost difference, not a behaviour difference, so
    there is no assertion that can kill it and no entry for it below.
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

SPRING_MATH = IK + "SpringInterp.java"
TRS_MATH = IK + "Trs.java"
PLANE_MATH = IK + "Plane3.java"
FEET_NODE = CORE + "nodes/FootPlacementNode.java"
PROBE = "src/main/java/com/lowdragmc/entitystudio/runtime/collision/BlockColumnProbe.java"

SUITE = "*SkeletalControlNodeTest*"
SOLVER = "*TwoBoneIKTest*"
CHAIN_SUITE = "*IKChainTest*"
NODES = "*IKNodesTest*"
SPRING = "*SpringInterpTest*"
TRS = "*TrsPlaneTest*"
FEET = "*FootPlacementNodeTest*"
LOOK = "*LookAtNodeTest*"
LOOK_NODE = CORE + "nodes/LookAtNode.java"
STRIDE = "*StrideWarpingNodeTest*"
STRIDE_NODE = CORE + "nodes/StrideWarpingNode.java"
ORIENT_NODE = CORE + "nodes/OrientationWarpingNode.java"
ORIENT_SUITE = "*OrientationWarpingNodeTest*"
FABRIK_SUITE = "*FabrikTest*"
FABRIK_SOLVER = IK + "Fabrik.java"
FABRIK_NODE = CORE + "nodes/FabrikNode.java"
CCDIK_SUITE = "*CcdIkTest*"
CCDIK_SOLVER = IK + "CcdIk.java"
LIMIT_MATH = IK + "AngularLimit.java"
LIMIT_NODE = CORE + "nodes/ApplyLimitsNode.java"
SPLINE_SUITE = "*SplineTest*"
SPLINE_MATH = IK + "Spline.java"
SPLINE_SOLVER = IK + "SplineIk.java"
SPLINE_NODE = CORE + "nodes/SplineIkNode.java"
CCDIK_NODE = CORE + "nodes/CcdIkNode.java"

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
     "        s.blendWeight = weight;\n"
     "        s.actualAlpha = 0f;\n"
     "        s.valid = false;\n"
     "        s.wasRelevant = s.relevant;\n"
     "        s.relevant = false;\n"
     "        if (!lodEnabled(instance)) {\n"
     "            return;   // ⚠️ not even the pins: Unreal evaluates the exposed inputs inside the gate (:80)\n"
     "        }",
     "        S s = state(instance);\n"
     "        s.deltaSeconds = dt;\n"
     "        s.blendWeight = weight;\n"
     "        s.actualAlpha = 0f;\n"
     "        s.valid = false;\n"
     "        s.wasRelevant = s.relevant;\n"
     "        s.relevant = false;\n"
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
     "            boolean twisted = leg.definition.enableKneeTwistCorrection && !leg.chain.footIsVirtual\n"
     "                    && adjustKneeTwist(leg, s);",
     "            boolean twisted = false;"),
    (FEET,
     "a foot's speed in Graph mode ignores the body the mover carries",
     FEET_NODE,
     "            if (s.probe.hasBody()) {",
     "            if (false) {"),
    (FEET,
     "the pelvis holds through a step, as Unreal's default has it",
     CORE + "control/FootPlacementPelvisSettings.java",
     "    public ActorMovementCompensationMode actorMovementCompensationMode = ActorMovementCompensationMode.ComponentSpace;",
     "    public ActorMovementCompensationMode actorMovementCompensationMode = ActorMovementCompensationMode.SuddenMotionOnly;"),
    (NODES,
     "a leg with no foot bone gets the knee twist correction",
     LEG_NODE,
     "            boolean twisted = leg.definition.enableKneeTwistCorrection && !leg.chain.footIsVirtual\n"
     "                    && adjustKneeTwist(leg, s);",
     "            boolean twisted = leg.definition.enableKneeTwistCorrection && adjustKneeTwist(leg, s);"),
    # ---- I2: the springs, the transforms, the planes ----
    (SPRING,
     "the exponential approximation is a first-order one",
     SPRING_MATH,
     "        return 1f / (1f + a * x + b * x * x + c * x * x * x);",
     "        return 1f / (1f + x);"),
    (SPRING,
     "an under-damped spring is solved as a critically damped one",
     SPRING_MATH,
     "        } else if (dampingRatio < 1f) {",
     "        } else if (false) {"),
    (SPRING,
     "the quaternion spring never flips the target to the near hemisphere",
     SPRING_MATH,
     "        if (tx * current.x + ty * current.y + tz * current.z + tw * current.w < 0f) {",
     "        if (false) {"),
    (TRS,
     "a composed translation is not turned by the first transform's rotation",
     TRS_MATH,
     "        translation.set(ox + atx, oy + aty, oz + atz);",
     "        translation.set(tx + atx, ty + aty, tz + atz);"),
    (TRS,
     "a plane carried by a matrix keeps its old point",
     PLANE_MATH,
     "        m.transformPosition(scratchPoint);\n",
     ""),
    # ---- I2: Foot Placement ----
    (FEET,
     "the height the animation gave the foot is not kept over the plant plane",
     FEET_NODE,
     "        Vector3f correctedLocation = plantPlaneWS.intersect(footWS.translation, s.approachDirWS, s.v1)\n"
     "                .fma(-targetDistance, s.approachDirWS);",
     "        Vector3f correctedLocation = plantPlaneWS.intersect(footWS.translation, s.approachDirWS, s.v1);"),
    (FEET,
     "hyper-extension is never corrected",
     FEET_NODE,
     "            if (currentExtension > maxExtension) {",
     "            if (false) {"),
    (FEET,
     "hyper-compression is never corrected",
     FEET_NODE,
     "        if (distanceToHipPlane < 0f) {",
     "        if (false) {"),
    (FEET,
     "the plant plane is never sprung",
     FEET_NODE,
     "        if (!interp.enableFloorInterpolation || s.firstUpdate) {",
     "        if (true) {"),
    (FEET,
     "the penetration limit is never applied",
     FEET_NODE,
     "        if (trace.maxGroundPenetration >= 0f && found) {",
     "        if (false) {"),
    (FEET,
     "a planted foot is not held in the world",
     FEET_NODE,
     "        if (planted) {\n            Trs currentPlantedWS = s.t3.identity();",
     "        if (false) {\n            Trs currentPlantedWS = s.t3.identity();"),
    (FEET,
     "a foot dragged past the unplant radius stays planted",
     FEET_NODE,
     "            boolean translationExceeded = plant.replantRadiusRatio < 1f && horizontalSqrd > s.unplantRadiusSqrd;",
     "            boolean translationExceeded = false;"),
    (FEET,
     "a foot back within the replant radius never replants",
     FEET_NODE,
     "            if (locationWithin && twistWithin) {",
     "            if (false) {"),
    (FEET,
     "a lifted foot's offset never springs out",
     FEET_NODE,
     "        SpringInterp.interp(leg.unalignedFootOffset.translation, ZERO, leg.plantOffsetTranslationSpring,\n"
     "                interp.unplantLinearStiffness, interp.unplantLinearDamping, dt, 1f, 0f);\n",
     ""),
    (FEET,
     "a foot high above the animation's ground plants anyway",
     FEET_NODE,
     "        return leg.distanceToPlant < plant.distanceToGround && leg.speed < plant.speedThreshold;",
     "        return leg.speed < plant.speedThreshold;"),
    (FEET,
     "a fast foot plants anyway",
     FEET_NODE,
     "        return leg.distanceToPlant < plant.distanceToGround && leg.speed < plant.speedThreshold;",
     "        return leg.distanceToPlant < plant.distanceToGround;"),
    (FEET,
     "Unlocked plants",
     FEET_NODE,
     "        if (plant.lockType == FootPlacementLockType.Unlocked || Math.abs(leg.lockAlpha) < IkMath.KINDA_SMALL) {",
     "        if (Math.abs(leg.lockAlpha) < IkMath.KINDA_SMALL) {"),
    (FEET,
     "a disable-lock curve is ignored",
     FEET_NODE,
     "        if (plant.lockType == FootPlacementLockType.Unlocked || Math.abs(leg.lockAlpha) < IkMath.KINDA_SMALL) {",
     "        if (plant.lockType == FootPlacementLockType.Unlocked) {"),
    (FEET,
     "a disabled leg is placed anyway",
     FEET_NODE,
     "        if (leg.disableLeg > 0f) {",
     "        if (false) {"),
    (FEET,
     "the shin's tail is not the FK foot",
     FEET_NODE,
     "        if (leg.chain.footIsVirtual) {\n            Matrix4f lower = model.matrix(leg.chain.joint(1));",
     "        if (false) {\n            Matrix4f lower = model.matrix(leg.chain.joint(1));"),
    (FEET,
     "a leg with a missing bone is solved anyway",
     FEET_NODE,
     "            if (!leg.valid) {\n                return false;\n            }\n",
     ""),
    (FEET,
     "the pelvis is not required",
     FEET_NODE,
     "        if (!s.pelvis.isValid()) {\n            return false;\n        }\n",
     ""),
    (FEET,
     "going irrelevant does not start afresh",
     FEET_NODE,
     "        if (!s.firstUpdate && !s.wasRelevant) {",
     "        if (false) {"),
    (FEET,
     "the limb length forgets the tail link",
     FEET_NODE,
     "                length += chain.tailLocal.length();",
     "                length += 0f;"),
    (FEET,
     "the probe's start offset goes the wrong way",
     FEET_NODE,
     "            Vector3f start = s.v6.set(startWS).fma(trace.startOffset * s.unitScale, s.approachDirWS);",
     "            Vector3f start = s.v6.set(startWS).fma(-trace.startOffset * s.unitScale, s.approachDirWS);"),
    (FEET,
     "a miss keeps the probe's stale hit instead of the mover's floor",
     FEET_NODE,
     "        if (!found) {\n            // no hit, or no probe: the ground plane at the mover's floor, facing back up the trace",
     "        if (false) {\n            // no hit, or no probe: the ground plane at the mover's floor, facing back up the trace"),
    (FEET,
     "the base never says whether the last update was relevant",
     BASE,
     "        s.wasRelevant = s.relevant;\n        s.relevant = false;",
     "        s.wasRelevant = true;\n        s.relevant = false;"),
    # ---- I3: the pelvis ----
    (FEET,
     "the pelvis never moves",
     FEET_NODE,
     "        s.pelvisCS.translation.add(pelvisOffsetDelta);",
     ""),
    (FEET,
     "the pelvis is never rebalanced over the feet",
     FEET_NODE,
     "        if (pelvis.horizontalRebalancingWeight != 0f) {",
     "        if (false) {"),
    (FEET,
     "Johansen's blend is dropped for the lowest leg's wish",
     FEET_NODE,
     "                ? desiredOffsetMin : desiredOffsetMin + (minToAvg * minToMax) / divisor;",
     "                ? desiredOffsetMin : desiredOffsetMin;"),
    (FEET,
     "the pelvis is not kept between the legs' limits",
     FEET_NODE,
     "        pelvisOffsetZ = Math.max(Math.min(pelvisOffsetZ, maxOffsetMin), minOffsetMax);",
     ""),
    # ⚠️ No entry for "the crossed bounds hand the tie to the other argument". It cannot be killed
    # because it cannot happen: each leg's desired offset is inside its own max, so the minimum over
    # the legs keeps desiredOffsetMin <= maxOffsetMin, minToMax >= 0, and Johansen's blend lands
    # inside [desiredOffsetMin, maxOffsetMin]. When the bounds cross, that is already below
    # minOffsetMax, so both spellings take the lower bound. Written as Unreal writes it anyway.
    # ---- Orientation Warping
    (ORIENT_SUITE,
     "the spine is not counter-turned, so the upper body swings round with the hips",
     ORIENT_NODE,
     "                turn.target = spineBase * (1f - cumulative);",
     "                turn.target = inherited;"),
    (ORIENT_SUITE,
     "the spine counter-turns off the bone above it instead of off the top of the chain",
     ORIENT_NODE,
     "                turn.target = spineBase * (1f - cumulative);",
     "                turn.target = inherited * (1f - cumulative);"),
    (ORIENT_SUITE,
     "a second spine chain carries on the first one's running total",
     ORIENT_NODE,
     "                    cumulative = 0f;        // a second chain under the same root starts its own",
     "                    cumulative = Math.min(cumulative, 1f);"),
    (ORIENT_SUITE,
     "the warp turns the lower body to the mirror of the way the body is travelling",
     ORIENT_NODE,
     "        axisVector(settings.rotationAxis, s.axis).negate();",
     "        axisVector(settings.rotationAxis, s.axis);"),
    (ORIENT_SUITE,
     "a root bone the rig has not falls back to bone zero instead of stopping the node",
     ORIENT_NODE,
     "                : skeleton.indexOf(settings.rootBone.name());",
     "                : Math.max(0, skeleton.indexOf(settings.rootBone.name()));"),
    (ORIENT_SUITE,
     "the whole counter-turn goes on the first spine bone instead of being shared along the chain",
     ORIENT_NODE,
     "                cumulative = Math.min(1f, cumulative + weightOf(s, turn.joint));",
     "                cumulative = 1f;"),
    (ORIENT_SUITE,
     "the IK foot root is left on the body's share instead of facing the travel",
     ORIENT_NODE,
     "        addTarget(s, s.ikFootRoot.index(), 1f);",
     "        addTarget(s, s.ikFootRoot.index(), distributed);"),
    (ORIENT_SUITE,
     "a bone is turned by its whole target instead of by what is left after what it inherits",
     ORIENT_NODE,
     "            float angle = s.actualAngleRad * (turn.target - inherited);",
     "            float angle = s.actualAngleRad * turn.target;"),
    (ORIENT_SUITE,
     "the body's share goes on joint 0 rather than the bone the author named",
     ORIENT_NODE,
     "        addTarget(s, s.rootJoint, distributed);",
     "        addTarget(s, 0, distributed);"),
    (ORIENT_SUITE,
     "an IK foot is not turned back, so it swings round with its root",
     ORIENT_NODE,
     "            addTarget(s, s.ikFeet[i], distributed);",
     "            addTarget(s, s.ikFeet[i], 1f);"),
    (ORIENT_SUITE,
     "a turned ancestor's delta is not carried down, so the spine counters a root that never moved",
     ORIENT_NODE,
     "                if (isAncestor(skeleton, s.turns[a].joint, turn.joint)) {\n"
     "                    s.m1.mulLocal(s.turnDelta[a]);\n"
     "                }",
     "                if (false) {\n"
     "                    s.m1.mulLocal(s.turnDelta[a]);\n"
     "                }"),
    (ORIENT_SUITE,
     "the turns are applied in the order they were gathered rather than parent first",
     ORIENT_NODE,
     "        sortTurnsByJoint(s);",
     ""),
    (ORIENT_SUITE,
     "the first update interpolates from zero instead of snapping to the angle",
     ORIENT_NODE,
     "        if (settings.rotationInterpSpeed > 0f && !s.firstUpdate) {",
     "        if (settings.rotationInterpSpeed > 0f) {"),
    (ORIENT_SUITE,
     "the angle is not clamped to the maximum correction",
     ORIENT_NODE,
     "        s.actualAngleRad = Math.clamp(s.actualAngleRad, -maxCorrectionRad, maxCorrectionRad);",
     ""),
    (ORIENT_SUITE,
     "a manual angle of 0 or 180 degrees warps anyway instead of being refused",
     ORIENT_NODE,
     "            if (isNothingAngle(degrees)) {\n"
     "                // Unreal's IsValidToEvaluate refuses the node outright for these two angles: 0 warps\n"
     "                // by nothing and ±180 folds the character in half. Nothing is written and nothing is\n"
     "                // remembered, so the node is as if it had not run — which is what Unreal means.\n"
     "                return;\n"
     "            }",
     ""),
    (ORIENT_SUITE,
     "the node scales its angle by the alpha the base class already blends by",
     ORIENT_NODE,
     "        if (settings.scaleByGlobalBlendWeight) {",
     "        s.actualAngleRad *= s.actualAlpha;\n"
     "        if (settings.scaleByGlobalBlendWeight) {"),
    # ---- Stride Warping
    (STRIDE,
     "the stride scale is ignored and the feet stay where the animation put them",
     STRIDE_NODE,
     "        ikFoot.sub(scaleOrigin).mul(s.actualStrideScale).add(scaleOrigin);",
     "        ikFoot.sub(scaleOrigin).add(scaleOrigin);"),
    (STRIDE,
     "every foot is scaled about the same point instead of one under its own thigh",
     STRIDE_NODE,
     "        scaleOrigin.fma(-along, s.strideDirectionCS);",
     ""),
    (STRIDE,
     "the thigh is not dropped onto the floor, so the scaling origin rides up the leg",
     STRIDE_NODE,
     "            planeOrigin.set(foot.thighCS).fma(t, s.gravityCS);",
     "            planeOrigin.set(foot.thighCS);"),
    (STRIDE,
     "the stride direction is not laid flat on the floor",
     STRIDE_NODE,
     "            s.v1.cross(s.floorNormalCS, s.strideDirectionCS);",
     "            s.v1.set(s.strideDirectionCS);"),
    (STRIDE,
     "Graph mode takes the animation's speed over the body's instead of the other way round",
     STRIDE_NODE,
     "                    ? 1f : locomotionSpeed.eval(instance) / rootMotionSpeed;",
     "                    ? 1f : rootMotionSpeed / Math.max(locomotionSpeed.eval(instance), 1e-4f);"),
    (STRIDE,
     "the warped stride is not written back into the root motion, so the body and the feet disagree",
     STRIDE_NODE,
     "            instance.scaleRootMotion(s.actualStrideScale);",
     ""),
    (STRIDE,
     "a warped foot may reach further from its thigh than the animation's leg did",
     STRIDE_NODE,
     "                foot.ikFootCS.translation.set(adjustedThighLocation).fma(fkLength, targetDir);",
     ""),
    (NODES,
     "the twist the solve puts into the limb is kept even when the author asked for none",
     TWO_BONE_NODE,
     "        if (!settings.allowTwist) {",
     "        if (false) {"),
    (FEET,
     "a moving foot's heel is lifted as far as a planted one's",
     FEET_NODE,
     "                    float maxPullTowardsHip = Math.min(leg.footLength, remaining) * leg.alignmentAlpha;",
     "                    float maxPullTowardsHip = Math.min(leg.footLength, remaining);"),
    (FEET,
     "the mover's own floor is ignored when the probe finds nothing",
     FEET_NODE,
     "            if (!s.probe.floorLocation(floor)) {",
     "            if (true) {"),
    (FEET,
     "a swinging foot may cross into the other one's side",
     FEET_NODE,
     "            footUnalignedCS.translation.add(leg.separatingPlaneOffset);",
     ""),
    (FEET,
     "walking up a slope counts as a sudden move of the body",
     FEET_NODE,
     "                if (Math.abs(s.approachDirWS.dot(s.smoothCapsuleGroundNormalWS)) > DELTA) {\n"
     "                    s.p0.set(lastLocation, s.smoothCapsuleGroundNormalWS).intersect(location, s.approachDirWS, adjustedLast);\n"
     "                } else {\n"
     "                    adjustedLast.set(location);\n"
     "                }",
     "                adjustedLast.set(lastLocation);"),
    (FEET,
     "the foot is not turned onto the ground's plane at all",
     FEET_NODE,
     "        Quaternionf planeDelta = IkMath.findBetweenNormals(ikRootPlane.normal, plantPlaneWS.normal, s.q0);",
     "        Quaternionf planeDelta = s.q0.identity();"),
    (FEET,
     "the ankle keeps the whole twist the ground's tilt puts into it",
     FEET_NODE,
     "        Quaternionf reduced = s.q7.identity().slerp(s.q6, plant.ankleTwistReduction);",
     "        Quaternionf reduced = s.q7.identity();"),
    (FEET,
     "the ground's normal snaps instead of springing",
     FEET_NODE,
     "        Vector3f springNormal = s.v4.set(lastPlane.normal);\n"
     "        sprung.transform(springNormal);",
     "        Vector3f springNormal = s.v4.set(plane.normal);"),
    (FEET,
     "a leg's maximum offset is its desired one",
     FEET_NODE,
     "        sphereDistToLine(maxPlantTarget, maxExtension, lineOrigin, APPROACH_CS, s.v5, s.v7);",
     "        sphereDistToLine(maxPlantTarget, desiredExtension, lineOrigin, APPROACH_CS, s.v5, s.v7);"),
    (FEET,
     "the pelvis offset is not capped before the spring",
     FEET_NODE,
     "        if (desiredOffset.lengthSquared() > s.maxOffsetSqrd) {",
     "        if (false) {"),
    (FEET,
     "the pelvis snaps instead of springing",
     FEET_NODE,
     "        SpringInterp.interp(s.pelvisTranslationOffset, desiredOffset, s.pelvisTranslationSpring,\n"
     "                pelvis.linearStiffness, pelvis.linearDamping, dt, 1f, 0f);",
     "        s.pelvisTranslationOffset.set(desiredOffset);"),
    (FEET,
     "the disable-pelvis curve is ignored",
     FEET_NODE,
     "        s.pelvisCS.blend(s.pelvisCS, s.pelvisFKCS, s.disablePelvis);",
     ""),
    (FEET,
     "the root is never smoothed with the pelvis",
     FEET_NODE,
     "        if (settings.interpolationSettings.smoothRootBone) {",
     "        if (false) {"),
    (FEET,
     "a sudden step of the body is not absorbed by the pelvis",
     FEET_NODE,
     "                s.pelvisTranslationOffset.sub(capsuleMoveOffsetCS);\n",
     ""),
    (FEET,
     "the legs are finalised against the animation's pelvis, not the solved one",
     FEET_NODE,
     "        Trs finalHip = s.t1.mul(s.pelvisCS, fkPelvisToHip);",
     "        Trs finalHip = s.t1.mul(s.pelvisFKCS, fkPelvisToHip);"),
    # ⚠️ "the rebalancing keeps the vertical part of the feet's offsets" was tried and is EQUIVALENT
    # in every pose a test can pose: the vertical solve measures every leg's range from the
    # REBALANCED hip, so a vertical share moved into the rebalance is taken back out of the height
    # the solve then asks for — the pelvis lands in the same place. Only the horizontal-limit
    # branch reads the rebalanced hip's height on its own, and it needs a foot both far out and
    # far down to notice, which no leg of a character on blocks is.
    (FEET,
     "a leg's minimum forgets how high the animation holds the foot",
     FEET_NODE,
     "        out[2] = minOffsetLocation.sub(hipLocation).dot(UP_CS) - leg.distanceToPlant;",
     "        out[2] = minOffsetLocation.sub(hipLocation).dot(UP_CS);"),
    (FEET,
     "the heel never lifts before the hips drop",
     FEET_NODE,
     "            plantTarget.fma(Math.min(toFKDistance, leg.footLength) * pelvis.heelLiftRatio, toFKFoot);\n",
     ""),
    (FEET,
     "the horizontal limit never pulls the plant target in",
     FEET_NODE,
     "        if (targetFootOffset > maxFootOffsetClamped) {",
     "        if (false) {"),
    # ---- I4: Look At ----
    (LOOK,
     "the look-at clamp is never applied",
     IKMATH,
     "        if (clampDegrees > 0.00001f) {",
     "        if (false) {"),
    (LOOK,
     "the look-up plane is ignored",
     IKMATH,
     "        if (useUp) {\n            // FVector::VectorPlaneProject",
     "        if (false) {\n            // FVector::VectorPlaneProject"),
    (LOOK,
     "a target bone's offset is read in component space",
     LOOK_NODE,
     "            model.matrix(s.target.index()).transformPosition(target);\n",
     ""),
    (LOOK,
     "a world point is read as a rig point",
     LOOK_NODE,
     "            instance.rigToWorld().invertAffine(s.worldToRig).transformPosition(target);\n",
     ""),
    (LOOK,
     "the swing never eases",
     LOOK_NODE,
     "                float eased = settings.interpolationType.apply(alpha);",
     "                float eased = alpha;"),
    (LOOK,
     "a finished swing stops a frame short, as Unreal's does",
     LOOK_NODE,
     "            } else {\n                s.currentLookAtLocation.set(s.currentTargetLocation);\n            }",
     "            }"),
    (LOOK,
     "the trigger threshold is ignored",
     LOOK_NODE,
     "        if (target.distanceSquared(s.currentTargetLocation) > threshold * threshold) {",
     "        if (true) {"),
    (LOOK,
     "a fixed axis is turned with the bone",
     CORE + "control/AnimAxis.java",
     "        if (inLocalSpace) {",
     "        if (true) {"),
    (LOOK,
     "the delta is applied behind the bone's rotation",
     LOOK_NODE,
     "        s.delta.mul(s.boneRotation, s.boneRotation).normalize();",
     "        s.boneRotation.mul(s.delta).normalize();"),
    (LOOK,
     "a named target the rig lacks is looked at anyway",
     LOOK_NODE,
     "        return s.bone.isValid() && (settings.lookAtTarget.name().isEmpty() || s.target.isValid());",
     "        return s.bone.isValid();"),
    # ---- K1/K2: the two any-length chain solvers ----
    (FABRIK_SUITE,
     "FABRIK converges on the tip's own distance instead of its parent's",
     FABRIK_SOLVER,
     "            slop = Math.abs(chain.length[tip] - chain.position[tip - 1].distance(target));",
     "            slop = chain.position[tip].distance(target);"),
    (FABRIK_SUITE,
     "FABRIK's forward pass uses its own bone length instead of its child's",
     FABRIK_SOLVER,
     "                chain.position[i].set(child).fma(chain.length[i + 1], dir);",
     "                chain.position[i].set(child).fma(chain.length[i], dir);"),
    (NODES,
     "the FABRIK node lets a zero-length bone into the chain",
     FABRIK_NODE,
     "            if (length > IkMath.KINDA_SMALL) {",
     "            if (true) {"),
    (NODES,
     "the FABRIK node measures each bone's turn against the bone already moved",
     FABRIK_NODE,
     "                s.oldDir.set(s.sourcePos[to]).sub(s.sourcePos[from]);",
     "                s.oldDir.set(s.pos[to]).sub(s.pos[from]);"),
    ([CCDIK_SUITE, NODES],
     "CCDIK clamps the step only when the limit is switched on",
     CCDIK_SOLVER,
     "        angle = Math.max(-limit, Math.min(limit, angle));",
     "        angle = enableLimit ? Math.max(-limit, Math.min(limit, angle)) : angle;"),
    (CCDIK_SUITE,
     "CCDIK never accumulates a joint's spent angle",
     CCDIK_SOLVER,
     "            chain.angleDelta[index] += angle;",
     "            chain.angleDelta[index] += 0f;"),
    (CCDIK_SUITE,
     "CCDIK sweeps from the root whatever the flag says",
     CCDIK_SOLVER,
     "            if (startFromTail) {",
     "            if (false) {"),
    ([CCDIK_SUITE, NODES],
     "CCDIK turns a joint without carrying its children",
     CCDIK_SOLVER,
     "        for (int child = index + 1; child <= tip; child++) {",
     "        for (int child = index + 1; child <= index; child++) {"),
    # ---- K3: Apply Limits ----
    (NODES,
     "Apply Limits measures the delta the other way round",
     LIMIT_MATH,
     "        Quaternionf delta = scratch.delta.set(ref).mul(scratch.inverse.set(inOut).invert());",
     "        Quaternionf delta = scratch.delta.set(inOut).mul(scratch.inverse.set(ref).invert());"),
    (NODES,
     "Apply Limits puts the clamped delta back without inverting it",
     LIMIT_MATH,
     "        inOut.set(scratch.clamped).invert().mul(ref).normalize();",
     "        inOut.set(scratch.clamped).mul(ref).normalize();"),
    (NODES,
     "Apply Limits ignores the offset that moves the range",
     LIMIT_NODE,
     "            s.min.set(limit.limitMin).add(limit.offset);",
     "            s.min.set(limit.limitMin);"),
    (NODES,
     "Apply Limits writes the clamped bone without carrying its children",
     LIMIT_NODE,
     "            Matrix4f world = out.add(joint);",
     "            Matrix4f world = new Matrix4f();"),
    # ---- K4: Spline IK ----
    (SPLINE_SUITE,
     "the spline gives its end points a tangent instead of leaving them stationary",
     SPLINE_MATH,
     "                tangent[i].set(0f, 0f, 0f);   // stationary endpoints, as Unreal sets them",
     "                tangent[i].set(point[Math.min(count - 1, i + 1)]).sub(point[Math.max(0, i - 1)]).mul(0.5f);"),
    (SPLINE_SUITE,
     "the spline walks by parameter instead of by distance",
     SPLINE_MATH,
     "                return linearParam[i] + (linearParam[i + 1] - linearParam[i]) * within;",
     "                return linearParam[i];"),
    (NODES,
     "Spline IK spaces the bones evenly along the parameter instead of by their lengths",
     SPLINE_SOLVER,
     "                s.alphas[i] = position.findParamAtFirstSphereIntersection(s.previous, step, s.cursor);",
     "                s.alphas[i] = totalAlpha * i / Math.max(1, boneCount - 1);"),
    (NODES,
     "Spline IK ignores the stretch setting",
     SPLINE_SOLVER,
     "                : (originalSplineLength + (totalLength - originalSplineLength) * stretch) / originalSplineLength;",
     "                : 1f;"),
    (NODES,
     "Spline IK sends a zero-length bone to the end of the curve, as Unreal does",
     SPLINE_SOLVER,
     "                s.alphas[i] = s.alphas[i - 1];",
     "                s.alphas[i] = position.findParamAtFirstSphereIntersection(s.previous, step, s.cursor);"),
    (NODES,
     "Spline IK builds its curve from the animation instead of the bind pose",
     SPLINE_NODE,
     "            s.vector.set(s.pointBindPosition[i]);",
     "            model.matrix(s.bones[Math.min(i, s.boneCount - 1)]).getTranslation(s.vector);"),
    # ---- K review round: the three tests that used to pass on a broken node ----
    (CCDIK_SUITE,
     "CCDIK never turns a joint at all",
     CCDIK_SOLVER,
     "        s.delta.fromAxisAngleRad(s.axis.x, s.axis.y, s.axis.z, angle);",
     "        if (true) { return false; }\n"
     "        s.delta.fromAxisAngleRad(s.axis.x, s.axis.y, s.axis.z, angle);"),
    (NODES,
     "the CCDIK node lets a zero-length bone into the chain",
     CCDIK_NODE,
     "            if (length > IkMath.KINDA_SMALL) {",
     "            if (true) {"),
    (NODES,
     "the FABRIK node ignores CopyFromTarget and keeps the incoming rotation",
     FABRIK_NODE,
     "            case CopyFromTarget -> s.rot[tip].set(s.effectorRot);",
     "            case CopyFromTarget -> {\n"
     "            }"),
    (NODES,
     "Apply Limits composes against the unclamped parent",
     LIMIT_NODE,
     "            if (parentSlot >= 0) {\n"
     "                s.parentMatrix.set(out.transform(parentSlot)).mulAffine(s.local, world);\n"
     "            } else if (parent >= 0) {",
     "            if (false) {\n"
     "                s.parentMatrix.set(out.transform(parentSlot)).mulAffine(s.local, world);\n"
     "            } else if (parent >= 0) {"),
    (NODES,
     "Spline IK reads each control point's bind rotation off the bone with that index",
     SPLINE_NODE,
     "            s.rotationKeys[i].set(s.pointBindRotation[i]);",
     "            s.rotationKeys[i].set(s.boneBindRotation[Math.min(i, s.boneCount - 1)]);"),
    # ---- pinned settings (Unreal's PinHiddenByDefault on a controller's property) ----
    (LOOK,
     "a wired setting is written into the compiled node's settings, which every instance shares",
     CORE + "nodes/SettingsPins.java",
     "        if (entries.isEmpty() || settings == null) {\n            return settings;\n        }",
     "        if (true) {\n            return settings;\n        }"),
    ([LOOK, ORIENT_SUITE],
     "a wired number is never written, so the setting's own value stands",
     CORE + "nodes/SettingsPins.java",
     "                    entry.field().setFloat(settings, value);",
     "                    entry.field().getFloat(settings);"),
    (LOOK,
     "the compiler never looks for a wired setting",
     COMPILER,
     "            if (!SettingsOptions.isPinnable(field) || index.singleIncoming(node.id(), field.getName(), report) == null) {",
     "            if (true || index.singleIncoming(node.id(), field.getName(), report) == null) {"),
    (LOOK,
     "Look At solves with its compiled settings, so a wired clamp changes nothing",
     LOOK_NODE,
     "        LookAtSettings settings = settings(s);\n        int joint = s.bone.index();",
     "        int joint = s.bone.index();"),
    (ORIENT_SUITE,
     "Orientation Warping splits the turn with its compiled alpha, so a wired one changes nothing",
     ORIENT_NODE,
     "        OrientationWarpingSettings settings = settings(s);\n        float dt = s.deltaSeconds;",
     "        float dt = s.deltaSeconds;"),
    (ORIENT_SUITE,
     "a wire into Current Clip is not read, so a Float on it compiles into a warp that never looks ahead",
     COMPILER,
     "                int aheadLane = assetReferenceLane(index, node, \"currentClip\",\n"
     "                        \"an Orientation Warping's Current Clip pin\", visited);",
     "                int aheadLane = -1;"),
]

# label, path, old, new — each is one full GameTest run
#: Mutations only the WORLD can see — run with
#:
#:     python tools/mutate_ik.py --uitest
#:
#: ⚠️ Why this table exists at all: the claim "a full-body montage owns the legs" (§9.10) had no
#: world test for a whole phase. What stood in for one asked the two controls I had wired whether
#: they were wired, and Leg IK — the node that actually turns the thigh and the shin — went on
#: running at full alpha through every attack. The user found it by playing the game. A mutation
#: that takes the hand-over away from ONE control, and a scenario that goes red for it, is the
#: shape that claim needed from the start.
#:
#: ⚠️ Each entry names the scenario that has to go red for it. The first version of this table did
#: not, and ``run_uitest`` defaulted to ``es_foot_placement`` with nothing able to pass anything
#: else — so the strafing prefab's controls, which that scenario never wears, could not be covered
#: here at all.
UITEST_MUTATIONS = [
    ("es_foot_placement",
     "Leg IK keeps the legs while a full-body montage is playing",
     EDITOR + "example/SwordCharacterExample.java",
     "        handOverTheLegsToFullBodyMontages(legs);\n",
     ""),
    ("es_foot_placement",
     "Foot Placement keeps the legs while a full-body montage is playing",
     EDITOR + "example/SwordCharacterExample.java",
     "        handOverTheLegsToFullBodyMontages(feet);\n",
     ""),
    ("es_foot_placement",
     "the disable curve is never written onto a full-body montage's clip",
     EDITOR + "example/SwordCharacterExample.java",
     "        written = written.withCurve(new com.lowdragmc.entitystudio.core.clip.ClipCurve(DISABLE_FOOT_IK,",
     "        if (false) written = written.withCurve(new com.lowdragmc.entitystudio.core.clip.ClipCurve(DISABLE_FOOT_IK,"),
    # anchored with its comment because the same call on the stride warp reads identically
    ("es_orientation_warping",
     "Orientation Warping keeps the legs while a full-body montage is playing",
     EDITOR + "example/SwordCharacterExample.java",
     "        // underneath it, which is doc 36 §9.14 all over again on a second prefab.\n"
     "        handOverTheLegsToFullBodyMontages(warp);\n",
     "        // underneath it, which is doc 36 §9.14 all over again on a second prefab.\n"),
    ("es_orientation_warping",
     "the strafing character's legs are turned to the mirror of the way it travels",
     CORE + "nodes/OrientationWarpingNode.java",
     "        axisVector(settings.rotationAxis, s.axis).negate();",
     "        axisVector(settings.rotationAxis, s.axis);"),
    ("es_abp_pin",
     "a skeletal control's settings row has no Pin switch",
     ROWS,
     "        if (SettingsOptions.isPinnable(field)) {\n            // re-defined, not set: pinning is what grows the port",
     "        if (false) {\n            // re-defined, not set: pinning is what grows the port"),
]

GAMETEST_MUTATIONS = [
    ("a settings field the editor forgot to give a row to, so it never persists and the compiler reads its default",
     EDITOR + "animgraph/nodes/FootPlacementEditorNode.java",
     "    static final List<String> SETTINGS_FIELDS = List.of(\"pelvisBone\", \"ikFootRootBone\", \"plantSpeedMode\");",
     "    static final List<String> SETTINGS_FIELDS = List.of(\"pelvisBone\", \"ikFootRootBone\");"),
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
     "        if (BoneControlSpace.needsBone(readStringOption(\"effectorLocationSpace\", DEFAULTS.effectorLocationSpace.name()))) {",
     "        if (false) {"),
    # ---- I2: the block column ----
    ("a partial block reads as a full one",
     PROBE,
     "            if (state.isCollisionShapeFullBlock(level, pos)) {",
     "            if (true) {"),
    ("the column ignores where in the block the foot is",
     PROBE,
     "        int cx = Math.min(15, Math.max(0, (int) (fx * 16f)));",
     "        int cx = 8;"),
    ("the sweep radius is ignored",
     PROBE,
     "            if (sample > 0 && radius <= 0f) {",
     "            if (sample > 0) {"),
    ("a surface the probe starts inside is skipped",
     PROBE,
     "            return Math.min(surface, top);",
     "            if (surface > top) {\n                continue;\n            }\n            return surface;"),
    # ---- I4 ----
    ("Look At's target bone is never checked against the rig",
     EDITOR + "animgraph/nodes/LookAtEditorNode.java",
     "        refs.add(new BoneRef(\"lookAtTarget\", \"es.look_at.look_at_target\", boneOption(\"lookAtTarget\")));\n",
     ""),
    # ---- pinned settings ----
    ("a pinned settings field grows no port",
     CONTROL_EDITOR,
     "            table.definePinnedPorts(context);\n",
     ""),
    ("no settings field is ever pinnable",
     OPTIONS,
     "        return field.isAnnotationPresent(PinHiddenByDefault.class) || field.isAnnotationPresent(PinShownByDefault.class);",
     "        return false;"),
    ("a table forgets which of its options are not pinnable, so the pin-decision guard cannot see them",
     ROWS,
     "        unpinnable.add(id);\n        var builder = context.addOption(id, handle)",
     "        var builder = context.addOption(id, handle)"),
    ("Current Clip starts unpinned, where Unreal's is shown by default",
     EDITOR + "animgraph/nodes/OrientationWarpingEditorNode.java",
     "                Component.translatable(\"es.orientation_warping.current_clip\"), true,",
     "                Component.translatable(\"es.orientation_warping.current_clip\"), false,"),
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


def run_uitest(scenario="es_foot_placement"):
    """One run of the foot-placement scenario.

    ⚠️ ``LDLIB2_TEST_EARLY_WINDOW=false`` in the environment — the client sub-builds do not inherit
    Gradle properties, and without it a machine with a display opens a real window and the run
    stalls until the watchdog kills it, with not one ``[uitest]`` line in the log.
    """
    import os
    import subprocess
    environment = dict(os.environ)
    environment["LDLIB2_TEST_EARLY_WINDOW"] = "false"
    proc = subprocess.run(_mod.launcher()
                          + ["runParTest", "verifyParTest", "-PldTest=" + scenario,
                             "-PldTestJobs=1", "-PldTestHeadless", "-PldTestWindow=3840x2160",
                             "--console=plain"],
                          capture_output=True, timeout=1800, env=environment, **_mod.DECODE)
    text = (proc.stdout or "") + (proc.stderr or "")
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    if proc.returncode == 0 and "parallel test: PASS" in text:
        return None
    fails = [line.strip() for line in text.splitlines()
             if "parallel test:" in line or "[ASSERT]" in line or "ERROR -" in line]
    return fails[:5] or ["(build failed for another reason — read the output)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 1)
    if not table:
        print("no scenario mutation label contains", repr(only))
        return
    # one baseline per scenario the selection touches, not one for the whole table: a mutation is
    # only "killed" against a scenario that was green without it
    for scenario in sorted({entry[0] for entry in table}):
        fails = run_uitest(scenario)
        if fails:
            print("ABORTED:", scenario, "does not pass unmutated:", *fails[:5], sep="\n  ")
            return
        print("baseline   green  " + scenario)
    _mod.sweep(table, lambda entry: run_uitest(entry[0]), lambda entry: entry[1:])


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
