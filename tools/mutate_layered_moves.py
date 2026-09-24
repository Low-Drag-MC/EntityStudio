"""Mutation check for Unreal's remaining shipped layered moves — MoveTo, MoveToDynamic,
RadialImpulse and Launch — and the curves and entity lookup they read.

    python tools/mutate_layered_moves.py
    python tools/mutate_layered_moves.py --gametest
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

LAYERED = "src/main/java/com/lowdragmc/entitystudio/core/movement/layered/"
MOVE_TO = LAYERED + "MoveToMove.java"
MOVE_TO_DYNAMIC = LAYERED + "MoveToDynamicMove.java"
RADIAL = LAYERED + "RadialImpulseMove.java"
LAUNCH = LAYERED + "LaunchMove.java"
JUMP_TO = LAYERED + "JumpToMove.java"
VECTOR_CURVE = LAYERED + "VectorCurve.java"
REGISTRY = LAYERED + "LayeredMoves.java"
BLEND_CURVE = "src/main/java/com/lowdragmc/entitystudio/core/blend/BlendCurve.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

MOVES_TESTS = "*UeBasicLayeredMovesTest*"
BOOTSTRAP_TESTS = "*LayeredMovesBootstrapTest*"
JUMP_TESTS = "*JumpMovesTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- MoveTo ----
    (MOVES_TESTS,
     "a move to aims at the start of the tick, as Unreal's does, and ends a tick short",
     MOVE_TO,
     "        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);",
     "        pointAt(Math.min(1f, elapsed / duration), aim);"),

    (MOVES_TESTS,
     "a move to of an odd length runs past its target",
     MOVE_TO,
     "        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);",
     "        pointAt((elapsed + input.dt) / duration, aim);"),

    (MOVES_TESTS,
     "a capped move to is never capped",
     MOVE_TO,
     "            if (speed > expectedSpeed + ERROR_ALLOWANCE) {",
     "            if (false) {"),

    (MOVES_TESTS,
     "the cap measures the pace from where the body is rather than where the line was",
     MOVE_TO,
     "            pointAt(Math.min(1f, elapsed / duration), expected);",
     "            expected.set(state.locationX(), state.locationY(), state.locationZ());"),

    (MOVES_TESTS,
     "a move to ignores its time mapping",
     MOVE_TO,
     "        float along = timeMapping == null ? timeFraction : timeMapping.valueAcross(timeFraction);",
     "        float along = timeFraction;"),

    (MOVES_TESTS,
     "a move to ignores its path offset",
     MOVE_TO,
     "            dest.add(offset.x, offset.y, offset.z);",
     ""),

    (MOVES_TESTS,
     "a path offset is not turned into the line's frame",
     MOVE_TO,
     "            LinearVelocityMove.rotateToWorld(offset,\n"
     "                    Orientation.yawOf((float) (target.x - start.x), (float) (target.z - start.z)));\n",
     ""),

    (MOVES_TESTS,
     "a move to proposes in the world's frame",
     MOVE_TO,
     "        out.velocity.set((float) vx, (float) vy, (float) vz);\n"
     "        // proposed in the body's frame, as a move is asked inside the solver (doc 43)\n"
     "        MovementUtils.worldToLocal(env.up, out.velocity);",
     "        out.velocity.set((float) vx, (float) vy, (float) vz);"),

    (MOVES_TESTS,
     "the cap flag is lost on the wire",
     MOVE_TO,
     "        restrictSpeedToExpected = in.bool();",
     "        restrictSpeedToExpected = !in.bool();"),

    (MOVES_TESTS,
     "a copy is left without the target",
     MOVE_TO,
     "        into.target.set(target);\n",
     ""),

    # ---- MoveToDynamic ----
    (MOVES_TESTS,
     "the followed entity is never asked where it is",
     MOVE_TO_DYNAMIC,
     "            env.entities.locate(locationEntity, target);\n",
     ""),

    (MOVES_TESTS,
     "the followed entity is lost on the wire",
     MOVE_TO_DYNAMIC,
     "        out.i32(locationEntity);",
     "        out.i32(EntityLocator.NONE);"),

    # ---- RadialImpulse ----
    (MOVES_TESTS,
     "a radial impulse reaches past its radius",
     RADIAL,
     "        if (!(distance < radius)) {",
     "        if (false) {"),

    (MOVES_TESTS,
     "a push pulls",
     RADIAL,
     "(push ? -strength : strength)",
     "(push ? strength : -strength)"),

    (MOVES_TESTS,
     "a radial impulse ignores its distance falloff",
     RADIAL,
     "            factor -= 1f - distanceFalloff.valueAt(clamp01((float) (distance / radius)));\n",
     ""),

    (MOVES_TESTS,
     "a radial impulse ignores its time curve",
     RADIAL,
     "            factor -= 1f - magnitudeOverTime.valueAt(clamp01(elapsed / duration));\n",
     ""),

    (MOVES_TESTS,
     "what the curves leave is not clamped, so a push can become a pull",
     RADIAL,
     "        float strength = magnitude * clamp01(factor);",
     "        float strength = magnitude * factor;"),

    (MOVES_TESTS,
     "a radial impulse that should keep to the ground does not",
     RADIAL,
     "            out.velocity.y = 0f;\n",
     ""),

    (MOVES_TESTS,
     "a radial impulse keeps the world's ground rather than the body's",
     RADIAL,
     "        MovementUtils.worldToLocal(env.up, out.velocity);\n",
     ""),

    (MOVES_TESTS,
     "a fixed direction is ignored",
     RADIAL,
     "        if (useFixedWorldDirection) {",
     "        if (false) {"),

    (MOVES_TESTS,
     "an entity centre is never asked where it is",
     RADIAL,
     "            env.entities.locate(locationEntity, centre);\n",
     ""),

    # ---- Launch ----
    (MOVES_TESTS,
     "a launch never asks for its mode",
     LAUNCH,
     "            out.requestMode(forceMovementMode, 0f);\n",
     ""),

    (MOVES_TESTS,
     "a launch proposes in the world's frame",
     LAUNCH,
     "        MovementUtils.worldToLocal(env.up, out.velocity);\n",
     ""),

    (MOVES_TESTS,
     "a launch's mode is lost on the wire",
     LAUNCH,
     "        out.bool(!forceMovementMode.isEmpty());",
     "        out.bool(false);"),

    # ---- the curves ----
    (MOVES_TESTS,
     "a move's float curve is clamped like a blend's",
     BLEND_CURVE,
     "        return Float.isNaN(out[0]) ? 0f : out[0];",
     "        return Float.isNaN(out[0]) ? 0f : Math.max(0f, Math.min(1f, out[0]));"),

    (MOVES_TESTS,
     "a vector curve takes any size it is told, off a wire too",
     VECTOR_CURVE,
     "        return keys >= 1 && keys <= MAX_KEYS;",
     "        return keys >= 1;"),

    # ---- JumpTo reads its curves as drawn ----
    (JUMP_TESTS,
     "a jump to reads its height profile through a blend's clamp",
     JUMP_TO,
     "            profile = heightProfile.valueAcross(fraction);",
     "            profile = heightProfile.apply(fraction);"),

    (JUMP_TESTS,
     "a jump to reads its pace through a blend's clamp",
     JUMP_TO,
     "        return timeMapping == null ? fraction : timeMapping.valueAcross(fraction);",
     "        return timeMapping == null ? fraction : timeMapping.apply(fraction);"),

    # ---- the registry ----
    (BOOTSTRAP_TESTS,
     "a new kind is left out of the bootstrap",
     REGISTRY,
     "        touch(LaunchMove.TYPE);\n",
     ""),
]

# (label, path, old, new) — a real mover, a real level, a real entity to follow
GAMETEST_MUTATIONS = [
    ("the mover's environment has nobody to ask where an entity is",
     MOVER,
     "        env.entities = entityLocator;\n",
     ""),

    ("the mover's lookup never finds the entity",
     MOVER,
     "        if (found == null) {\n            return false;\n        }\n        dest.set(found.getX()",
     "        if (true) {\n            return false;\n        }\n        dest.set(found.getX()"),

    ("a move to aims at the start of the tick on a real body too",
     MOVE_TO,
     "        pointAt(Math.min(1f, (elapsed + input.dt) / duration), aim);",
     "        pointAt(Math.min(1f, elapsed / duration), aim);"),

    # ⚠️ Not here: "a launch never asks for its mode". On a real body our walking mode leaves the ground
    # by itself under a launch big enough to see, so the forced mode changes nothing a GameTest can
    # read — it survived, for that reason. The request is the unit table's entry, and the solver taking
    # a layered move's preferred mode up before the mode runs is the R6 preferred-mode tests'.
]

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        main(only)
