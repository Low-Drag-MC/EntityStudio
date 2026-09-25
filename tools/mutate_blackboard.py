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

ROLLBACK = CORE + "RollbackBlackboard.java"
REPLAY = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/ReplayBackend.java"

CORE_TESTS = "*BlackboardTest*"
MOVER_TESTS = "*MoverBlackboardTest*"
ROLLBACK_TESTS = "*RollbackBlackboardTest*"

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
     "        recordModeChange(env.rollbackBlackboard, state.modeId, from, tick);\n",
     ""),

    (CORE_TESTS,
     "the change is recorded only after the mode is entered, so it cannot read what brought it",
     SOLVER,
     "        recordModeChange(env.rollbackBlackboard, state.modeId, from, tick);\n"
     "        MovementMode entering = modes.get(state.modeId);\n"
     "        if (entering != null) {\n"
     "            entering.onEnter(state, from, env);\n"
     "        }\n",
     "        MovementMode entering = modes.get(state.modeId);\n"
     "        if (entering != null) {\n"
     "            entering.onEnter(state, from, env);\n"
     "        }\n"
     "        recordModeChange(env.rollbackBlackboard, state.modeId, from, tick);\n"),

    (CORE_TESTS,
     "the record has the two modes the wrong way round",
     SOLVER,
     "new ModeChangeRecord(to, from, tick)",
     "new ModeChangeRecord(from, to, tick)"),

    # ---- the rollback blackboard (R8b) ----
    (ROLLBACK_TESTS,
     "a reader in the past sees a value from its future",
     ROLLBACK,
     "                case FOREVER -> readerFrame >= entryFrame;",
     "                case FOREVER -> true;"),

    (ROLLBACK_TESTS,
     "through-next-frame lasts forever",
     ROLLBACK,
     "case THROUGH_NEXT_FRAME -> readerFrame == entryFrame || readerFrame == entryFrame + 1;",
     "case THROUGH_NEXT_FRAME -> readerFrame >= entryFrame;"),

    (ROLLBACK_TESTS,
     "through-next-frame is gone the next frame",
     ROLLBACK,
     "case THROUGH_NEXT_FRAME -> readerFrame == entryFrame || readerFrame == entryFrame + 1;",
     "case THROUGH_NEXT_FRAME -> readerFrame == entryFrame;"),

    (ROLLBACK_TESTS,
     "current-frame-only lasts forever",
     ROLLBACK,
     "case CURRENT_FRAME_ONLY -> readerFrame == entryFrame;",
     "case CURRENT_FRAME_ONLY -> readerFrame >= entryFrame;"),

    (ROLLBACK_TESTS,
     "a rollback keeps what the frame it rewinds to wrote",
     ROLLBACK,
     "frame != NO_FRAME && frame < newPendingFrame",
     "frame != NO_FRAME && frame <= newPendingFrame"),

    (ROLLBACK_TESTS,
     "a rollback past the history leaves the newest value standing",
     ROLLBACK,
     "            frames[externalIdx & mask] = NO_FRAME;   // the stamp only, as Unreal's: that is what reads ask\n",
     ""),

    (ROLLBACK_TESTS,
     "an entry that ignores rollbacks is rolled back anyway",
     ROLLBACK,
     "            if (settings.rollback == RollbackPolicy.IGNORE_ROLLBACK) {\n                return;",
     "            if (settings.rollback == RollbackPolicy.IGNORE_ROLLBACK) {\n                ;"),

    (ROLLBACK_TESTS,
     "a frame's writes never become visible",
     ROLLBACK,
     "            entry.externalIdx = entry.internalIdx;\n",
     ""),

    (ROLLBACK_TESTS,
     "a frame writes over the committed value, so there is no history",
     ROLLBACK,
     "            entry.internalIdx = entry.externalIdx + 1;",
     "            entry.internalIdx = entry.externalIdx;"),

    (ROLLBACK_TESTS,
     "the world goes on reading as of no frame at all",
     ROLLBACK,
     "        currentFrame = inProgressFrame;\n",
     ""),

    (ROLLBACK_TESTS,
     "after a rollback the world still reads as of the frame it rewound from",
     ROLLBACK,
     "        currentFrame = inProgressFrame = newPendingFrame;\n",
     "        inProgressFrame = newPendingFrame;\n"),

    (ROLLBACK_TESTS,
     "a prediction writes into the committed value",
     ROLLBACK,
     "            entry.predictiveValue = value;\n            entry.predictiveFrame = inProgressFrame;",
     "            entry.write(entry.externalIdx, value, currentFrame);"),

    (ROLLBACK_TESTS,
     "a prediction reads the committed value over its own",
     ROLLBACK,
     "            if (entry.predictiveFrame != NO_FRAME) {",
     "            if (false) {"),

    (ROLLBACK_TESTS,
     "a prediction's value outlives it",
     ROLLBACK,
     "            entry.clearPrediction();\n",
     ""),

    (ROLLBACK_TESTS,
     "a restart keeps the values",
     ROLLBACK,
     "            entry.clear();\n",
     ""),

    (ROLLBACK_TESTS,
     "a buffer is not rounded to a power of two",
     ROLLBACK,
     "            return Integer.highestOneBit(size - 1) << 1;",
     "            return size;"),

    (ROLLBACK_TESTS,
     "the rolling preset keeps Unreal's thirty frames",
     ROLLBACK,
     "SizingPolicy.FIXED_DECLARED_SIZE, 30,",
     "SizingPolicy.FIXED_DECLARED_SIZE, 16,"),

    (CORE_TESTS,
     "a prediction writes into the live rollback board",
     PREDICTOR,
     "                board.beginPredictionFrame();\n",
     ""),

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
     "a mode an effect set is neither entered nor recorded",
     MOVER,
     "        MoveSolver.enterModeAfterWrite(state, modes(), wasMode, reenterModeRequested, env, input.tick);\n",
     ""),

    (MOVER_TESTS,
     "a mode added to a running mover declares its entries on a board that is not the mover's",
     MOVER,
     "        mode.onRegistered(id, env);\n",
     "        mode.onRegistered(id, new com.lowdragmc.entitystudio.core.movement.MoveEnv());\n"),

    (MOVER_TESTS,
     "a mode the table was built with declares its entries on a board that is not the mover's",
     MOVER,
     "                modes.get(id).onRegistered(id, env);",
     "                modes.get(id).onRegistered(id, new com.lowdragmc.entitystudio.core.movement.MoveEnv());"),

    (MOVER_TESTS,
     "the rollback board is stamped a frame late",
     MOVER,
     "        env.rollbackBlackboard.beginSimulationFrame(input.tick);",
     "        env.rollbackBlackboard.beginSimulationFrame(input.tick + 1);"),

    (MOVER_TESTS,
     "a correction does not wind the rollback board back",
     MOVER,
     "        env.rollbackBlackboard.beginRollback(newPendingFrame);",
     "        env.rollbackBlackboard.beginRollback(Integer.MAX_VALUE);"),

    (MOVER_TESTS,
     "a new backend keeps values stamped in the old numbering",
     MOVER,
     "        env.rollbackBlackboard.restart();\n",
     ""),

    (MOVER_TESTS,
     "a new backend keeps everything counted in the old numbering",
     MOVER,
     "        this.backend = Objects.requireNonNull(backend, \"backend\");\n"
     "        restartFrames();\n",
     "        this.backend = Objects.requireNonNull(backend, \"backend\");\n"),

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

    ("a replay winds the rollback board back one frame too few",
     REPLAY,
     "        mover.rollBackTo(frames[index].before, entity, tick);",
     "        mover.rollBackTo(frames[index].before, entity, tick + 1);"),

    ("a correction winds the rollback board back one frame too far",
     REPLAY,
     "        mover.rollBackTo(authoritative, entity, tick + 1);",
     "        mover.rollBackTo(authoritative, entity, tick);"),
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
