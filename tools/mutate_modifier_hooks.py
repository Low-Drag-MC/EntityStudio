"""Mutation check for the modifier hooks and the feature queries — R6.

Unreal's `FMovementModifierBase` has four hooks — `OnStart`/`OnEnd` and `OnPreMovement`/
`OnPostMovement` around every sub-step (`MovementModeStateMachine.cpp:290-294, 519-523`) — and the
mover answers `IsModifierActiveOrQueued`, `FindMovementModifier`, `FindMovementModifierByType` and
`FindActiveLayeredMoveByType`.

    python tools/mutate_modifier_hooks.py

⚠️ The hooks run INSIDE the simulation, which is what lets one write the state (a replay runs it
again) and what makes "is this a lived tick" a question it has to be able to ask — so the entries
about the context are as much the feature as the ones about when the hooks fire.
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
PREDICTOR = CORE + "MovePredictor.java"
GROUP = CORE + "modifier/MovementModifierGroup.java"
LAYERED = CORE + "layered/LayeredMoveGroup.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

HOOKS = "*ModifierHooksTest*"
QUERIES = "*MoverQueriesTest*"
HANDED = "*HandedBackTimeTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- when the hooks run ----
    (HOOKS,
     "onPreMovement is never called",
     SOLVER,
     "            state.modifiers.preMovement(hooks, scratch.slice);",
     ""),

    (HOOKS,
     "onPostMovement is never called after a mode that kept the slice",
     SOLVER,
     "                // Unreal's OnPostMovement ends the sub-step\n"
     "                state.modifiers.postMovement(hooks, scratch.slice);",
     ""),

    (HOOKS,
     "onPostMovement is never called after a mode that handed the slice on",
     SOLVER,
     "            // MovementModeStateMachine.cpp:516-523) — the same side of it a transition's slice is on\n"
     "            state.modifiers.postMovement(hooks, scratch.slice);",
     "            // MovementModeStateMachine.cpp:516-523) — the same side of it a transition's slice is on"),

    # ⚠️ Unreal advances to the next mode and then fires the post (MovementModeStateMachine.cpp:516-523)
    (HOOKS,
     "the post of a slice that changed mode is fired before the change",
     SOLVER,
     "            switchMode(state, modes, next, env, input.tick);\n"
     "            // ⚠️ and after the change, as Unreal orders it (AdvanceToNextMode, then OnPostMovement:\n"
     "            // MovementModeStateMachine.cpp:516-523) — the same side of it a transition's slice is on\n"
     "            state.modifiers.postMovement(hooks, scratch.slice);",
     "            state.modifiers.postMovement(hooks, scratch.slice);\n"
     "            switchMode(state, modes, next, env, input.tick);"),

    (HOOKS,
     "a slice a transition took has a pre and no post",
     SOLVER,
     "                // Unreal ends every sub-step with OnPostMovement, one a transition took included\n"
     "                state.modifiers.postMovement(hooks, scratch.slice);",
     ""),

    (HOOKS,
     "a tick the solver skips has a pre and no post",
     SOLVER,
     "fatal to the entity's tick.\n"
     "                state.modifiers.postMovement(hooks, scratch.slice);\n"
     "                return;",
     "fatal to the entity's tick.\n"
     "                return;"),

    (HOOKS,
     "the hooks walk the live list, so a cancel inside one skips the next modifier",
     GROUP,
     "        for (int i = 0; i < hooking.size(); i++) {   // indexed: no iterator, every slice\n"
     "            hooking.get(i).onPreMovement(context, slice);",
     "        for (int i = 0; i < active.size(); i++) {   // indexed: no iterator, every slice\n"
     "            active.get(i).onPreMovement(context, slice);"),

    # ⚠️ Unreal hands both hooks the list it took once per sub-step (MovementModeStateMachine.cpp:290)
    (HOOKS,
     "the post takes the list again, so a modifier cancelled in the slice never closes it",
     GROUP,
     "        for (int i = 0; i < hooking.size(); i++) {\n"
     "            hooking.get(i).onPostMovement(context, slice);",
     "        for (int i = 0; i < active.size(); i++) {\n"
     "            active.get(i).onPostMovement(context, slice);"),

    # ⚠️ What a mode hands on is clamped to the slice, NaN included (MovementModeStateMachine.cpp:452, 511)
    (HANDED,
     "a mode hands on more than it was given, and the tick runs long",
     SOLVER,
     "            float handedOn = scratch.proposed.remainingDt < remaining\n"
     "                    ? scratch.proposed.remainingDt : remaining;",
     "            float handedOn = scratch.proposed.remainingDt;"),

    (HANDED,
     "a NaN handed on is taken as nothing, not as the whole slice Unreal's clamp gives",
     SOLVER,
     "            float handedOn = scratch.proposed.remainingDt < remaining\n"
     "                    ? scratch.proposed.remainingDt : remaining;",
     "            float handedOn = Math.min(scratch.proposed.remainingDt, remaining);"),

    (HOOKS,
     "the default context forgets which state is being stepped",
     SOLVER,
     "            stateOnly.state = state;\n",
     ""),

    # ---- the context: is this a lived tick ----
    (HOOKS,
     "a prediction is not told it is not a lived tick",
     PREDICTOR,
     "        scratch.solver.modifierContext = scratch.predicting;",
     ""),

    (QUERIES,
     "the mover never hands the solver its context",
     MOVER,
     "        scratch.modifierContext = modifierContext();   // so the hooks can tell a replay",
     ""),

    (QUERIES,
     "the mover's context never reports a replay",
     MOVER,
     "                    return env.resimulating;",
     "                    return false;"),

    # ---- finding one ----
    (HOOKS,
     "a queued modifier is not found by its handle",
     GROUP,
     "        for (int i = 0; i < queued.size(); i++) {\n"
     "            if (queued.get(i).handle() == handle) {\n"
     "                return queued.get(i);\n"
     "            }\n"
     "        }",
     ""),

    (HOOKS,
     "a subclass does not answer for its parent",
     GROUP,
     "            if (kind.isInstance(active.get(i))) {",
     "            if (active.get(i).getClass() == kind) {"),

    (HOOKS,
     "a queued modifier is not found by its class",
     GROUP,
     "        for (int i = 0; i < queued.size(); i++) {\n"
     "            if (kind.isInstance(queued.get(i))) {\n"
     "                return kind.cast(queued.get(i));\n"
     "            }\n"
     "        }",
     ""),

    (QUERIES,
     "every handle reads as active",
     MOVER,
     "        return state.modifiers.find(handle) != null;",
     "        return true;"),

    (QUERIES,
     "the running modifier itself is handed out",
     MOVER,
     "        return found == null ? null : found.copy();",
     "        return found;"),

    (QUERIES,
     "the running layered move itself is handed out",
     MOVER,
     "        T found = state.layered.findActive(kind);\n"
     "        return found == null ? null : kind.cast(found.copy());",
     "        return state.layered.findActive(kind);"),

    (QUERIES,
     "a layered move is never found",
     LAYERED,
     "            if (kind.isInstance(moves.get(i))) {",
     "            if (false) {"),
]

GAMETEST_MUTATIONS = []

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    main(_mod.argv_value("--only"))
