"""Mutation check for Anim Dynamics (doc 29: the FAnimNode_AnimDynamics port, node and editor).

    python tools/mutate_animdynamics.py             # the JUnit table — the solver and the sim, seconds each
    python tools/mutate_animdynamics.py --gametest  # authoring -> IR -> solver (~25 s per entry)
    python tools/mutate_animdynamics.py --uitest    # the scenario table (~2 min per entry)
    python tools/mutate_animdynamics.py --skirt     # the skirt recipe: twelve chains of cloth (~2 min per entry)
    python tools/mutate_animdynamics.py --ride      # worn by the player, walked and turned; the editor's lists (~90 s per entry)

The solver is arithmetic over arrays, which is the whole reason it is not a physics engine: almost
every claim about it is a JUnit assertion and a mutation of a few lines. The table below is
correspondingly large where the collision one had to lean on GameTests.

Re-anchored 2026-09-12 for the property-parity round: the cone and the radius moved onto the
per-body rows (PhysicsBodyDefinitions), the joint grew sliding axes and an Angular range, the sim
grew its spaces, and every switch Unreal's node has is an option.

⚠️ What no table here can reach, said plainly rather than left to look like coverage:

  * **Allocation.** {@code AnimDynamicsCostTest} asserts a thousand frames allocate nothing, and there
    is no mutation of "allocates more" that is not just writing worse code. Deleting the assertion is
    the risk, and `verify_no_mutations` is what watches for that.
  * **Whether it looks right.** A tail that swings but swings wrongly passes everything here. That is
    what the preview and the gizmo are for, and it is why the gizmo draws the simulated chain rather
    than the animated one.
"""
import importlib.util
import os
import pathlib
import subprocess
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/animdynamics/"
NODES = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/nodes/"
COMPILER = "src/main/java/com/lowdragmc/entitystudio/core/animgraph/compile/AnimGraphCompiler.java"
RUNTIME = "src/main/java/com/lowdragmc/entitystudio/runtime/"
EDITOR = "src/main/java/com/lowdragmc/entitystudio/gui/editor/"

