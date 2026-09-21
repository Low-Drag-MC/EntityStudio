"""Mutation check for based movement — a body carried by what it stands on.

Vanilla carries nothing, so there was no behaviour to match and none to break; what makes this
reachable at all is that an EntityStudio prefab can be mounted on a boat with CONTROL and drive it.

    python tools/mutate_based.py             # the JUnit table (the solver's arithmetic)
    python tools/mutate_based.py --gametest  # the GameTest table (finding the base, in a world)

⚠️ The entry worth reading is "the carry is applied per slice": it is the form the feature was first
written in, it is wrong by half on exactly the ticks a mode hands over, and the unit test that
caught it had been written expecting it to be right.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
BASED = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/BasedMovement.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
ENV = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveEnv.java"

# (suites, label, path, old, new)
MUTATIONS = [
    ("*BasedMovementTest*",
     "nothing is carried at all",
     SOLVER,
     "            if (!carried && env.baseVelocity.lengthSquared() > 0f) {\n"
     "                scratch.proposed.delta.fma(input.dt, env.baseVelocity);\n"
     "                carried = true;\n"
     "            }",
     ""),

    # ⚠️⚠️⚠️ The form this was first written in.
    ("*BasedMovementTest*",
     "the carry is applied per slice, so a sliced tick carries half as far again",
     SOLVER,
     "            if (!carried && env.baseVelocity.lengthSquared() > 0f) {\n"
     "                scratch.proposed.delta.fma(input.dt, env.baseVelocity);\n"
     "                carried = true;\n"
     "            }",
     "            if (env.baseVelocity.lengthSquared() > 0f) {\n"
     "                scratch.proposed.delta.fma(scratch.slice.dt, env.baseVelocity);\n"
     "            }"),

    ("*BasedMovementTest*",
     "the carry goes into the velocity, so stepping off a platform flings the body",
     SOLVER,
     "                scratch.proposed.delta.fma(input.dt, env.baseVelocity);",
     "                scratch.proposed.velocity.add(env.baseVelocity);\n"
     "                scratch.proposed.delta.fma(input.dt, env.baseVelocity);"),

    ("*BasedMovementTest*",
     "a platform can carry a constrained body off its plane",
     SOLVER,
     "            if (!carried && env.baseVelocity.lengthSquared() > 0f) {\n"
     "                scratch.proposed.delta.fma(input.dt, env.baseVelocity);\n"
     "                carried = true;\n"
     "            }\n\n",
     ""),

]

# ⚠️ Not here, deliberately: `MoveEnv.reset` zeroing `baseVelocity`. Nothing can kill it, because
# `BasedMovement.sample` writes the field in full every tick — it zeroes first and then either
# leaves it or fills it in — so the reset is belt and braces. It stays because `reset()` means "a
# fresh environment" and every other field is cleared there, and leaving one out is how the next
# person to add a caller finds a field carrying last tick's value. An unkillable entry would only
# have been an entry that always reads SURVIVED.

GAMETEST_MUTATIONS = [
    ("nothing under the body is ever found, so no platform carries anything",
     BASED,
     "        Entity found = grounded && body != null && dt > 1e-6f ? findBase(body) : null;",
     "        Entity found = null;"),

    # ⚠️ The base met for the first time has no previous position; using one anyway is a lurch.
    ("a base is carried from on the very first tick, off a position nobody recorded",
     BASED,
     "            base = found;\n            remember(found);\n            return;",
     "            base = found;"),

    ("the base's position is never updated, so the carry grows without bound",
     BASED,
     "        out.set((float) ((found.getX() - lastX) / dt),\n"
     "                (float) ((found.getY() - lastY) / dt),\n"
     "                (float) ((found.getZ() - lastZ) / dt));\n"
     "        remember(found);",
     "        out.set((float) ((found.getX() - lastX) / dt),\n"
     "                (float) ((found.getY() - lastY) / dt),\n"
     "                (float) ((found.getZ() - lastZ) / dt));"),

    ("the difference is taken as a displacement rather than a speed",
     BASED,
     "        out.set((float) ((found.getX() - lastX) / dt),\n"
     "                (float) ((found.getY() - lastY) / dt),\n"
     "                (float) ((found.getZ() - lastZ) / dt));",
     "        out.set((float) (found.getX() - lastX),\n"
     "                (float) (found.getY() - lastY),\n"
     "                (float) (found.getZ() - lastZ));"),

]

# ⚠️ Not here: the `grounded` gate on looking for a base at all. Removing it survives every test,
# and the attempt to write one is worth recording — at the only height where "in the air" and
# "something is under my feet" can disagree (a couple of centimetres, the tick a jump leaves the
# ground) the body has landed again by the end of the tick, so the gate changes no answer. It earns
# its place by keeping a world query off every falling body in the game, which is a performance
# claim and not something a behaviour test can hold down.
#
# ⚠️ Not here either: the `resimulating ? null : entity` gate, which stops a correction's replay
# carrying the body again by this frame's platform velocity for every tick it re-runs. A GameTest
# server never corrects anything, so no entry in this table could ever kill it — the honest home
# for that claim is a multi-client scenario, and `mutate_impact.py` says the same about the same
# gate on the impact recorder. An entry here would always read SURVIVED and would be read as
# "nothing covers this" rather than "this table cannot reach it".

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        main(only)
