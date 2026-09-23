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
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

TESTS = "*GravityTest*"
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
     "the mixer's vertical is always the world's",
     SOLVER,
     "mixer.mixProposedMoves(scratch.layered, env.up, scratch.slice.dt, settings,",
     "mixer.mixProposedMoves(scratch.layered, new org.joml.Vector3f(0f, 1f, 0f),"
     " scratch.slice.dt, settings,"),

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

    # ---- the effects ----
    (TESTS,
     "the gravity effect says nothing changed",
     SET_GRAVITY,
     "        return state.gravity.setGravity(override, gravity);",
     "        state.gravity.setGravity(override, gravity);\n        return false;"),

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
     "        return state.gravity.setUp(override, up);",
     "        return false;"),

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