# (suites, label, path, old, new)
MUTATIONS = [
    ("*AnimDynamicsSimTest*",
     "the injection's ceiling is compared in blocks against a vector in the space's units",
     CORE + "AnimDynamicsSim.java",
     "            clamp(externalAcceleration, settings.componentAppliedLinearAccClamp / scale);",
     "            clamp(externalAcceleration, settings.componentAppliedLinearAccClamp);"),

    ("*AnimDynamicsChainTest*",
     "gravity is not applied, so nothing ever falls",
     CORE + "AnimPhys.java",
     "        float impulse = body.mass * body.gravityScale * deltaTime;",
     "        float impulse = 0f;"),

    ("*AnimDynamicsChainTest*",
     "the damping is linear in dt again, so the result depends on the frame rate",
     CORE + "AnimPhys.java",
     "        body.linearMomentum.mul(body.linearKept(deltaTime));\n"
     "        body.angularMomentum.mul(body.angularKept(deltaTime));",
     "        body.linearMomentum.mul(1f - body.linearDamping * deltaTime);\n"
     "        body.angularMomentum.mul(1f - body.angularDamping * deltaTime);"),

    ("*AnimDynamicsChainTest*",
     "the bias is never removed, so the chain shivers for ever",
     CORE + "AnimPhysLinearLimit.java",
     "        targetSpeed = targetSpeedWithoutBias;",
     "        ;"),

    # ⚠️ All three axes, not one. The first version of this entry mutated only the X line and
    # survived: a chain that has come to rest hangs straight down, so its X separation error — and
    # with it the bias on that axis — is already zero. A mutation has to be able to change the
    # answer, and one axis of a three-axis joint at rest cannot.
    ("*AnimDynamicsChainTest*",
     "the chain link asks for the same speed with and without bias — the settling bug",
     CORE + "AnimPhysLimits.java",
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axisX, sx, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);\n"
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axisY, sy, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);\n"
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axisZ, sz, 0f, -Float.MAX_VALUE, Float.MAX_VALUE);",
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axisX, sx, sx, -Float.MAX_VALUE, Float.MAX_VALUE);\n"
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axisY, sy, sy, -Float.MAX_VALUE, Float.MAX_VALUE);\n"
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axisZ, sz, sz, -Float.MAX_VALUE, Float.MAX_VALUE);"),

    ("*AnimDynamicsChainTest*",
     "the cone limit is not applied, so a tight chain flops",
     CORE + "AnimDynamicsChain.java",
     "                limits.coneAngle(deltaTime, null, animatedForwards[i], body, forwards[i],\n"
     "                        definition.coneAngle, bias);",
     "                ;"),

    # The knot. Each link's cone measured against the link ABOVE IT rather than against the
    # animation, which is what Unreal passes for its second and later bodies and what this did at
    # first: three 30-degree links then compose into 90 degrees of fold from anywhere, nothing pulls
    # the chain back towards the pose, and a tail curls up and wanders.
    ("*AnimDynamicsChainTest*",
     "each cone is measured from the link above, so the fold composes down the chain",
     CORE + "AnimDynamicsChain.java",
     "                limits.coneAngle(deltaTime, null, animatedForwards[i], body, forwards[i],\n"
     "                        definition.coneAngle, bias);",
     "                limits.coneAngle(deltaTime, i == 0 ? null : bodies[i - 1],\n"
     "                        i == 0 ? animatedForwards[0] : forwards[i - 1], body, forwards[i],\n"
     "                        definition.coneAngle, bias);"),

    ("*AnimDynamicsChainTest*",
     "nothing springs the chain back to the pose, so gravity always wins",
     CORE + "AnimDynamicsChain.java",
     "            springTowardsAnimation(deltaTime, settings.angularSpringConstant, body, i);",
     "            ;"),

    # ⚠️ A length SQUARED, because a stiffness is an angular momentum. Written as a plain copy it is
    # invisible on every rig the importer fitted (the factor is 1 there) and wrong on any rig an
    # author scaled by hand — the same settings would hang a different amount.
    ("*AnimDynamicsChainTest*",
     "the stiffness is not converted into the rig's units, so it means something else per rig",
     CORE + "AnimDynamicsSettings.java",
     "        into.angularSpringConstant = angularSpringConstant * modelUnitsPerBlock * modelUnitsPerBlock;",
     "        into.angularSpringConstant = angularSpringConstant;"),

    # ⚠️ One line nails both the root (to the animation) and every link (to the body above): the
    # two are told apart by which half of it is kept.
    ("*AnimDynamicsChainTest*",
     "the chain is not linked, so every body falls on its own",
     CORE + "AnimDynamicsChain.java",
     "                limits.positionNailed(deltaTime, parent, anchor, body, scratchB);",
     "                if (parent == null) limits.positionNailed(deltaTime, parent, anchor, body, scratchB);"),

    ("*AnimDynamicsChainTest*",
     "the root is not nailed to its animated bone, so the chain comes off",
     CORE + "AnimDynamicsChain.java",
     "                limits.positionNailed(deltaTime, parent, anchor, body, scratchB);",
     "                if (parent != null) limits.positionNailed(deltaTime, parent, anchor, body, scratchB);"),

    ("*AnimDynamicsChainTest*",
     "a teleport is not detected, so the chain is dragged across the map",
     CORE + "AnimDynamicsChain.java",
     "        if (animatedCentres[0].distanceSquared(bodies[0].position)\n"
     "                > settings.resetDistance * settings.resetDistance || !bodies[0].isFinite()) {",
     "        if (false) {"),

    ("*AnimDynamicsChainTest*",
     "the fictitious forces are dropped, so turning on the spot moves nothing",
     CORE + "AnimPhys.java",
     "        if (angularVel.lengthSquared() > 1.0E-12f || angularAcc.lengthSquared() > 1.0E-12f) {",
     "        if (false) {"),

    ("*AnimDynamicsChainTest*",
     "the sphere limit never pushes anything out",
     CORE + "AnimDynamicsColliders.java",
     "            } else if (gap - body.collisionRadius < 0f) {\n"
     "                limits.sphericalOuter(deltaTime, body, centres[i], radii[i]);",
     "            } else if (false) {\n"
     "                limits.sphericalOuter(deltaTime, body, centres[i], radii[i]);"),

    ("*AnimDynamicsChainTest*",
     "nothing hanging off the chain is re-derived",
     CORE + "AnimDynamicsChain.java",
     "        for (int i = lowest + 1; i < skeleton.jointCount(); i++) {\n            if (touched[i]) {",
     "        for (int i = skeleton.jointCount(); i < skeleton.jointCount(); i++) {\n            if (touched[i]) {"),

    ("*AnimDynamicsChainTest*",
     "the substep is variable, so a chain settles differently at 30 fps and 120",
     CORE + "AnimDynamicsChain.java",
     "        float fixed = 1f / Math.max(1, settings.substepHz);\n"
     "        int steps = (int) ((deltaTime + timeDebt) / fixed);",
     "        float fixed = deltaTime;\n        int steps = 1;\n"
     "        if (false) steps = (int) ((deltaTime + timeDebt) / fixed);"),

    ("*AnimDynamicsChainTest*",
     "a tip name that is not under the root builds a chain anyway",
     CORE + "AnimDynamicsChain.java",
     "        if (at != root) {\n            return null;   // the tip is not under the root at all\n        }",
     "        if (false) {\n            return null;\n        }"),

    ("*AnimDynamicsChainTest*",
     "the body's box is a cube whatever the bone, so a long link twists like a short one",
     CORE + "AnimDynamicsChain.java",
     "                scratchExtents.set(\n"
     "                        t + Math.abs(forwards[i].x) * Math.max(0f, half - t),\n"
     "                        t + Math.abs(forwards[i].y) * Math.max(0f, half - t),\n"
     "                        t + Math.abs(forwards[i].z) * Math.max(0f, half - t));",
     "                scratchExtents.set(t, t, t);"),

    # ---- the per-body table (PhysicsBodyDefinitions) ----
    ("*AnimDynamicsChainTest*",
     "every body runs on the first row, so a per-body cone is not that body's",
     CORE + "AnimDynamicsChain.java",
     "            if (bone.equals(definitions.get(i).boundBone.name())) {",
     "            if (false) {"),

    ("*AnimDynamicsChainTest*",
     "bChain is ignored, so a single body is a whole chain",
     CORE + "AnimDynamicsChain.java",
     "        return chain ? resolveChain(skeleton, root, tipBone) : new int[]{root};",
     "        return resolveChain(skeleton, root, tipBone);"),

    ("*AnimDynamicsChainTest*",
     "an authored box is ignored and the body is always fitted to its bone",
     CORE + "AnimDynamicsChain.java",
     "            if (definition.fitsBox()) {",
     "            if (true) {"),

    ("*AnimDynamicsChainTest*",
     "an authored joint offset is ignored and the body always hangs half a bone down",
     CORE + "AnimDynamicsChain.java",
     "            if (definition.fitsOffset()) {",
     "            if (true) {"),

    ("*AnimDynamicsChainTest*",
     "the collision type is ignored and every body is its custom sphere",
     CORE + "AnimDynamicsChain.java",
     "            body.collisionRadius = definition.collisionType.radius(scratchExtents, definition.sphereCollisionRadius);",
     "            body.collisionRadius = definition.sphereCollisionRadius;"),

    ("*AnimDynamicsSimTest*",
     "a row's radius is not scaled into the rig's units",
     CORE + "AnimPhysBodyDefinition.java",
     "        scaled.sphereCollisionRadius *= modelUnitsPerBlock;",
     "        ;"),

    # ---- the joint: an Angular range and sliding axes ----
    ("*AnimDynamicsChainTest*",
     "an Angular range is not applied at all",
     CORE + "AnimDynamicsChain.java",
     "                limits.angularRange(deltaTime, animatedRotations[i], body, definition.twistAxis,\n"
     "                        definition.angularLimitsMin, definition.angularLimitsMax, bias);",
     "                ;"),

    ("*AnimDynamicsChainTest*",
     "a ranged swing axis is left free (only a locked one is held)",
     CORE + "AnimPhysLimits.java",
     "        } else if (rad1Max - rad1Min < full) {",
     "        } else if (false) {"),

    ("*AnimDynamicsChainTest*",
     "twist is never driven back, so a link spun about its own length stays spun",
     CORE + "AnimPhysLimits.java",
     "        float targetTwist = jointBias * 2f * -twist / deltaTime;\n"
     "        nextAngular().set(null, bodyB, scratchC, targetTwist, -Float.MAX_VALUE, Float.MAX_VALUE);",
     "        ;"),

    ("*AnimDynamicsChainTest*",
     "a Free axis is treated as Limited, so nothing ever slides",
     CORE + "AnimDynamicsChain.java",
     "        if (type == AnimPhysLinearConstraintType.Free) {\n            return;\n        }",
     "        if (false) {\n            return;\n        }"),

    ("*AnimDynamicsChainTest*",
     "every joint is a ball joint, so a sliding axis is never built",
     CORE + "AnimPhysBodyDefinition.java",
     "        return locked(linearXLimitType, linearAxesMin.x, linearAxesMax.x)\n"
     "                && locked(linearYLimitType, linearAxesMin.y, linearAxesMax.y)\n"
     "                && locked(linearZLimitType, linearAxesMin.z, linearAxesMax.z);",
     "        return true;"),

    # A range whose lower bound can PULL as well as push is a lock at that bound: the joint is held
    # at the bottom of its range whether or not anything pushed it there.
    ("*AnimDynamicsChainTest*",
     "a linear range's lower bound is two-sided, so the joint is pinned to it",
     CORE + "AnimPhysLimits.java",
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axis, belowMin, belowMin, 0f, Float.MAX_VALUE);",
     "        nextLinear().set(bodyA, bodyB, pointA, pointB, axis, belowMin, belowMin, -Float.MAX_VALUE, Float.MAX_VALUE);"),

    ("*AnimDynamicsChainTest*",
     "the linear spring is dropped, so a freed axis never comes back",
     CORE + "AnimDynamicsChain.java",
     "            springTowardsAnimatedCentre(deltaTime, settings.linearSpringConstant, body, i);",
     "            ;"),

    # ---- the sim: spaces, gravity, the rig's motion, the switches ----
    ("*AnimDynamicsSimTest*",
     "the gravity override is ignored",
     CORE + "AnimDynamicsSim.java",
     "        if (settings.useGravityOverride) {",
     "        if (false) {"),

    ("*AnimDynamicsSimTest*",
     "an override given in the space's axes is read as the world's",
     CORE + "AnimDynamicsSim.java",
     "            if (settings.gravityOverrideInSimSpace) {",
     "            if (false) {"),

    # ⚠️ Found by reading, not by a test: the branch scaled by the RIG's units, which are the
    # space's everywhere except World space, whose coordinates are the level's blocks.
    ("*AnimDynamicsSimTest*",
     "an override in the space's axes is scaled by the rig's units even in World space",
     CORE + "AnimDynamicsSim.java",
     "                gravity.set(scratchB).div(spaceScale);",
     "                gravity.set(scratchB).mul(modelUnitsPerBlock);"),

    ("*AnimDynamicsSimTest*",
     "the world's gravity is not turned into the space, so an inverted rig falls up",
     CORE + "AnimDynamicsSim.java",
     "            scratchB.set(0f, -worldGravity / spaceScale, 0f);\n"
     "            scratchQ.transformInverse(scratchB, gravity);",
     "            scratchB.set(0f, -worldGravity / spaceScale, 0f);\n"
     "            gravity.set(scratchB);"),

    ("*AnimDynamicsSimTest*",
     "the velocity scale injects nothing, so a cape never streams",
     CORE + "AnimDynamicsSim.java",
     "            scratchB.mul(-settings.componentLinearVelScale / scale);\n"
     "            scratchQ.transformInverse(scratchB, scratchA);\n"
     "            externalAcceleration.add(scratchA);",
     "            scratchB.mul(-settings.componentLinearVelScale / scale);\n"
     "            scratchQ.transformInverse(scratchB, scratchA);"),

    # ⚠️ Survived the first sweep: with the space stationary the general path measures nothing
    # either, so the branch's only observable is the AUTHORED spin — which Unreal hands over
    # unscaled in World space and through the alpha elsewhere (AnimNode_AnimDynamics.cpp 372-376,
    # 389-397). The test that kills it pins exactly that.
    ("*AnimDynamicsSimTest*",
     "World space injects the rig's motion like any other",
     CORE + "AnimDynamicsSim.java",
     "        if (settings.simulationSpace == AnimPhysSimSpaceType.World) {\n"
     "            // the space is the level and does not move; an authored spin is all there is",
     "        if (false) {\n"
     "            // the space is the level and does not move; an authored spin is all there is"),

    ("*AnimDynamicsSimTest*",
     "the pose is never put into the chosen space, so every space is the rig's own",
     CORE + "AnimDynamicsSim.java",
     "        identitySpace = settings.simulationSpace == AnimPhysSimSpaceType.Component;",
     "        identitySpace = true;"),

    ("*AnimDynamicsSimTest*",
     "BoneRelative is the root's space whatever bone is named",
     CORE + "AnimDynamicsSim.java",
     "                int bone = skeleton.indexOf(settings.relativeSpaceBone.name());",
     "                int bone = -1;"),

    ("*AnimDynamicsSimTest*",
     "Actor space is measured on the rig instead of the prefab",
     CORE + "AnimDynamicsSim.java",
     "                dest.set(rigToWorld).mul(scratchMatrixB.set(modelToActor).invertAffine());",
     "                dest.set(rigToWorld);"),

    ("*AnimDynamicsSimTest*",
     "World space scales lengths like the rig's own",
     CORE + "AnimDynamicsSim.java",
     "        float unitsPerBlock = settings.simulationSpace == AnimPhysSimSpaceType.World ? 1f : modelUnitsPerBlock;",
     "        float unitsPerBlock = modelUnitsPerBlock;"),

    ("*AnimDynamicsSimTest*",
     "bDoUpdate is ignored, so a frozen chain keeps falling",
     CORE + "AnimDynamicsSim.java",
     "        if (settings.doUpdate) {",
     "        if (true) {"),

    ("*AnimDynamicsSimTest*",
     "the chain is never rebuilt when its rows change",
     CORE + "AnimDynamicsSim.java",
     "        if (definitions != builtFrom || settings.chain != builtChain || scaleChanged(unitsPerBlock)) {",
     "        if (false) {"),

    # ⚠️ The other way round, and the one that shipped: a rig that is TURNING is not a rig that has been
    # resized, but an exact float comparison cannot tell them apart — 1/|row of a rotation matrix| is
    # 1.0 ± an ULP. Every disagreement rebuilt the chain, which puts it back on the animation.
    ("*AnimDynamicsSimTest*",
     "the rig's scale is compared exactly, so turning the body rebuilds the chain under it",
     CORE + "AnimDynamicsSim.java",
     "        return Math.abs(unitsPerBlock - builtScale) > Math.max(1.0E-4f, Math.abs(builtScale) * 1.0E-3f);",
     "        return unitsPerBlock != builtScale;"),
]

