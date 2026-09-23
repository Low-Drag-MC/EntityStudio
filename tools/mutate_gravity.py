"""Mutation check for gravity and up — R9 (doc 43).

Unreal's rules for resolving a body's gravity and up (`MoverComponent.cpp:2257-2300`), kept in the
state (so replayed, saved and sent), changed by two instant effects, resolved into the environment at
the top of every step, and handed to the mixer.

    python tools/mutate_gravity.py
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
OVERRIDES = CORE + "GravityOverrides.java"
STATE = CORE + "MoveState.java"
SOLVER = CORE + "MoveSolver.java"
UTILS = CORE + "MovementUtils.java"
SET_GRAVITY = CORE + "instant/SetGravityEffect.java"
SET_UP = CORE + "instant/SetUpDirectionEffect.java"
INTENT = CORE + "MoveIntent.java"
GRAPH = CORE + "graph/MoveGraphContext.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

# ⚠️ both: "*GravityTest*" does not match GravityFrameTest, and the first sweep of the R9.2 entries
# ran without it — ten survivors that were the pattern, not the tests
TESTS = ["*GravityTest*", "*GravityFrameTest*", "*GravityModesTest*"]
MOVER_TESTS = "*MoverGravityTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- Unreal's rules ----
    (TESTS,
     "up does not follow gravity",
     OVERRIDES,
     "        return MovementUtils.upFromGravity(gravityAcceleration(worldMagnitude, dest), dest);",
     "        return dest.set(0f, 1f, 0f);"),

    (TESTS,
     "a zero gravity override is ignored",
     OVERRIDES,
     "        return hasGravity ? dest.set(gravity) : dest.set(0f, -worldMagnitude, 0f);",
     "        return hasGravity && gravity.lengthSquared() > 0f ? dest.set(gravity)"
     " : dest.set(0f, -worldMagnitude, 0f);"),

    (TESTS,
     "a zero up keeps the override",
     OVERRIDES,
     "        if (!override || direction.lengthSquared() < 1e-12f) {",
     "        if (!override) {"),

    (TESTS,
     "up is not normalised",
     OVERRIDES,
     "        float length = Math.abs(lengthSq - 1f) < 1e-6f ? 1f : (float) Math.sqrt(lengthSq);",
     "        float length = 1f;"),

    (TESTS,
     "a unit up is normalised again, so it does not survive the wire",
     OVERRIDES,
     "        float length = Math.abs(lengthSq - 1f) < 1e-6f ? 1f : (float) Math.sqrt(lengthSq);",
     "        float length = (float) Math.sqrt(lengthSq);"),

    (TESTS,
     "a NaN gravity is taken",
     OVERRIDES,
     "        if (!accel.isFinite()) {\n            return false;",
     "        if (false) {\n            return false;"),

    (TESTS,
     "an infinite up is taken",
     OVERRIDES,
     "        if (!direction.isFinite()) {\n            return false;",
     "        if (false) {\n            return false;"),

    (TESTS,
     "clearing keeps the override",
     OVERRIDES,
     "            boolean changed = hasGravity;\n            hasGravity = false;",
     "            boolean changed = hasGravity;"),

    (TESTS,
     "the same override again says it changed something",
     OVERRIDES,
     "        boolean changed = !hasGravity || !gravity.equals(accel);",
     "        boolean changed = true;"),

    (TESTS,
     "two different overrides match",
     OVERRIDES,
     "        return hasGravity == other.hasGravity && gravity.equals(other.gravity)\n"
     "                && hasUp == other.hasUp && up.equals(other.up);",
     "        return hasGravity == other.hasGravity && hasUp == other.hasUp;"),

    (TESTS,
     "the up override is not sent",
     OVERRIDES,
     "        out.bool(hasUp);\n        if (hasUp) {",
     "        out.bool(false);\n        if (false) {"),

    # ---- in the state ----
    (TESTS,
     "a snapshot drops the overrides",
     STATE,
     "        gravity.copyFrom(other.gravity);\n",
     ""),

    (TESTS,
     "states with different gravity match",
     STATE,
     "        if (!gravity.matches(other.gravity)) {\n            return false;\n        }\n",
     ""),

    # ---- resolved for the step ----
    (TESTS,
     "the step never resolves up",
     SOLVER,
     "        env.resolveGravity(state.gravity);\n",
     ""),

    (TESTS,
     "straight down is no turn at all",
     UTILS,
     "            return up.y() >= 0f ? dest.identity() : dest.set(1f, 0f, 0f, 0f);   // a half turn about x",
     "            return dest.identity();"),

    (TESTS,
     "the turn is by the whole angle rather than half of it",
     UTILS,
     "        double half = Math.atan2(sin, up.y()) * 0.5;",
     "        double half = Math.atan2(sin, up.y());"),

    # ---- the modes run in the body's frame (R9.3) ----
    (TESTS,
     "the solver never turns into the body's frame",
     SOLVER,
     "            boolean turned = !MovementUtils.isWorldUp(up);",
     "            boolean turned = false;"),

    (TESTS,
     "the velocity is not turned into the body's frame on the way in",
     SOLVER,
     "            if (turned) {\n                MovementUtils.worldToLocal(up, state.velocity);\n",
     "            if (turned) {\n"),

    (TESTS,
     "the stick stays in the world",
     SOLVER,
     "                MovementUtils.worldToLocal(up, state.velocity);\n"
     "                MovementUtils.worldToLocal(up, scratch.slice.intent);\n            }",
     "                MovementUtils.worldToLocal(up, state.velocity);\n            }"),

    (TESTS,
     "the velocity is left in the body's frame on the way out",
     SOLVER,
     "            // it, for what reads it below\n            intoFrame(state, scratch, up, turned, false);",
     "            // it, for what reads it below\n"),

    (TESTS,
     "the mixer's vertical in the body's frame is the world's up",
     SOLVER,
     "                mixer.mixProposedMoves(scratch.layered, LOCAL_UP, scratch.slice.dt, settings,",
     "                mixer.mixProposedMoves(scratch.layered, env.up, scratch.slice.dt, settings,"),

    (TESTS,
     "a platform's carry is taken as the body's",
     SOLVER,
     "scratch.proposed.delta.add(MovementUtils.worldToLocal(up, scratch.carry.set(env.baseCarry)));",
     "scratch.proposed.delta.add(env.baseCarry);"),

    (TESTS,
     "the last word is had in the body's frame",
     SOLVER,
     "                intoFrame(state, scratch, up, turned, false);\n"
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);",
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);"),

    (TESTS,
     "the sweep takes the body's frame for the world",
     SOLVER,
     "            inner.sweep(MovementUtils.localToWorld(up, world.set(delta)), out);",
     "            inner.sweep(world.set(delta), out);"),

    (TESTS,
     "what moved is left in the world",
     SOLVER,
     "            MovementUtils.worldToLocal(up, out.moved);\n",
     ""),

    (TESTS,
     "a world push is taken as the body's",
     CORE + "layered/LinearVelocityMove.java",
     "            com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(env.up, out.velocity);",
     ""),

    (TESTS,
     "a dash on a wall commits to the body's frame as if it were the world",
     CORE + "layered/LinearVelocityMove.java",
     "            com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(\n"
     "                    state.up(new Vector3f()), velocity);",
     ""),

    (TESTS,
     "a jump on a wall goes up the world",
     CORE + "instant/JumpImpulseEffect.java",
     "        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {",
     "        if (true) {"),

    (TESTS,
     "an overridden gravity pulls with the world's strength",
     CORE + "MoveEnv.java",
     "        if (!overridden) {\n            return velocityY <= 0f ? descentGravity : gravity;",
     "        if (true) {\n            return velocityY <= 0f ? descentGravity : gravity;"),

    (TESTS,
     "slow falling does not cap an overridden gravity",
     CORE + "MoveEnv.java",
     "        descentPull = descentGravity < gravity ? Math.min(pull, descentGravity) : pull;",
     "        descentPull = pull;"),

    (TESTS,
     "the pull is the whole gravity rather than its part along up",
     CORE + "MoveEnv.java",
     "        pull = -gravityAcceleration.dot(up);",
     "        pull = gravityAcceleration.length();"),

    # ---- the effects ----
    (TESTS,
     "the gravity effect says nothing changed",
     SET_GRAVITY,
     "        return state.keepingFacing(() -> state.gravity.setGravity(override, gravity));",
     "        state.gravity.setGravity(override, gravity);\n        return false;"),

    (TESTS,
     "turning gravity spins the body round",
     SET_GRAVITY,
     "        return state.keepingFacing(() -> state.gravity.setGravity(override, gravity));",
     "        return state.gravity.setGravity(override, gravity);"),

    (TESTS,
     "the gravity effect's copy shares its vector",
     SET_GRAVITY,
     "        copy.gravity.set(gravity);",
     "        copy.gravity.set(0f, 0f, 0f);"),

    (TESTS,
     "the gravity effect does not cross the wire",
     SET_GRAVITY,
     "        override = in.bool();\n        gravity.set(in.f32(), in.f32(), in.f32());",
     "        in.bool();\n        in.f32();\n        in.f32();\n        in.f32();"),

    (TESTS,
     "the up effect overrides nothing",
     SET_UP,
     "        return state.keepingFacing(() -> state.gravity.setUp(override, up));",
     "        return false;"),

    (TESTS,
     "turning up spins the body round",
     SET_UP,
     "        return state.keepingFacing(() -> state.gravity.setUp(override, up));",
     "        return state.gravity.setUp(override, up);"),

    # ---- the angles are the body's own (R9.2) ----
    (TESTS,
     "turning up keeps the angles as they were",
     STATE,
     "            yaw = angles.x;\n            pitch = angles.y;\n            roll = angles.z;\n",
     ""),

    (TESTS,
     "the world orientation is the angles alone",
     STATE,
     "        return dest.premul(worldToGravity(new org.joml.Quaternionf()));",
     "        return dest;"),

    (TESTS,
     "the facing asked for is not turned into the body's frame",
     UTILS,
     "            Vector3f direction = worldToLocal(up, SCRATCH_V.get().set(input.orientationIntent));",
     "            Vector3f direction = SCRATCH_V.get().set(input.orientationIntent);"),

    (TESTS,
     "a request's push stays in the body's frame",
     INTENT,
     "            mover.addInputVector(MovementUtils.localToWorld(up, push));",
     "            mover.addInputVector(push);"),

    (TESTS,
     "a request's facing stays in the body's frame",
     INTENT,
     "        mover.setOrientationIntent(MovementUtils.localToWorld(up, facing));",
     "        mover.setOrientationIntent(facing);"),

    (TESTS,
     "a request's velocity stays in the body's frame",
     INTENT,
     "            mover.setVelocityInput(MovementUtils.localToWorld(up, velocity));",
     "            mover.setVelocityInput(velocity);"),

    (TESTS,
     "local to world turns the wrong way",
     UTILS,
     "        return isWorldUp(up) ? v : worldToGravity(up, SCRATCH_Q.get()).transform(v);",
     "        return isWorldUp(up) ? v : worldToGravity(up, SCRATCH_Q.get()).conjugate().transform(v);"),

    # ---- the mover ----
    (MOVER_TESTS,
     "the mover's gravity ignores the override",
     MOVER,
     "        return state.gravity.gravityAcceleration(env.gravity, dest);",
     "        return dest.set(0f, -env.gravity, 0f);"),

    (MOVER_TESTS,
     "the mover's up ignores the override",
     MOVER,
     "        return state.gravity.upDirection(env.gravity, dest);",
     "        return dest.set(0f, 1f, 0f);"),

    (MOVER_TESTS,
     "the inverse transform is the same one",
     MOVER,
     "        return worldToGravity(dest).conjugate();",
     "        return worldToGravity(dest);"),
]

GAMETEST_MUTATIONS = []

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        main(only)
