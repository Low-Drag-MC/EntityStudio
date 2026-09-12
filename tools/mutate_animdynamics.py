"""Mutation check for physics bones (doc 29: the AnimDynamics port and the component around it).

    python tools/mutate_animdynamics.py             # the JUnit table — the solver, seconds each
    python tools/mutate_animdynamics.py --gametest  # authoring -> IR -> solver (~25 s per entry)
    python tools/mutate_animdynamics.py --uitest    # the scenario table (~2 min per entry)
    python tools/mutate_animdynamics.py --ride      # worn by the player, walked and turned (~90 s per entry)

The solver is arithmetic over arrays, which is the whole reason it is not a physics engine: almost
every claim about it is a JUnit assertion and a mutation of a few lines. The table below is
correspondingly large where the collision one had to lean on GameTests.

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
RUNTIME = "src/main/java/com/lowdragmc/entitystudio/runtime/"

# (suites, label, path, old, new)
MUTATIONS = [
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
     "            limits.coneAngle(deltaTime, null, animatedForwards[i], body, forwards[i],\n"
     "                    settings.coneAngle, AnimPhys.JOINT_BIAS);",
     "            ;"),

    # The knot. Each link's cone measured against the link ABOVE IT rather than against the
    # animation, which is what Unreal passes for its second and later bodies and what this did at
    # first: three 30-degree links then compose into 90 degrees of fold from anywhere, nothing pulls
    # the chain back towards the pose, and a tail curls up and wanders.
    ("*AnimDynamicsChainTest*",
     "each cone is measured from the link above, so the fold composes down the chain",
     CORE + "AnimDynamicsChain.java",
     "            limits.coneAngle(deltaTime, null, animatedForwards[i], body, forwards[i],\n"
     "                    settings.coneAngle, AnimPhys.JOINT_BIAS);",
     "            limits.coneAngle(deltaTime, i == 0 ? null : bodies[i - 1],\n"
     "                    i == 0 ? animatedForwards[0] : forwards[i - 1], body, forwards[i],\n"
     "                    settings.coneAngle, AnimPhys.JOINT_BIAS);"),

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

    ("*AnimDynamicsChainTest*",
     "the chain is not linked, so every body falls on its own",
     CORE + "AnimDynamicsChain.java",
     "                limits.positionNailed(deltaTime, bodies[i - 1], parentAnchors[i], body, scratchB);",
     "                ;"),

    ("*AnimDynamicsChainTest*",
     "the root is not nailed to its animated bone, so the chain comes off",
     CORE + "AnimDynamicsChain.java",
     "                limits.positionNailed(deltaTime, null, anchorPosition, body, scratchB);",
     "                ;"),

    ("*AnimDynamicsChainTest*",
     "a teleport is not detected, so the chain is dragged across the map",
     CORE + "AnimDynamicsChain.java",
     "        if (scratchA.distanceSquared(bodies[0].position)\n"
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
     "            body.setBox(\n"
     "                    t + Math.abs(forwards[i].x) * Math.max(0f, half - t),\n"
     "                    t + Math.abs(forwards[i].y) * Math.max(0f, half - t),\n"
     "                    t + Math.abs(forwards[i].z) * Math.max(0f, half - t),\n"
     "                    1f);",
     "            body.setBox(t, t, t, 1f);"),
]

# The trip from an author's typed number to the solver, which no JUnit can make because it starts
# in an editor node. One full GameTest run each (~25 s).
#
#     python tools/mutate_animdynamics.py --gametest
GAMETEST_MUTATIONS = [
    # ⚠️ THE bug this table exists for. Every option a node declares in exportedOptions() went
    # through readStringOption, which returns its fallback for anything that is not a String — so
    # a physics bone's cone angle, stiffness, damping and gravity all reached the IR as "" and the
    # compiler filled in its own defaults. The tail still swung, so every assertion about motion
    # stayed green while nothing an author typed did anything at all.
    ("a node's options are copied into the IR as text, so every number arrives blank",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AnimGraphFrontend.java",
     "            options.putIfAbsent(optionId, exported(node.rawOption(optionId)));",
     "            options.putIfAbsent(optionId, node.readStringOption(optionId, \"\"));"),

    ("the packed limit rows are dropped, so a chain has nothing to miss",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/compile/AnimGraphCompiler.java",
     "                for (String row : node.stringOption(\"sphericalLimits\", \"\").split(\";\")) {",
     "                for (String row : \"\".split(\";\")) {"),

    # A vector option — the external force — is the first non-scalar the export carries. Dropped
    # to toString() it arrives as text and the compiler reads nothing: the force is silently zero.
    ("a vector option is exported as text, so the external force never reaches the solver",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/animgraph/AnimGraphFrontend.java",
     "        if (raw instanceof org.joml.Vector3f vector) {\n"
     "            return new float[]{vector.x, vector.y, vector.z};   // the IR carries a vector as its components\n"
     "        }",
     "        if (false) {\n"
     "            return null;\n"
     "        }"),

    ("the planar limit rows are dropped, so a chain has no floor",
     "src/main/java/com/lowdragmc/entitystudio/core/animgraph/compile/AnimGraphCompiler.java",
     "                for (String row : node.stringOption(\"planarLimits\", \"\").split(\";\")) {",
     "                for (String row : \"\".split(\";\")) {"),
]

# The fox WORN BY THE PLAYER, walked and turned with the real keys — the one report this feature
# had. One run of es_anim_dynamics_ride each (~90 s).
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
     "        animDynamicsTickMatrix.mul(rig.transform().localToWorld());\n"
     "        for (var chain : instance.animDynamicsNodes()) {\n"
     "            chain.sampleMotion(instance, animDynamicsTickMatrix, elapsed * TICK_SECONDS);\n"
     "        }",
     "        for (var chain : instance.animDynamicsNodes()) {\n"
     "            chain.sampleMotion(instance, animDynamicsMatrix, deltaSeconds);\n"
     "        }"),

    # The chest. The gizmo stepping down into the rig's root bone, whose matrix carries the
    # import's facing flip — so the chain was drawn turned round on the far side of the animal.
    ("the gizmo draws the chain in the root bone's frame instead of the pose's",
     "src/main/java/com/lowdragmc/entitystudio/gui/editor/prefab/AnimDynamicsGizmo.java",
     "    public static Matrix4f chainFrame(AnimationBlueprintComponent component, ESObject owner) {\n"
     "        return new Matrix4f();\n"
     "    }",
     "    public static Matrix4f chainFrame(AnimationBlueprintComponent component, ESObject owner) {\n"
     "        ESObject rig = component.rootBone().resolve(owner.root());\n"
     "        return rig == null ? new Matrix4f() : new Matrix4f(owner.transform().localToWorld())\n"
     "                .invert().mul(rig.transform().localToWorld());\n"
     "    }"),
]

# Mutations only the running client can judge: the wiring between a component, a pose source, a
# frame and a rig's scale. One scenario run each (~2 min).
#
#     python tools/mutate_animdynamics.py --uitest
UITEST_MUTATIONS = [
    ("the node never writes the solver's answer back into the pose",
     CORE + "AnimDynamicsSim.java",
     "        chain.writeLocal(skeleton, model, local);",
     "        ;"),

    # ⚠️ The bug this is here for was real: writeInto edits a MODEL pose, which a node hands to
    # nobody, so the chain simulated perfectly into a scratch and the tail did whatever the animation
    # said. Every counter was green.
    ("the chain is written into a model pose the node hands to nobody",
     CORE + "AnimDynamicsSim.java",
     "        chain.writeLocal(skeleton, model, local);",
     "        chain.writeInto(skeleton, model, local);"),

    ("the graph half never runs, so the pose is the animation's alone",
     NODES + "AnimDynamicsNode.java",
     "        boolean applied = s.sim.apply(s.deltaSeconds, skeleton, s.model, out,\n"
     "                rootBone, tipBone, settings, sphericalLimits, planarLimits);",
     "        boolean applied = s.alpha > 0f;"),

    ("Alpha is ignored, so the chain runs however far it is turned down",
     NODES + "AnimDynamicsNode.java",
     "        if (s.alpha <= RELEVANCY_EPS || !(s.deltaSeconds > 0f)) {",
     "        if (false) {"),

    # ⚠️ Labels are printed to a console this machine decodes as cp1252, so they must stay ASCII.
    # A warning sign in this one crashed the sweep inside `print` — after the restore, luckily, so
    # nothing was left mutated, but the run was lost and the reason looked nothing like the cause.
    ("the game-thread half never measures the rig, so the tail hangs still",
     RUNTIME + "prefab/AnimationBlueprintComponent.java",
     "        preUpdateAnimDynamicss(running ? deltaSeconds : 0f);",
     "        ;"),

]

# ⚠️ Tried and REMOVED, because they are no longer distinguishable rather than because they are
# covered: "the authored lengths are not converted into the rig's model units" (copyScaledInto ->
# copyInto) and "a limit sphere is placed in authored blocks rather than model units". Both multiply
# by `modelUnitsPerBlock`, and on any rig the importer fitted that factor is exactly **1** — the
# model space IS blocks now (see ImportSettings.fitHeight). The conversions are still live code for a
# rig an author has scaled by hand and for a mount with FIT_HOST, and nothing this suite can spawn
# has either. Leaving them in the table would have printed two survivors for ever; leaving them in
# and lowering the bar would have been worse.
#
# ⚠️⚠️ A KNOWN GAP, written down rather than papered over: dropping `tree.hostToWorld` from
# `AnimationBlueprintComponent.preUpdateAnimDynamicss` — so the chain never learns the body is moving
# — survives everything here. It was tried. The walk cycle swings the fox's tail hard enough on its
# own that "the tail is a long way from where the animation put it", and even "most of that is
# sideways rather than sag", stay true with the travel injection gone. Telling the two apart needs a
# rig whose animation does NOT move the chain while the body does, which is a fixture this library
# does not have; a JUnit test cannot reach it either, because what is being dropped is the component
# composing an entity's matrix. The behaviour it protects is real (doc 29) — it is the difference
# between a tail that trails a running fox and one that hangs straight down — so this is a gap in
# the tests and not a sign the code is unnecessary.

# ⚠️ Tried and removed: "a disabled physics bone keeps bending bones", which deletes the
# `if (!isActive()) return;` at the top of `applyToPose`. It survives, and it survives because it is
# **unreachable**: switching a component off fires `onDisable`, which takes it off the pose source's
# modifier list, so `applyToPose` is never called on a disabled component in the first place. The
# guard is a second lock on a door that is already bolted, and no test can tell it is there. Kept in
# the source because the registration is the kind of thing a later change breaks quietly; recorded
# here so the next sweep does not spend a run rediscovering that it cannot be killed.


def run_uitest(scenario="es_anim_dynamics"):
    """One run of a physics-bone scenario.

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
    elif "--ride" in sys.argv:
        main_ride(only)
    elif "--gametest" in sys.argv:
        main_gametest(only)
    else:
        main(only)