# The trip from an author's typed number to the solver, which no JUnit can make because it starts
# in an editor node. One full GameTest run each (~25 s).
#
#     python tools/mutate_animdynamics.py --gametest
GAMETEST_MUTATIONS = [
    # ⚠️ THE bug this table exists for. Every option a node declares in exportedOptions() went
    # through readStringOption, which returns its fallback for anything that is not a String — so
    # a chain's cone angle, stiffness, damping and gravity all reached the IR as "" and the
    # compiler filled in its own defaults. The tail still swung, so every assertion about motion
    # stayed green while nothing an author typed did anything at all.
    ("a node's options are copied into the IR as text, so every number arrives blank",
     EDITOR + "animgraph/AnimGraphFrontend.java",
     "            options.putIfAbsent(optionId, exported(node.rawOption(optionId)));",
     "            options.putIfAbsent(optionId, node.readStringOption(optionId, \"\"));"),

    ("the packed limit rows are dropped, so a chain has nothing to miss",
     COMPILER,
     "                var spheres = rowsOption(node, \"sphericalLimits\",",
     "                var spheres = rowsOption(node, \"sphericalLimits_dropped\","),

    # ⚠️ Not about the solver, and here anyway: it decides which way the SPACE the chain is simulated
    # in is pointing. A mover that is only watching its host answers with the direction of travel,
    # so anything worn additively swam against the body wearing it — see esBodyYaw's note.
    ("a mover that is only watching still decides which way the body faces",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/IESEntity.java",
     "        MovementView mover = esDrivingMovement();\n        if (mover != null) {\n            return mover.yaw();",
     "        MovementView mover = esMovement();\n        if (mover != null) {\n            return mover.yaw();"),

    # ⚠️ The SECOND reader of the same rule, and a separate entry because it is a separate line: every
    # mount is drawn through esOrientation and so is the camera, so half the fix could be reverted on
    # its own. The signature is part of the anchor because the body is otherwise identical to the yaw's.
    ("a mover that is only watching still decides the orientation a mount is drawn with",
     "src/main/java/com/lowdragmc/entitystudio/runtime/entity/IESEntity.java",
     "    default Quaternionf esOrientation(float partialTicks, Quaternionf dest) {\n"
     "        MovementView mover = esDrivingMovement();",
     "    default Quaternionf esOrientation(float partialTicks, Quaternionf dest) {\n"
     "        MovementView mover = esMovement();"),

    # A vector option — the external force — is the first non-scalar the export carries. Dropped
    # to toString() it arrives as text and the compiler reads nothing: the force is silently zero.
    ("a vector option is exported as text, so the external force never reaches the solver",
     EDITOR + "animgraph/AnimGraphFrontend.java",
     "        if (raw instanceof org.joml.Vector3f vector) {\n"
     "            return new float[]{vector.x, vector.y, vector.z};   // the IR carries a vector as its components\n"
     "        }",
     "        if (false) {\n"
     "            return null;\n"
     "        }"),

    ("the planar limit rows are dropped, so a chain has no floor",
     COMPILER,
     "                var planes = rowsOption(node, \"planarLimits\",",
     "                var planes = rowsOption(node, \"planarLimits_dropped\","),

    # ---- the property-parity round: every kind of option the node now carries ----
    ("the body rows are dropped, so every chain runs on the defaults",
     COMPILER,
     "                var bodies = rowsOption(node, \"bodies\",",
     "                var bodies = rowsOption(node, \"bodies_dropped\","),

    ("an enum option never reaches the settings (the simulation space is always the rig's)",
     COMPILER,
     "                settings.simulationSpace = enumOption(node, \"simulationSpace\",",
     "                settings.simulationSpace = enumOption(node, \"simulationSpace_dropped\","),

    ("a boolean option never reaches the settings (bChain is always on)",
     COMPILER,
     "                settings.chain = node.boolOption(\"chain\", settings.chain);",
     "                settings.chain = node.boolOption(\"chain_dropped\", settings.chain);"),

    ("a bone option never reaches the settings (the relative space bone is always empty)",
     COMPILER,
     "                        node.stringOption(\"relativeSpaceBone\", \"\"));",
     "                        node.stringOption(\"relativeSpaceBone_dropped\", \"\"));"),

    ("an int option never reaches the settings (the substep rate is always the default)",
     COMPILER,
     "                settings.substepHz = node.intOption(\"substepHz\", settings.substepHz);",
     "                settings.substepHz = node.intOption(\"substepHz_dropped\", settings.substepHz);"),

    # ⚠️ The node's own declaration of what it exports: one id left out is one property an author can
    # type that the compiler never sees, with no error anywhere.
    #
    # ⚠️⚠️ It used to be possible to leave a PROPERTY out, and that entry is gone because the defect
    # is: the Inspector's categories are the export list (`EXPORTED` is built from them), and a
    # property in no category fails the GameTest below. One table, two jobs. The lists are still
    # named separately, so this is what is left of it.
    ("a list the node forgets to export never leaves the editor",
     EDITOR + "animgraph/nodes/AnimDynamicsEditorNode.java",
     "        exported.addAll(LISTS);",
     "        exported.addAll(LISTS.subList(1, LISTS.size()));"),

    # ---- a property nobody can reach or read (the same round: the panel was the whole complaint) ----
    ("a property ships with no tooltip, so an author cannot tell what it does",
     CORE + "AnimDynamicsSettings.java",
     "    @Configurable(name = \"es.anim_dynamics.chain\", tips = \"es.anim_dynamics.chain.tips\")",
     "    @Configurable(name = \"es.anim_dynamics.chain\")"),

    ("a property is in no category, so the editor has nowhere to set it",
     EDITOR + "animgraph/nodes/AnimDynamicsEditorNode.java",
     "            false, List.of(\"chain\", \"simulationSpace\", \"relativeSpaceBone\"));",
     "            false, List.of(\"simulationSpace\", \"relativeSpaceBone\"));"),

    ("bDoEval is ignored, so the chain runs with the node switched off",
     NODES + "AnimDynamicsNode.java",
     "        if (!settings.doEval || s.alpha <= RELEVANCY_EPS || !(s.deltaSeconds > 0f)) {",
     "        if (s.alpha <= RELEVANCY_EPS || !(s.deltaSeconds > 0f)) {"),
]

