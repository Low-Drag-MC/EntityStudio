"""Mutation check for trajectory prediction — Unreal's GetPredictedTrajectory.

There is almost no code here, which is the point: `MoveSolver.step` is already a pure function whose
only way out is a `MoveExecutor`, so predicting is the REAL simulation handed a copy of the state
and an executor that touches no world. What can still go wrong is the handful of things around that
— the copy, the derived settings, the accumulation, and the reading.

    python tools/mutate_predict.py             # the JUnit table
    python tools/mutate_predict.py --gametest  # the GameTest table (one full run per entry)

⚠️ The one to look at first is "the state is stepped in place": it turns "predict where I am going"
into "teleport me there", and nothing about the numbers would look wrong — every sample would be
correct, and the body would have moved.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

PREDICTOR = "src/main/java/com/lowdragmc/entitystudio/core/movement/MovePredictor.java"
TRAJECTORY = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveTrajectory.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

# (suites, label, path, old, new)
MUTATIONS = [
    # ⚠️⚠️⚠️ Asking a body where it is going moves it there. ⚠️ The first version of this entry
    # wrote the copy's velocity back onto the caller immediately after the copy — which is the same
    # value, so it was an equivalent mutation and SURVIVED. Step the caller's own state instead.
    ("*MovePredictorTest*",
     "the state is stepped in place, so asking the question moves the body",
     PREDICTOR,
     "            MoveSolver.step(scratch.state, scratch.input, scratch.env, scratch.derived, modes,",
     "            MoveSolver.step(state, scratch.input, scratch.env, scratch.derived, modes,"),

    ("*MovePredictorTest*",
     "the prediction runs on the author's settings, so a slowed body is predicted at full speed",
     PREDICTOR,
     "        scratch.state.modifiers.deriveSettings(settings, scratch.derived, scratch.state);",
     ""),

    ("*MovePredictorTest*",
     "each sample is the step rather than the total, so the path collapses to one stride",
     PREDICTOR,
     "                scratch.taken.add(scratch.executor.moved);\n"
     "                scratch.executor.moved.zero();",
     "                scratch.taken.set(scratch.executor.moved);\n"
     "                scratch.executor.moved.zero();"),

    ("*MovePredictorTest*",
     "the running total is never cleared between calls, so the second answer starts where the first ended",
     PREDICTOR,
     "        scratch.taken.zero();\n        scratch.executor.reset();",
     ""),

    ("*MovePredictorTest*",
     "the executor reports ground contact it cannot possibly know about",
     PREDICTOR,
     "            out.reset();\n            out.moved.set(delta);\n            moved.add(delta);",
     "            out.reset();\n            out.moved.set(delta);\n            out.onGround = true;\n"
     "            moved.add(delta);"),

    ("*MovePredictorTest*",
     "a sample is timed from zero rather than from the step it ends",
     PREDICTOR,
     "            if (!out.add(dt * (i + 1), scratch.taken,",
     "            if (!out.add(dt * i, scratch.taken,"),

    ("*MovePredictorTest*",
     "a full trajectory keeps overwriting its last sample instead of stopping",
     TRAJECTORY,
     "        if (count >= offsets.length) {\n            return false;\n        }",
     "        if (count >= offsets.length) {\n            count = offsets.length - 1;\n        }"),

    ("*MovePredictorTest*",
     "reading past the end extrapolates instead of clamping",
     TRAJECTORY,
     "        return out.set(offsets[count - 1]);",
     "        return out.set(offsets[count - 1]).mul(2f);"),

    ("*MovePredictorTest*",
     "reading before the start is not clamped either",
     TRAJECTORY,
     "        if (seconds <= times[0]) {\n            return out.set(offsets[0]);\n        }",
     "        if (seconds <= times[0]) {\n            return out.set(0f);\n        }"),

    ("*MovePredictorTest*",
     "an interpolated read takes the sample before rather than between",
     TRAJECTORY,
     "                return offsets[i - 1].lerp(offsets[i], t, out);",
     "                return out.set(offsets[i - 1]);"),
]

GAMETEST_MUTATIONS = [
    ("the trajectory is rebuilt every call, so nothing a caller read stays readable",
     MOVER,
     "        MovePredictor.predict(state, pending, env, settings, modes(), dt, wanted, predictScratch,\n"
     "                trajectory);",
     ""),

    ("the prediction runs from a fresh state rather than this body's",
     MOVER,
     "        MovePredictor.predict(state, pending, env, settings, modes(), dt, wanted, predictScratch,\n"
     "                trajectory);",
     "        MovePredictor.predict(new com.lowdragmc.entitystudio.core.movement.MoveState(),\n"
     "                pending, env, settings, modes(), dt, wanted, predictScratch, trajectory);"),

    ("every mode counts as grounded, so 'will it have landed' is always yes",
     MOVER,
     "        return mode != null && mode.hasGameplayTag(MoverTags.IS_ON_GROUND, true);",
     "        return mode != null;"),

    ("the trajectory is sized to what was asked and never grown, so a bigger ask is silently truncated",
     MOVER,
     "        if (trajectory == null || trajectory.capacity() < wanted) {",
     "        if (trajectory == null) {"),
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
