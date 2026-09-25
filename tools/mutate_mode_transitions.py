"""Mutation check for Mover's mode transitions and runtime modes — R5.

Unreal's `UBaseMovementModeTransition` is asked in a fixed order — the running mode's own
`Transitions`, then the state machine's global ones (`MovementModeStateMachine.cpp:405-440`) — with
`bAllowModeReentry` and `bFirstSubStepOnly` deciding whether a rule may name the running mode and
whether it is asked once the tick has changed hands. `AddMovementModeFromObject` and
`RemoveMovementMode` put modes on and take them off a running mover, with `OnRegistered` and
`OnUnregistered` on the way.

    python tools/mutate_mode_transitions.py             # the JUnit table
    python tools/mutate_mode_transitions.py --gametest  # the GameTest table (one full run per entry)

The Inspector half (a group per placement, folded) is in `tools/mutate_settings.py --uitest`, which
already runs the one scenario that draws a mover's settings.

⚠️⚠️ Two entries were decisions of ours before they were mutations. "a rule naming the running mode
ends the search" was the solver as it shipped: a veto Unreal does not have, which was doing vanilla's
precedence by accident — take it away without putting each rule on the modes it may interrupt and a
creative player in water flips between flying and swimming every tick. And "the moves are aged by
every slice whole" was a double count nobody had noticed: a mode that hands half the tick on is
followed by a slice of that half, and the layered moves used to be advanced by both.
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
TABLE = CORE + "ModeTable.java"
MODES = CORE + "MovementModes.java"
CLIMBABLE = CORE + "transitions/EnterClimbableTransition.java"
LAYERED = CORE + "layered/LayeredMoveGroup.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

RULES = ["*TransitionRulesTest*", "*ModePriorityTest*"]
RUNTIME = "*RuntimeModesTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the order rules are asked in ----
    (RULES,
     "a mode's own rules are never asked",
     SOLVER,
     "        String next = firstMatch(modes.transitionsOf(state.modeId), state.modeId, state, input,\n"
     "                env, settings, modes, slice, true);",
     "        String next = firstMatch(java.util.List.of(), state.modeId, state, input,\n"
     "                env, settings, modes, slice, true);"),

    (RULES,
     "the global rules are asked before the mode's own",
     SOLVER,
     "        String next = firstMatch(modes.transitionsOf(state.modeId), state.modeId, state, input,\n"
     "                env, settings, modes, slice, true);\n"
     "        return next != null ? next : firstMatch(modes.transitions(), state.modeId, state, input,\n"
     "                env, settings, modes, slice, true);",
     "        String next = firstMatch(modes.transitions(), state.modeId, state, input,\n"
     "                env, settings, modes, slice, true);\n"
     "        return next != null ? next : firstMatch(modes.transitionsOf(state.modeId), state.modeId,\n"
     "                state, input, env, settings, modes, slice, true);"),

    (RULES,
     "a rule naming the running mode ends the search — the veto Unreal does not have",
     SOLVER,
     "            if (next.equals(running) && !rule.allowModeReentry) {\n"
     "                continue;",
     "            if (next.equals(running) && !rule.allowModeReentry) {\n"
     "                return null;"),

    (RULES,
     "re-entry is ignored, so a rule naming the running mode never fires",
     SOLVER,
     "            if (next.equals(running) && !rule.allowModeReentry) {",
     "            if (next.equals(running)) {"),

    (RULES,
     "a first-sub-step-only rule is asked on every slice",
     SOLVER,
     "            if (slice > 0 && rule.firstSubStepOnly) {",
     "            if (false && rule.firstSubStepOnly) {"),

    (RULES,
     "the slice counter never moves, so every slice is the first",
     SOLVER,
     "            slice++;\n",
     ""),

    (RULES,
     "a firing rule is not told it fired",
     SOLVER,
     "                rule.onTrigger(state, running, next);",
     ""),

    (RULES,
     "a re-entry is not left and entered, so the mode is never told to start over",
     SOLVER,
     "                    enterModeAfterWrite(state, modes, state.modeId, true, env, input.tick);",
     ""),

    (RULES,
     "a rule naming a mode this mover lacks is obeyed",
     SOLVER,
     "            if (next == null || !modes.has(next)) {",
     "            if (next == null) {"),

    # ---- the table's bookkeeping ----
    (RULES,
     "the rules a mode brings are dropped",
     TABLE,
     "        brought.put(mode.id(), List.copyOf(mode.transitions()));",
     "        brought.put(mode.id(), List.of());"),

    (RULES + [RUNTIME],
     "the rules added for an id are dropped",
     TABLE,
     "        all.addAll(added.getOrDefault(modeId, List.of()));",
     ""),

    (RULES,
     "the added rules come before the ones the mode brought",
     TABLE,
     "        List<MoveTransition> all = new ArrayList<>(brought.getOrDefault(modeId, List.of()));\n"
     "        all.addAll(added.getOrDefault(modeId, List.of()));",
     "        List<MoveTransition> all = new ArrayList<>(added.getOrDefault(modeId, List.of()));\n"
     "        all.addAll(brought.getOrDefault(modeId, List.of()));"),

    (RULES,
     "a removed mode leaves the rules it brought behind",
     TABLE,
     "            brought.remove(modeId);\n"
     "            combine(modeId);",
     ""),

    (RUNTIME,
     "a rule on two modes is counted twice, so it is registered twice",
     TABLE,
     "            for (MoveTransition rule : transitionsOf(id)) {\n"
     "                if (all.add(rule)) {\n"
     "                    ordered.add(rule);\n"
     "                }\n"
     "            }",
     "            for (MoveTransition rule : transitionsOf(id)) {\n"
     "                all.add(rule);\n"
     "                ordered.add(rule);\n"
     "            }"),

    # ---- where each character rule is put: vanilla's precedence ----
    ("*ModePriorityTest*",
     "flight is a global rule, so it is asked after water and a flier swims for no time",
     MODES,
     "        for (String mode : java.util.List.of(WALKING, FALLING, SWIMMING, CLIMBING, GLIDING)) {\n"
     "            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions\n"
     "                    .EnterFlightTransition());\n"
     "        }",
     "        table.transition(new com.lowdragmc.entitystudio.core.movement.transitions\n"
     "                .EnterFlightTransition());"),

    ("*ModePriorityTest*",
     "flight is left off swimming, so a swimmer cannot take off",
     MODES,
     "        for (String mode : java.util.List.of(WALKING, FALLING, SWIMMING, CLIMBING, GLIDING)) {",
     "        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING, GLIDING)) {"),

    ("*ModePriorityTest*",
     "the fluid rule is put on flying, so water pulls a creative flier out",
     MODES,
     "        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING, GLIDING)) {",
     "        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING, GLIDING, FLYING)) {"),

    ("*ModePriorityTest*",
     "the glide rule is put on swimming, so an open wing beats water",
     MODES,
     "        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING)) {\n"
     "            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions\n"
     "                    .EnterGlideTransition());",
     "        for (String mode : java.util.List.of(WALKING, FALLING, CLIMBING, SWIMMING)) {\n"
     "            table.transition(mode, new com.lowdragmc.entitystudio.core.movement.transitions\n"
     "                    .EnterGlideTransition());"),

    ("*ModePriorityTest*",
     "levitation is put on gliding and swimming, so it beats an open wing and water",
     MODES,
     "        for (String mode : java.util.List.of(WALKING, CLIMBING)) {",
     "        for (String mode : java.util.List.of(WALKING, CLIMBING, GLIDING, SWIMMING)) {"),

    ("*ModePriorityTest*",
     "the ladder holds a levitating body",
     CLIMBABLE,
     "        return env.climbable && !env.levitating ? MovementModes.CLIMBING : null;",
     "        return env.climbable ? MovementModes.CLIMBING : null;"),

    # ---- a tick that changes hands is still one tick long ----
    ("*HandedBackTimeTest*",
     "the moves are aged by every slice whole",
     SOLVER,
     "            state.layered.handBack(remaining - consumed);",
     ""),

    ("*HandedBackTimeTest*",
     "a move handed back to nothing is started again",
     LAYERED,
     "            move.elapsed = Math.max(Float.MIN_VALUE, move.elapsed - seconds);",
     "            move.elapsed = Math.max(0f, move.elapsed - seconds);"),

    # ---- modes on and off a running mover ----
    (RUNTIME,
     "a mode replacing the running one is never entered",
     MOVER,
     "        if (current) {\n"
     "            mode.onEnter(state, id, env);",
     "        if (current) {"),

    (RUNTIME,
     "the running mode being replaced is never left",
     MOVER,
     "                old.onExit(state, id, env);",
     ""),

    (RUNTIME,
     "removing the running mode leaves the body in it",
     MOVER,
     "            state.modeId = to;",
     ""),

    (RUNTIME,
     "removing the starting mode while in it sends the body back into it",
     MOVER,
     "        if (!starting.equals(leaving)) {",
     "        if (true) {"),

    (RUNTIME,
     "an added mode is never registered",
     MOVER,
     "        mode.onRegistered(id, env);\n",
     ""),

    (RUNTIME,
     "an added mode's settings are never installed",
     MOVER,
     "        for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {\n"
     "            settings.install(type);\n"
     "        }\n"
     "        mode.onRegistered(id, env);",
     "        mode.onRegistered(id, env);"),

    (RUNTIME,
     "a rule an added mode shares with a running one is registered again",
     MOVER,
     "            if (alreadyRunning.contains(rule)) {\n"
     "                continue;   // also on another mode, and registered there\n"
     "            }",
     ""),

    (RUNTIME,
     "a rule added for the id stays registered after its mode has gone",
     MOVER,
     "            if (!stillRunning.contains(rule)) {",
     "            if (!table.transitionsOf(modeId).contains(rule)) {"),

    (RUNTIME,
     "the built modes are never registered",
     MOVER,
     "                modes.get(id).onRegistered(id, env);",
     ""),

    (RUNTIME,
     "the built rules are never registered",
     MOVER,
     "            for (MoveTransition rule : modes.allTransitions()) {\n"
     "                rule.onRegistered();\n"
     "            }",
     ""),

    (RUNTIME,
     "a bundle only a mode's own rule declares is never installed",
     MOVER,
     "        for (MoveTransition transition : modes.allTransitions()) {\n"
     "            for (MovementSettingsType<?> type : transition.sharedSettingsClasses()) {",
     "        for (MoveTransition transition : modes.transitions()) {\n"
     "            for (MovementSettingsType<?> type : transition.sharedSettingsClasses()) {"),

    # ---- a placement's numbers on disk ----
    ("*MovementComponentNbtTest*",
     "a mode's rules are never written",
     MOVER,
     "                modeTransitionTags.put(mode.id(), own);",
     ""),

    ("*MovementComponentNbtTest*",
     "every mode reads walking's rules, so four placements share one slot",
     MOVER,
     "            CompoundTag own = modeTransitionTags.getCompound(mode.id());",
     "            CompoundTag own = modeTransitionTags.getCompound(\"es:walking\");"),

    ("*MovementComponentNbtTest*",
     "a mode's rules are never read back",
     MOVER,
     "                read(own, transition.id(), transition, provider);",
     ""),
]

# (label, path, old, new) — what only a world reaches
GAMETEST_MUTATIONS = [
    ("removing the running mode leaves the body in a mode that is gone",
     MOVER,
     "            state.modeId = to;",
     ""),

    ("an added mode never reaches the table, so the body cannot be sent into it",
     MOVER,
     "        table.put(mode);\n"
     "        for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {",
     "        for (MovementSettingsType<?> type : mode.sharedSettingsClasses()) {"),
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
