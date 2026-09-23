"""Mutation check for the mover's blackboard — R8.

Unreal's `UMoverBlackboard` (a named cache the modes leave for each other, forgotten on a rollback),
its `LastFloorResult` — written by walking and by a landing, forgotten by falling, flying and a
teleport — its `LastModeChangeRecord`, and `TryGetFloorCheckHitResult`.

    python tools/mutate_blackboard.py

⚠️ A stale floor reads exactly like a real one, so most of these entries are about who FORGETS it.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
BOARD = CORE + "MoverBlackboard.java"
SOLVER = CORE + "MoveSolver.java"
PREDICTOR = CORE + "MovePredictor.java"
MODES = CORE + "modes/"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
CHARACTER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/CharacterMovementComponent.java"

CORE_TESTS = "*BlackboardTest*"
MOVER_TESTS = "*MoverBlackboardTest*"

FORGET = "        env.blackboard.invalidate(CommonBlackboard.LAST_FLOOR_RESULT);\n"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the board ----
    (CORE_TESTS,
     "a value of another type is handed out as this one",
     BOARD,
     "        return type.isInstance(found) ? type.cast(found) : null;",
     "        return (T) found;"),

    (CORE_TESTS,
     "invalidating for a reason forgets nothing",
     BOARD,
     "    public void invalidate(InvalidationReason reason) {\n        objects.clear();",
     "    public void invalidate(InvalidationReason reason) {"),

    (CORE_TESTS,
     "getOrAdd makes a new one every time, so every walking tick allocates",
     BOARD,
     "        T found = tryGet(name, type);\n        if (found == null) {",
     "        T found = null;\n        if (found == null) {"),

    # ---- who writes the floor, who forgets it ----
    (CORE_TESTS,
     "walking never leaves the floor it stands on",
     MODES + "WalkingMode.java",
     "            env.blackboard.getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class,\n"
     "                    FloorCheckResult::new).standingOn(legs.groundNormal, state.locationX(),\n"
     "                    state.locationY(), state.locationZ());\n"
     "            return;",
     "            return;"),

    (CORE_TESTS,
     "walking off the edge keeps the floor it left",
     MODES + "WalkingMode.java",
     "        legs.grounded = false;\n" + FORGET,
     "        legs.grounded = false;\n"),

    (CORE_TESTS,
     "falling keeps the floor",
     MODES + "FallingMode.java",
     FORGET,
     ""),

    (CORE_TESTS,
     "a landing leaves no floor",
     MODES + "FallingMode.java",
     "            env.blackboard.getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class,\n"
     "                    FloorCheckResult::new).standingOn(legs.groundNormal, state.locationX(),\n"
     "                    state.locationY(), state.locationZ());\n",
     ""),

    (CORE_TESTS, "flying keeps the floor", MODES + "FlyingMode.java", FORGET, ""),
    (CORE_TESTS, "swimming keeps the floor", MODES + "SwimmingMode.java", FORGET, ""),
    (CORE_TESTS, "climbing keeps the floor", MODES + "ClimbingMode.java", FORGET, ""),
    (CORE_TESTS, "gliding keeps the floor", MODES + "GlidingMode.java", FORGET, ""),

    # ---- the last change of mode ----
    (CORE_TESTS,
     "a change of mode is not recorded",
     SOLVER,
     "        recordModeChange(env.blackboard, next, previous, tick);\n",
     ""),

    (CORE_TESTS,
     "the record has the two modes the wrong way round",
     SOLVER,
     "                ModeChangeRecord::new).set(to, from, tick);",
     "                ModeChangeRecord::new).set(from, to, tick);"),

    (CORE_TESTS,
     "a prediction writes into the live board",
     PREDICTOR,
     "            MoveSolver.step(scratch.state, scratch.input, scratch.env, scratch.derived, modes,",
     "            MoveSolver.step(scratch.state, scratch.input, env, scratch.derived, modes,"),

    # ---- the mover ----
    (MOVER_TESTS,
     "a correction keeps the board",
     MOVER,
     "        env.blackboard.invalidate(com.lowdragmc.entitystudio.core.movement.MoverBlackboard\n"
     "                .InvalidationReason.ROLLBACK);\n",
     ""),

    (MOVER_TESTS,
     "a teleport keeps the floor it left",
     MOVER,
     "                    env.blackboard.invalidate(\n"
     "                            com.lowdragmc.entitystudio.core.movement.CommonBlackboard.LAST_FLOOR_RESULT);\n",
     ""),

    (MOVER_TESTS,
     "a mode an effect set is not recorded",
     MOVER,
     "            MoveSolver.recordModeChange(env.blackboard, state.modeId, wasMode, input.tick);\n",
     ""),

    (MOVER_TESTS,
     "the floor is never copied out",
     CHARACTER,
     "        out.copyFrom(found);\n",
     ""),
]

# (label, path, old, new) — a real body on real blocks
GAMETEST_MUTATIONS = [
    ("walking never leaves the floor it stands on",
     MODES + "WalkingMode.java",
     "            env.blackboard.getOrAdd(CommonBlackboard.LAST_FLOOR_RESULT, FloorCheckResult.class,\n"
     "                    FloorCheckResult::new).standingOn(legs.groundNormal, state.locationX(),\n"
     "                    state.locationY(), state.locationZ());\n"
     "            return;",
     "            return;"),

    ("falling keeps the floor it jumped from",
     MODES + "FallingMode.java",
     FORGET,
     ""),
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
