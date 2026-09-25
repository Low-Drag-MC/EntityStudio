"""Mutation check for the rules each mode brings to leave itself before it moves.

A request's suggested mode (Unreal's SuggestedMovementMode) is obeyed, and the server simulates from
the request, so a client could name any mode. Each shipped mode now asks whether the body may be in it
at all before it moves: walking a floor, flying leave and the toggle, gliding a wing, climbing a
ladder, swimming fluid.

    python tools/mutate_leave_rules.py
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
RULES = CORE + "transitions/"

MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

TESTS = ["*LeaveRulesTest*"]
SUGGESTION_TESTS = ["*SuggestedModeTest*"]

# (suites, label, path, old, new)
MUTATIONS = [
    (TESTS,
     "a walker over nothing walks",
     RULES + "LeaveGroundTransition.java",
     "        return legs != null && !legs.grounded ? settings.airMode() : null;",
     "        return null;"),

    (TESTS,
     "flight does not ask for the game's leave",
     RULES + "LeaveFlightTransition.java",
     "        if (env.mayFly && legs != null && legs.flying) {",
     "        if (legs != null && legs.flying) {"),

    (TESTS,
     "flight does not ask whether the body switched it on",
     RULES + "LeaveFlightTransition.java",
     "        if (env.mayFly && legs != null && legs.flying) {",
     "        if (env.mayFly) {"),

    (TESTS,
     "losing leave to fly keeps the toggle on",
     RULES + "LeaveFlightTransition.java",
     "            legs.flying = false;",
     "            legs.flying = legs.flying;"),

    (TESTS,
     "flying brings no rule of its own",
     CORE + "modes/FlyingMode.java",
     "        return List.of(new LeaveFlightTransition());",
     "        return List.of();"),

    (TESTS,
     "a glider without a wing glides",
     RULES + "LeaveGlideTransition.java",
     "        if (env.gliding) {",
     "        if (true) {"),

    (TESTS,
     "a climber off the ladder climbs",
     RULES + "LeaveClimbableTransition.java",
     "        return env.climbable ? null : settings.airMode();",
     "        return null;"),

    (TESTS,
     "a swimmer out of the water swims",
     RULES + "LeaveFluidTransition.java",
     "        return env.inFluid() ? null : settings.airMode();",
     "        return null;"),

    # ---- the suggestion is asked before it is taken, not left afterwards ----
    (SUGGESTION_TESTS,
     "a suggestion the rules would undo is entered anyway, onEnter and all",
     MOVER,
     "        if (suggested && MoveSolver.wouldLeave(input.suggestedMovementMode, state, input, env,",
     "        if (false && MoveSolver.wouldLeave(input.suggestedMovementMode, state, input, env,"),

    (SUGGESTION_TESTS,
     "a suggestion is asked only the table's rules, not its own mode's",
     CORE + "MoveSolver.java",
     "        return firstMatch(modes.transitionsOf(modeId), modeId, state, input, env, settings, modes,",
     "        return firstMatch(java.util.List.of(), modeId, state, input, env, settings, modes,"),
]

GAMETEST_MUTATIONS = []

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    main(_mod.argv_value("--only"))