# The fox WORN BY THE PLAYER, walked and turned with the real keys — the one report this feature
# had — and the editor's lists over the same asset. One run of es_anim_dynamics_ride each (~90 s).
#
#     python tools/mutate_animdynamics.py --ride
RIDE_MUTATIONS = [
    # ⚠️ THE flying tail. A ticked entity's motion differentiated per frame off its interpolated
    # position: zero inside a tick, the whole tick's change of speed in the one frame at its end.
    # Killed by "sampled on the tick clock": a frame's length is not a whole number of ticks.
    ("the rig's motion is sampled per frame off the interpolated transform",
     RUNTIME + "prefab/AnimationBlueprintComponent.java",
     "        int tick = host.tickCount;\n"
     "        if (tick == animDynamicsSampledTick) {\n"
     "            return;\n"
     "        }\n"
     "        int elapsed = animDynamicsSampledTick < 0 ? 0 : tick - animDynamicsSampledTick;\n"
     "        animDynamicsSampledTick = tick;\n"
     "        if (elapsed <= 0) {\n"
     "            return;   // the first sight of this host, or a host that went backwards: nothing to differentiate\n"
     "        }\n"
     "        tree.hostToWorld(animDynamicsTickMatrix, 1f);\n"
     "        animDynamicsTickMatrix.mul(animDynamicsModelToActor);\n"
     "        for (var chain : instance.animDynamicsNodes()) {\n"
     "            chain.sampleMotion(instance, animDynamicsTickMatrix, animDynamicsModelToActor, elapsed * TICK_SECONDS);\n"
     "        }",
     "        for (var chain : instance.animDynamicsNodes()) {\n"
     "            chain.sampleMotion(instance, animDynamicsMatrix, animDynamicsModelToActor, deltaSeconds);\n"
     "        }"),

    # The chest. The gizmo stepping down into the rig's root bone, whose matrix carries the
    # import's facing flip — so the chain was drawn turned round on the far side of the animal.
    ("the gizmo draws the chain in the root bone's frame instead of the pose's",
     EDITOR + "prefab/AnimDynamicsGizmo.java",
     "    public static Matrix4f chainFrame(AnimationBlueprintComponent component, ESObject owner) {\n"
     "        return new Matrix4f();\n"
     "    }",
     "    public static Matrix4f chainFrame(AnimationBlueprintComponent component, ESObject owner) {\n"
     "        ESObject rig = component.rootBone().resolve(owner.root());\n"
     "        return rig == null ? new Matrix4f() : new Matrix4f(owner.transform().localToWorld())\n"
     "                .invert().mul(rig.transform().localToWorld());\n"
     "    }"),

    # ---- the panel an author actually configures this with (2026-09-12: "I cannot work out how to
    # configure this; there are three array groups and I do not know what they are for, and nothing
    # has any tips"). Every one of these shipped, and every other test was green.
    # 2026-09-15: the machinery moved to SettingsRows (shared with every skeletal control), anchors with it
    ("a category's title is erased, so the inspector is a wall of anonymous rows",
     EDITOR + "animgraph/nodes/SettingsRows.java",
     "        context.addOption(optionId, TypeHandles.STRING)\n"
     "                .withDisplayName(Component.translatable(label))",
     "        context.addOption(optionId, TypeHandles.STRING)\n"
     "                .withDisplayName(Component.empty())"),

    ("the rows carry no tooltip, so an author cannot tell what any of them do",
     EDITOR + "animgraph/nodes/SettingsRows.java",
     "        row.setTips(configurable.tips());\n",
     "        // row.setTips(configurable.tips());\n"),

    # Unreal outlines every body with its own box; ours drew a fixed little cross, which said nothing
    # about the thickness that decides both the inertia and the standoff from a limit.
    ("every body is drawn as the same little cube whatever its bone",
     CORE + "AnimPhysBody.java",
     "        halfExtents.set(hx, hy, hz);",
     "        halfExtents.set(0.03f, 0.03f, 0.03f);"),

    ("a bone field labels itself, so the node draws every name twice",
     EDITOR + "animgraph/nodes/SettingsRows.java",
     "                        group.addConfigurator(new BoneNameConfigurator(\"\",",
     "                        group.addConfigurator(new BoneNameConfigurator(label,"),

    # Unreal's UpdateChainPhysicsBodyDefinitions: the bodies list kept to one row per bone of the
    # chain. Without it the list shows whatever the asset happened to carry — the fox's, one row.
    ("the bodies list is never kept to the chain's bones",
     EDITOR + "animgraph/nodes/AnimDynamicsEditorNode.java",
     "        if (joints == null) {\n"
     "            return rows;   // no such chain on this rig: nothing to key the rows by, so nothing is touched\n"
     "        }",
     "        if (true) {\n"
     "            return rows;\n"
     "        }"),
]

