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

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- when the hooks run ----
    (HOOKS,
     "onPreMovement is never called",
     SOLVER,
     "            state.modifiers.preMovement(hooks, scratch.slice);",
     ""),

    (HOOKS,
     "onPostMovement is never called after the mode ran",
     SOLVER,
     "            // Unreal's OnPostMovement: moved and turned, and not yet in the mode it asked for\n"
     "            state.modifiers.postMovement(hooks, scratch.slice);",
     ""),

    (HOOKS,
     "a slice a transition took has a pre and no post",
     SOLVER,
     "                // Unreal ends every sub-step with OnPostMovement, one a transition took included\n"
     "                state.modifiers.postMovement(hooks, scratch.slice);",
     ""),

    (HOOKS,
     "a tick the solver skips has a pre and no post",
     SOLVER,
     "                state.modifiers.postMovement(hooks, scratch.slice);\n"
     "                return;",
     "                return;"),

    (HOOKS,
     "the hooks walk the live list, so a cancel inside one skips the next modifier",
     GROUP,
     "        List<MovementModifier> hooked = hooked();\n"
     "        for (int i = 0; i < hooked.size(); i++) {   // indexed: no iterator, every slice\n"
     "            hooked.get(i).onPreMovement(context, slice);",
     "        List<MovementModifier> hooked = active;\n"
     "        for (int i = 0; i < hooked.size(); i++) {   // indexed: no iterator, every slice\n"
     "            hooked.get(i).onPreMovement(context, slice);"),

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
