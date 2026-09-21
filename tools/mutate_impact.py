"""Mutation check for movement impacts — Unreal's HandleImpact, on the one seam we own.

Every mode already read the collision flags to repair the velocity and then threw them away, so a
body could grind along a wall forever with nothing in the world able to tell. The recorder wraps the
executor instead of editing six modes; what it derives — which way the obstruction pushed, what it
cost, and whether the floor a body is already standing on counts — is what this sweep is about.

    python tools/mutate_impact.py             # the JUnit table
    python tools/mutate_impact.py --gametest  # the GameTest table (one full run per entry)

⚠️ What neither table reaches: the resimulation gate. A correction replaying ten ticks must not
thud ten times, and a GameTest server never corrects anything — the honest home for that claim is a
multi-client scenario, and it does not have one yet.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

RECORDER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/ImpactRecorder.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
SCRIPT = "src/main/java/com/lowdragmc/entitystudio/runtime/script/ScriptComponent.java"

# (suites, label, path, old, new)
MUTATIONS = [
    ("*ImpactRecorderTest*",
     "the floor a body is already standing on counts, so gravity is an impact twenty times a second",
     RECORDER,
     "        if (grounded) {\n            lost.y = 0f;\n        }",
     ""),

    ("*ImpactRecorderTest*",
     "a touch that cost nothing is reported, which is most of what vanilla flags",
     RECORDER,
     "        if (speed < MIN_LOST_SPEED || speed <= lostSpeed) {",
     "        if (false) {"),

    ("*ImpactRecorderTest*",
     "the last bump of the tick wins rather than the worst",
     RECORDER,
     "        if (speed < MIN_LOST_SPEED || speed <= lostSpeed) {",
     "        if (speed < MIN_LOST_SPEED) {"),

    ("*ImpactRecorderTest*",
     "the normal points the way the body was going rather than back at it",
     RECORDER,
     "        return asked > 0f ? -1f : asked < 0f ? 1f : 0f;",
     "        return asked > 0f ? 1f : asked < 0f ? -1f : 0f;"),

    ("*ImpactRecorderTest*",
     "the normal is not normalised, so a corner reports a vector of length 1.41",
     RECORDER,
     "        if (normal.lengthSquared() > 1e-8f) {\n            normal.normalize();",
     "        if (false) {\n            normal.normalize();"),

    ("*ImpactRecorderTest*",
     "a wall is reported as a landing",
     RECORDER,
     "        landing = !grounded && out.verticalCollision && delta.y < 0f;",
     "        landing = true;"),

    ("*ImpactRecorderTest*",
     "the floor tilts a wall's normal upwards for a body standing on it",
     RECORDER,
     "                grounded ? 0f : pushBack(delta.y, out.moved.y),",
     "                pushBack(delta.y, out.moved.y),"),

    ("*ImpactRecorderTest*",
     "arming forgets nothing, so a body goes on reporting a wall it has left",
     RECORDER,
     "        hit = false;\n        landing = false;\n        lostSpeed = 0f;",
     "        landing = false;"),

    ("*ImpactRecorderTest*",
     "the mode is read once at the start rather than when the sweep happened",
     RECORDER,
     "        modeId = state == null ? \"\" : state.modeId;",
     "        modeId = \"\";"),
]

GAMETEST_MUTATIONS = [
    ("nothing is told, so a script's On Movement Impact never runs",
     MOVER,
     "        MoveDebug.traced(this, input);\n        announceImpact();",
     "        MoveDebug.traced(this, input);"),

    ("the executor is not wrapped, so no sweep is ever examined",
     MOVER,
     "        MoveSolver.step(state, input, env, effective, modes(),\n"
     "                planes.begin(\n"
     "                        impacts.begin(executor, state, input.dt, legs != null && legs.grounded),\n"
     "                        hostEntity(), effective),\n"
     "                scratch);",
     "        MoveSolver.step(state, input, env, effective, modes(),\n"
     "                planes.begin(executor, hostEntity(), effective), scratch);"),

    # ⚠️⚠️⚠️ The regression this actually caused once: asking the creating way gives legs to every
    # mover in the world, and MovementBackendGameTest is the thing that noticed.
    ("asking whether the body was standing gives it legs it never had",
     MOVER,
     "        CharacterMoveBlock legs = state.blockIfPresent(CharacterMoveBlock.TYPE);",
     "        CharacterMoveBlock legs = state.block(CharacterMoveBlock.TYPE);"),

    ("a body that has never stood is treated as standing, so its landing is silent",
     MOVER,
     "                        impacts.begin(executor, state, input.dt, legs != null && legs.grounded),",
     "                        impacts.begin(executor, state, input.dt, legs == null || legs.grounded),"),

    ("the script indexes no impact entries, so the node is drawn and never runs",
     SCRIPT,
     "        onImpact = graph.entriesOf(EsMovementNodes.OnMovementImpact.class);",
     "        onImpact = List.of();"),

    ("a switched-off script still answers impacts",
     SCRIPT,
     "        if (active == null || onImpact.isEmpty() || !isActive()) {",
     "        if (active == null || onImpact.isEmpty()) {"),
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