# Mutations only the running client can judge: the wiring between a component, a pose source, a
# frame and a rig's scale. One scenario run each (~2 min).
#
#     python tools/mutate_animdynamics.py --uitest
UITEST_MUTATIONS = [
    ("the node never writes the solver's answer back into the pose",
     CORE + "AnimDynamicsSim.java",
     "        chain.writeLocal(skeleton, pose, local);",
     "        ;"),

    # ⚠️ The bug this is here for was real: writeInto edits a MODEL pose, which a node hands to
    # nobody, so the chain simulated perfectly into a scratch and the tail did whatever the animation
    # said. Every counter was green.
    ("the chain is written into a model pose the node hands to nobody",
     CORE + "AnimDynamicsSim.java",
     "        chain.writeLocal(skeleton, pose, local);",
     "        chain.writeInto(skeleton, pose, local);"),

    ("the graph half never runs, so the pose is the animation's alone",
     NODES + "AnimDynamicsNode.java",
     "        boolean applied = s.sim.apply(s.deltaSeconds, skeleton, s.model, out,\n"
     "                rootBone, tipBone, settings, bodies, sphericalLimits, planarLimits);",
     "        boolean applied = s.alpha > 0f;"),

    ("Alpha is ignored, so the chain runs however far it is turned down",
     NODES + "AnimDynamicsNode.java",
     "        if (!settings.doEval || s.alpha <= RELEVANCY_EPS || !(s.deltaSeconds > 0f)) {",
     "        if (false) {"),

    # ⚠️ Labels are printed to a console this machine decodes as cp1252, so they must stay ASCII.
    # A warning sign in this one crashed the sweep inside `print` — after the restore, luckily, so
    # nothing was left mutated, but the run was lost and the reason looked nothing like the cause.
    ("the game-thread half never measures the rig, so the tail hangs still",
     RUNTIME + "prefab/AnimationBlueprintComponent.java",
     "        preUpdateAnimDynamics(running ? deltaSeconds : 0f);",
     "        ;"),

]

