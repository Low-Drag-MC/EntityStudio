"""Mutation check for the mover's MovementMixer and ProcessGeneratedMovement — R7.

Unreal's `UMovementMixer` is an object on the mover (`MoverComponent.h:244-246`), replaceable, and
the solver mixes with whichever one the mover has; `BindProcessGeneratedMovement` gives something the
last say over each sub-step's proposal (`MovementModeStateMachine.cpp:393`).

    python tools/mutate_mixer.py

The mixing RULES are covered by tools/mutate_modifier.py's neighbours and by LayeredMoveMixingTest /
MergeRulesTest; this is about the seams — that the mixer and the hook the mover holds are the ones
that run, in its ticks and in its predictions.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
SOLVER = CORE + "MoveSolver.java"
MIXER = CORE + "MovementMixer.java"
LAYERED = CORE + "layered/LayeredMoveGroup.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

CORE_TESTS = ["*MovementMixerTest*", "*MergeRulesTest*", "*LayeredMoveMixingTest*"]
MOVER_TESTS = "*MoverMixerTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the mixer that runs is the mover's ----
    (CORE_TESTS,
     "the solver mixes with a fresh default mixer, not the one it was handed",
     SOLVER,
     "            MovementMixer mixer = scratch.mixer;",
     "            MovementMixer mixer = new MovementMixer();"),

    (MOVER_TESTS,
     "the mover never hands its mixer to the solver",
     MOVER,
     "        scratch.mixer = movementMixer();\n",
     ""),

    (MOVER_TESTS,
     "a subclass's own mixer is ignored",
     MOVER,
     "            movementMixer = createMovementMixer();",
     "            movementMixer = new com.lowdragmc.entitystudio.core.movement.MovementMixer();"),

    (MOVER_TESTS,
     "setting a mixer does nothing",
     MOVER,
     "        this.movementMixer = java.util.Objects.requireNonNull(mixer, \"mixer\");",
     "        java.util.Objects.requireNonNull(mixer, \"mixer\");"),

    (MOVER_TESTS,
     "a prediction mixes and processes with the defaults",
     MOVER,
     "        predictScratch.simulateWith(movementMixer(), processGeneratedMovement);\n",
     ""),

    # ---- what the mixer is handed ----
    (CORE_TESTS,
     "a move's own mix mode is never offered, so every move is additive",
     LAYERED,
     "            scratch.mixMode = move.mixMode;\n",
     ""),

    (CORE_TESTS,
     "a move changing its mix mode for a tick is ignored",
     MIXER,
     "        MoveMixMode mode = moveStep.mixMode;",
     "        MoveMixMode mode = activeMove.mixMode;"),

    (CORE_TESTS,
     "the mixer keeps last round's winner",
     LAYERED,
     "        mixer.resetMixerState();\n",
     ""),

    (CORE_TESTS,
     "the vertical kept is always Y, whichever way is up",
     MIXER,
     "                float existing = cumulative.velocity.dot(up);\n"
     "                float incoming = moveToMix.velocity.dot(up);",
     "                float existing = cumulative.velocity.y;\n"
     "                float incoming = moveToMix.velocity.y;"),

    (CORE_TESTS,
     "the kept vertical is rounded by adding the difference",
     MIXER,
     "                        .sub(up.x() * incoming, up.y() * incoming, up.z() * incoming)\n"
     "                        .add(up.x() * existing, up.y() * existing, up.z() * existing);",
     "                        .add(up.x() * (existing - incoming), up.y() * (existing - incoming),\n"
     "                                up.z() * (existing - incoming));"),

    # ---- ProcessGeneratedMovement ----
    (CORE_TESTS,
     "the processing hook is never called",
     SOLVER,
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);",
     ""),

    (CORE_TESTS,
     "the processing hook runs before the finish velocity, so it cannot overrule it",
     SOLVER,
     "            state.layered.applyFinishVelocity(scratch.proposed, scratch.slice.dt);\n"
     "\n"
     "            // ⭐ Unreal's ProcessGeneratedMovement: the last word on the proposal before it is\n"
     "            // executed, after the modes and the layered moves have both had theirs.\n"
     "            if (scratch.processGeneratedMovement != null) {\n"
     "                // handed the world, as Unreal hands it: out of the body's frame and back\n"
     "                intoFrame(state, scratch, up, turned, false);\n"
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);\n"
     "                intoFrame(state, scratch, up, turned, true);\n"
     "            }",
     "            if (scratch.processGeneratedMovement != null) {\n"
     "                // handed the world, as Unreal hands it: out of the body's frame and back\n"
     "                intoFrame(state, scratch, up, turned, false);\n"
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);\n"
     "                intoFrame(state, scratch, up, turned, true);\n"
     "            }\n"
     "            state.layered.applyFinishVelocity(scratch.proposed, scratch.slice.dt);"),

    (MOVER_TESTS,
     "the mover never hands its hook to the solver",
     MOVER,
     "        scratch.processGeneratedMovement = processGeneratedMovement;\n",
     ""),

    (MOVER_TESTS,
     "unbinding leaves the hook bound",
     MOVER,
     "        this.processGeneratedMovement = null;",
     ""),
]

PREFERRED = ["*PreferredModeTest*", MOVER_TESTS]

MUTATIONS += [
    # ---- R7b: a layered move's mode is Unreal's PreferredMode ----
    (PREFERRED,
     "a preferred mode is never taken up before the mode is asked",
     SOLVER,
     "            if (preferred != null && !(firstSlice && scratch.modeSetByInstantEffect)",
     "            if (false && preferred != null && !(firstSlice && scratch.modeSetByInstantEffect)"),

    (PREFERRED,
     "a preferred mode is honoured on every tick, so a landed jump is pulled back up",
     LAYERED,
     "                scratch.requestedMode = null;\n",
     ""),

    (PREFERRED,
     "a mode an instant effect set is overruled by a preferred one",
     SOLVER,
     "            if (preferred != null && !(firstSlice && scratch.modeSetByInstantEffect)",
     "            if (preferred != null"),

    (PREFERRED,
     "the mover never tells the solver an effect set the mode",
     MOVER,
     "        scratch.modeSetByInstantEffect = applyInstantEffects(input, executor);",
     "        applyInstantEffects(input, executor);"),

    (PREFERRED,
     "only a re-entry counts as an effect setting the mode",
     MOVER,
     "        boolean modeSet = reenterModeRequested || !wasMode.equals(state.modeId);",
     "        boolean modeSet = reenterModeRequested;"),

    (PREFERRED,
     "a first slice handed back whole no longer counts as the first",
     LAYERED,
     "            boolean first = move.elapsed <= Float.MIN_VALUE;",
     "            boolean first = move.elapsed == 0f;"),

    (PREFERRED,
     "a preferred mode the mover lacks is obeyed",
     SOLVER,
     "                    && modes.has(preferred) && !preferred.equals(state.modeId)) {",
     "                    && !preferred.equals(state.modeId)) {"),
]

GAMETEST_MUTATIONS = []

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    main(_mod.argv_value("--only"))