# ⚠️ `es_skirt`: twelve chains on one imported character (doc 29 §7). The entries are about the
# RECIPE rather than the solver — what a person authoring cloth has to get right, and what happens
# when they do not.
SKIRT_MUTATIONS = [
    # ⚠️⚠️⚠️ THE one. Past a garment's ceiling the spring beats the joint constraint: the links
    # separate and the skirt hangs past the character's feet, five times its own length. Every SHAPE
    # assertion stays green while that happens — a stretched skirt is still a skirt shape — so what
    # has to redden here is the bone length check, and if it does not, that check is not doing its
    # job. ⚠️ 240 rather than 60: 60 is unstable at the DEFAULT substep rate, but at the 120 Hz this
    # recipe authors there is enough headroom that it survives. The cliff is four times further out.
    ("the spring is turned up past what a garment's bones can take",
     EDITOR + "example/SkirtExample.java",
     "    public static final float SPRING = 3f;",
     "    public static final float SPRING = 240f;"),

    # ⚠️⚠️ One limit for every link is a chain of identical joints, and a chain of identical joints
    # hinges at the waist and comes along in one piece rather than draping.
    ("every link of a panel is limited the same, so it swings as one board",
     EDITOR + "example/SkirtExample.java",
     "    public static final float SWING_AT_WAIST = 8f;",
     "    public static final float SWING_AT_WAIST = 50f;"),

    ("the swing limits are authored but the rows all come out of one prototype",
     EDITOR + "example/SkirtExample.java",
     "            body.boundBone = BoneName.of(chain.bones().get(i));",
     "            body.boundBone = BoneName.of(chain.root());"),

    # ⚠️⚠️⚠️ "nothing damps the cloth, so it rings instead of settling" (ANGULAR_DAMPING 0.7 -> 0)
    # USED TO BE HERE and is gone, because it is a permanent survivor and the table must not carry one
    # (a green entry that cannot go red is coverage that is not there).
    #
    # It was written when this recipe's skirt hung on a body with no clips at all. The body plays a
    # locomotion set now, and its idle never stops moving the waist, so the chains are excited
    # continuously and the damping is not observable in any reading the scenario takes. Measured over
    # seven runs of es_skirt on one build, as the fraction of the swing left a second and a half after
    # letting go:
    #     damped 0.7 : 0.266  0.326  0.401  0.460
    #     damped 0.0 : 0.356  0.386  0.368
    # The undamped mean is the HIGHER of the two. The check that read this number went with it — see
    # SkirtPhysicsScenario, "NOT HERE ANY MORE".
    #
    # ⚠️ The value was never observable even before that: 0.9 against Unreal's 0.7 moved the reading
    # from 0.251 to 0.238. What a soft spring does after the first half second is drift back, and
    # drift is over-damped whatever the number says.

    ("the chains run at the default rate rather than a cloth rate",
     EDITOR + "example/SkirtExample.java",
     "    public static final int SUBSTEP_HZ = 240;",
     "    public static final int SUBSTEP_HZ = 60;"),

    ("the substep rate is authored but never exported to the node",
     EDITOR + "example/SkirtExample.java",
     '            setOption(panel, "substepHz", SUBSTEP_HZ);',
     "            ;"),

    # the knob that separates cloth from a tail: at Unreal's zero a steady walk injects nothing at
    # all and the skirt hangs exactly as it does standing still
    ("the body's speed does not stream the panels back",
     EDITOR + "example/SkirtExample.java",
     "    public static final float VEL_SCALE = 2f;",
     "    public static final float VEL_SCALE = 0f;"),

    ("turning on the spot is invisible to the simulation",
     EDITOR + "example/SkirtExample.java",
     "    public static final float SPIN_ALPHA = 1f;",
     "    public static final float SPIN_ALPHA = 0f;"),

    # ⚠️ The ceiling is what makes the alpha safe to leave on, and it is also what decides whether a
    # pirouette is a flare or a rounding error: the push goes with the SQUARE of the rate, so halving
    # the cap quarters it. 3 rad/s is what an alpha of 0.5 used to give, and it measured 4 degrees.
    ("the turn rate is capped low enough that a pirouette does nothing",
     EDITOR + "example/SkirtExample.java",
     "    public static final float MAX_SPIN = 6f;",
     "    public static final float MAX_SPIN = 3f;"),

    # ⚠️ Bigger rather than absent: balls that are gone leave the clearance check with nothing to
    # measure, which reddens it for the wrong reason. Balls that already contain a panel shove the
    # skirt out of shape on the first frame and never stop, which is the real authoring mistake.
    ("the thigh balls are wide enough to already contain the panels",
     EDITOR + "example/SkirtExample.java",
     "                    new AnimPhysSphericalLimit(thigh, 0f, 0.28f, 0f, 0.10f, false)));",
     "                    new AnimPhysSphericalLimit(thigh, 0f, 0.28f, 0f, 0.30f, false)));"),

    ("the panels may curl about their own axis, as a cone lets them",
     EDITOR + "example/SkirtExample.java",
     "        body.angularConstraintType = AnimPhysAngularConstraintType.Angular;",
     "        body.angularConstraintType = AnimPhysAngularConstraintType.Cone;"),

    # the three per-file import facts, each of which is silent when it is wrong
    ("the model is flipped, as most exports need and this one does not",
     EDITOR + "example/SkirtExample.java",
     "            false,      // rotateY180",
     "            true,       // rotateY180"),

    ("the height is fitted automatically, on a file whose tallest mesh is a leg",
     EDITOR + "example/SkirtExample.java",
     "            0f);        // fitHeight",
     "            1.9f);      // fitHeight"),
]

# ⚠️⚠️ TRIED AND REMOVED, with the reason, because a permanent survivor is worse than a written gap:
#
#   "a mesh that belongs to nobody is imported along with the character" — deleting the
#   `scene_prop_skipped` gate in `GltfImporter`. `skirt.glb` is the only source in this project with a
#   scene prop in it (a loose sphere and a cube left in the Blender scene), and `es_skirt` does assert
#   that none arrives — but the mutation cannot reach it. `SourceCache.ensureParsed` re-imports on a
#   change of (file content, import settings) and on nothing else, so mutating the IMPORTER leaves the
#   cache from the previous run standing and the scenario reads thirteen meshes either way. Anything
#   that only shows up at import time is out of reach of every scenario in this repository for the
#   same reason.
#
#   The entry it replaced — "the loose Blender primitives are drawn along with the character", which
#   deleted a `dropLooseGeometry` call in the recipe — survived too, and that one was a real finding:
#   the importer had already left them out, so the recipe's own line had never done anything. It is
#   deleted now.

# ⚠️ Tried and REMOVED, because they are no longer distinguishable rather than because they are
# covered: "the authored lengths are not converted into the rig's model units" (copyScaledInto ->
# copyInto) and "a limit sphere is placed in authored blocks rather than model units". Both multiply
# by `modelUnitsPerBlock`, and on any rig the importer fitted that factor is exactly **1** — the
# model space IS blocks now (see ImportSettings.fitHeight). The conversions are still live code for a
# rig an author has scaled by hand and for a mount with FIT_HOST, and nothing this suite can spawn
# has either. Leaving them in the table would have printed two survivors for ever; leaving them in
# and lowering the bar would have been worse. (The JUnit table covers the same conversions on a rig
# it scales itself: AnimDynamicsChainTest.theSettingsMeanTheSameThingOnARigOfAnotherSize and
# AnimDynamicsSimTest.lengthsAreInTheSpacesUnits.)
#
# ⚠️⚠️ A KNOWN GAP, written down rather than papered over: dropping `tree.hostToWorld` from
# `AnimationBlueprintComponent.preUpdateAnimDynamics` — so the chain never learns the body is moving
# — survives everything here. It was tried. The walk cycle swings the fox's tail hard enough on its
# own that "the tail is a long way from where the animation put it", and even "most of that is
# sideways rather than sag", stay true with the travel injection gone. Telling the two apart needs a
# rig whose animation does NOT move the chain while the body does, which is a fixture this library
# does not have; a JUnit test cannot reach it either, because what is being dropped is the component
# composing an entity's matrix. The behaviour it protects is real (doc 29) — it is the difference
# between a tail that trails a running fox and one that hangs straight down — so this is a gap in
# the tests and not a sign the code is unnecessary. (AnimDynamicsSimTest.worldSpaceInjectsNoMotion…
# and …VelocityScale cover the sim's half of it, on a matrix the test moves by hand.)


def run_uitest(scenario="es_anim_dynamics"):
    """One run of an Anim Dynamics scenario.

    ⚠️ ``LDLIB2_TEST_EARLY_WINDOW=false`` in the environment — the client sub-builds do not inherit
    Gradle properties, and without it a machine with a display opens a real window and the run stalls
    until the watchdog kills it, with not one ``[uitest]`` line in the log.

    ⚠️ UTF-8 with replacement, not ``text=True``: the system locale cannot decode a Gradle log that
    contains one byte it has no character for, and ``subprocess`` then hands back ``stdout=None``
    without raising. See ``_mod.DECODE``.
    """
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


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no scenario mutation label contains", repr(only))
        return
    fails = run_uitest()
    if fails:
        print("ABORTED: the scenario does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_uitest(), lambda entry: entry)


def main_skirt(only=None):
    table = _mod.select(SKIRT_MUTATIONS, only, 0)
    if not table:
        print("no skirt mutation label contains", repr(only))
        return
    fails = run_uitest("es_skirt")
    if fails:
        print("ABORTED: the skirt scenario does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_uitest("es_skirt"), lambda entry: entry)


def main_ride(only=None):
    table = _mod.select(RIDE_MUTATIONS, only, 0)
    if not table:
        print("no ride mutation label contains", repr(only))
        return
    fails = run_uitest("es_anim_dynamics_ride")
    if fails:
        print("ABORTED: the ride scenario does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, lambda entry: run_uitest("es_anim_dynamics_ride"), lambda entry: entry)


if __name__ == "__main__":
    only = _mod.argv_value("--only")
    if "--uitest" in sys.argv:
        main_uitest(only)
    elif "--skirt" in sys.argv:
        main_skirt(only)
    elif "--ride" in sys.argv:
        main_ride(only)
    elif "--gametest" in sys.argv:
        main_gametest(only)
    else:
        main(only)
