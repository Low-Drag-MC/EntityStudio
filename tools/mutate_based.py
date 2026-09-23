"""Mutation check for based movement — a body carried, and turned, by what it stands on.

Vanilla carries nothing, so there was no behaviour to match and none to break; what makes this
reachable at all is that an EntityStudio prefab can be mounted on a boat with CONTROL and drive it.

    python tools/mutate_based.py             # the JUnit table (the state's transform + the solver)
    python tools/mutate_based.py --gametest  # the GameTest table (finding the base, in a world)

⚠️ The entries worth reading are the two "per slice" ones — the displacement and the turn. The
per-slice form is what the feature was first written in, it is wrong by half on exactly the ticks a
mode hands over, and the unit test that caught it had been written expecting it to be right.

⚠️⚠️ The whole shape changed once: a carry used to be a VELOCITY sampled off the platform between
ticks. It cannot express rotation, so a rider on a turning boat stayed put while the deck went
round. It is a base-relative position now — `MoveState.updateCurrentMovementBase` — and the
rotation comes with it for nothing.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
STATE = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveState.java"
TRACKER = "src/main/java/com/lowdragmc/entitystudio/core/movement/LocationTracker.java"
BASED = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/BasedMovement.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"

CARRY_ADD = ("                scratch.proposed.delta.add(MovementUtils.worldToLocal(up,"
             " scratch.carry.set(env.baseCarry)));\n")

CARRY = ("            if (!carried && env.baseCarry.lengthSquared() > 0f) {\n"
         + CARRY_ADD +
         "                carried = true;\n"
         "            }")

PLANE = ("            if (constrained) {\n"
         "                // the plane is the world's, and so is where the body is\n"
         "                scratch.proposed.intoFrame(up, false);\n"
         "                constrainToPlane(state, scratch.proposed, plane);\n"
         "                scratch.proposed.intoFrame(up, true);\n"
         "            }")

TURN = ("        if (env.baseCarryYaw != 0f) {\n"
        "            state.yaw = MovementUtils.wrapDegrees(state.yaw + env.baseCarryYaw);\n"
        "            MovementUtils.rotateYaw(state.velocity, env.baseCarryYaw);\n"
        "        }")

# (suites, label, path, old, new)
MUTATIONS = [
    ("*BasedMovementTest*",
     "nothing is carried at all",
     SOLVER, CARRY, ""),

    # ⚠️⚠️⚠️ The form this was first written in.
    ("*BasedMovementTest*",
     "the carry is spent per slice, so a sliced tick carries half as far again",
     SOLVER, CARRY,
     "            if (env.baseCarry.lengthSquared() > 0f) {\n"
     + CARRY_ADD +
     "            }"),

    ("*BasedMovementTest*",
     "the carry goes into the velocity, so stepping off a platform flings the body",
     SOLVER,
     CARRY_ADD,
     "                scratch.proposed.velocity.add(env.baseCarry);\n" + CARRY_ADD),

    # ⚠️ The constraint is absolute: a plane something can push you out of is not one.
    ("*BasedMovementTest*",
     "the plane is constrained before the carry, so a platform pushes a body off its plane",
     SOLVER,
     CARRY + "\n\n"
     "            // ⭐ The plane, on what is about to be executed — Unreal's"
     " ConstrainDirectionToPlane\n"
     "            // and SnapUpdatedComponentToPlane, both of them, here.\n"
     "            //\n"
     "            // ⚠️ After the carry, so a constrained body is not carried off its plane by a"
     " platform:\n"
     "            // the constraint is absolute, and a plane something can push you out of is not"
     " one.\n"
     "            // ⚠️ AFTER everything that proposes motion, so a layered move, a mode and a"
     " finish\n"
     "            // velocity are all constrained alike; a constraint applied before the merge"
     " would be\n"
     "            // one any override could step straight out of.\n"
     + PLANE,
     PLANE + "\n\n" + CARRY),

    # ---- the half a carried velocity could never express ----

    ("*BasedMovementTest*",
     "a turning platform leaves its rider facing the way it started",
     SOLVER, TURN, ""),

    ("*BasedMovementTest*",
     "the platform's turn is applied per slice, so a sliced tick spins the rider twice",
     SOLVER,
     TURN + "\n\n"
     "        while (remaining > 1e-6f && changes <= MAX_MODE_CHANGES) {\n"
     "            scratch.slice.copyFrom(input);",
     "        while (remaining > 1e-6f && changes <= MAX_MODE_CHANGES) {\n"
     "            if (env.baseCarryYaw != 0f) {\n"
     "                state.yaw = MovementUtils.wrapDegrees(state.yaw + env.baseCarryYaw);\n"
     "                MovementUtils.rotateYaw(state.velocity, env.baseCarryYaw);\n"
     "            }\n"
     "            scratch.slice.copyFrom(input);"),

    ("*BasedMovementTest*",
     "the rider's momentum is not turned, so walking across a turning deck walks off the side",
     SOLVER,
     "            MovementUtils.rotateYaw(state.velocity, env.baseCarryYaw);",
     ""),

    ("*BasedMovementTest*",
     "the rider is turned the wrong way round the deck",
     SOLVER,
     "            state.yaw = MovementUtils.wrapDegrees(state.yaw + env.baseCarryYaw);\n"
     "            MovementUtils.rotateYaw(state.velocity, env.baseCarryYaw);",
     "            state.yaw = MovementUtils.wrapDegrees(state.yaw - env.baseCarryYaw);\n"
     "            MovementUtils.rotateYaw(state.velocity, -env.baseCarryYaw);"),

    # ---- the state's own transform ----

    (["*BasedMovementTest*", "*PlanarConstraintTest*"],
     "the state does not follow the body through a sweep, so the plane is held against a stale spot",
     TRACKER,
     "        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);",
     ""),

    # ⚠️⚠️⚠️ What the sweep ACHIEVED, not what it was asked for. A body stopped by a wall, stepped
    # up onto a slab or shoved out of a block moved by something other than the delta it was handed.
    ("*BasedMovementTest*",
     "the state follows what was asked for rather than what the world allowed",
     TRACKER,
     "        delegate.sweep(delta, out);\n"
     "        state.moveByWorld(out.moved.x, out.moved.y, out.moved.z);",
     "        state.moveByWorld(delta.x, delta.y, delta.z);\n"
     "        delegate.sweep(delta, out);"),

    ("*MoveStateLocationTest*",
     "a base that moves does not carry its rider, because the capture is never refreshed",
     STATE,
     "        if (base != null && base.isValidBase()) {\n"
     "            captureBase();\n"
     "            return true;\n"
     "        }",
     "        if (base != null && base.isValidBase()) {\n"
     "            return true;\n"
     "        }"),

    # ⚠️⚠️⚠️ Unreal's literal behaviour: clear the fields and leave a base-relative location meaning
    # world space. Here that teleports a rider to the world origin when a boat is broken under it.
    ("*MoveStateLocationTest*",
     "a base that goes away takes the rider to the world origin with it",
     STATE,
     "        if (baseId != NO_BASE) {\n"
     "            setMovementBase(null);\n"
     "        }\n"
     "        return false;",
     "        baseId = NO_BASE;\n"
     "        return false;"),

    ("*MoveStateLocationTest*",
     "attaching to a base teleports the body to its offset read as a world position",
     STATE,
     "        boolean captured = captureBase();\n"
     "        setLocationWorld(worldX, worldY, worldZ);\n"
     "        return captured;",
     "        return captureBase();"),

    # ⚠️⚠️⚠️ The one that reads as "the correction did nothing": re-measuring against the platform's
    # PRESENT position discards exactly the travel the correction was about.
    ("*MoveStateLocationTest*",
     "re-attaching a decoded state re-measures it, discarding the travel it described",
     STATE,
     "        base = found;\n    }",
     "        setMovementBase(found);\n    }"),

    ("*MoveStateLocationTest*",
     "the base's rotation is ignored, so a rider on a turned platform is measured on the wrong axes",
     STATE,
     "        return baseId == NO_BASE ? x : baseX + x * baseCos - z * baseSin;",
     "        return baseId == NO_BASE ? x : baseX + x;"),

    ("*MoveStateLocationTest*",
     "a step is added on the platform's axes rather than the world's",
     STATE,
     "        setLocationWorld(locationX() + dx, locationY() + dy, locationZ() + dz);",
     "        x += dx;\n        y += dy;\n        z += dz;"),

    ("*MoveStateLocationTest*",
     "the location is narrowed to float, so it cannot be named far from spawn",
     STATE,
     "            x = worldX;\n"
     "            y = worldY;\n"
     "            z = worldZ;\n"
     "            return;",
     "            x = (float) worldX;\n"
     "            y = (float) worldY;\n"
     "            z = (float) worldZ;\n"
     "            return;"),

    ("*MoveStateLocationTest*",
     "the location never reaches the wire, so a correction sends the body to the world origin",
     STATE,
     "                        (state, out) -> {\n"
     "                            out.f64(state.x);\n"
     "                            out.f64(state.y);\n"
     "                            out.f64(state.z);\n"
     "                        },",
     "                        (state, out) -> {\n"
     "                            out.f64(0);\n"
     "                            out.f64(0);\n"
     "                            out.f64(0);\n"
     "                        },"),

    ("*MoveStateLocationTest*",
     "the captured base transform does not travel, so a receiver applies the platform's travel twice",
     STATE,
     "                            out.i32(state.baseId);\n"
     "                            out.f64(state.baseX);",
     "                            out.i32(state.baseId);\n"
     "                            out.f64(0);"),

    ("*MoveStateLocationTest*",
     "a decoded state keeps whatever base it was holding instead of re-finding the one it names",
     STATE,
     "                            state.base = null;",
     ""),

    ("*MoveStateLocationTest*",
     "two states in different places compare identical, so a replay can never be shown to have failed",
     STATE,
     "        if (x != other.x || y != other.y || z != other.z || baseId != other.baseId\n"
     "                || baseX != other.baseX || baseY != other.baseY || baseZ != other.baseZ\n"
     "                || baseYaw != other.baseYaw) {\n"
     "            return false;\n"
     "        }",
     ""),

    ("*MoveStateLocationTest*",
     "a copy loses where the body was standing",
     STATE,
     "        x = other.x;\n        y = other.y;\n        z = other.z;",
     ""),
]

# ⚠️ Not here, deliberately: `MoveEnv.reset` zeroing `baseCarry`. Nothing can kill it, because
# `MovementComponent.adoptWorldTransform` writes the field in full every tick — it zeroes first and
# then either leaves it or fills it in — so the reset is belt and braces. It stays because
# `reset()` means "a fresh environment" and every other field is cleared there, and leaving one out
# is how the next person to add a caller finds a field carrying last tick's value. An unkillable
# entry would only have been an entry that always reads SURVIVED.

GAMETEST_MUTATIONS = [
    ("nothing under the body is ever found, so no platform carries anything",
     BASED,
     "        Entity base = grounded && body != null ? findBase(body) : null;",
     "        Entity base = null;"),

    # ⚠️ The base met for the first time has no previous capture; carrying from one anyway is a lurch
    # — and, worse, a lurch from wherever the LAST platform happened to be.
    ("a base is carried from on the very first tick, off a capture nobody took",
     MOVER,
     "        if (standing == null || !state.isOnMovementBase(standing)) {",
     "        if (standing == null) {"),

    ("the base's transform is never re-captured, so a moving platform leaves its rider behind",
     MOVER,
     "        state.updateCurrentMovementBase();\n"
     "        env.baseCarry.set(",
     "        env.baseCarry.set("),

    # ⚠️ The state is pre-carried and then the sweep's result is tracked on top of it.
    ("the location is not put back before the sweep, so the carry is applied twice",
     MOVER,
     "        state.setLocationWorld(wasX, wasY, wasZ);\n    }",
     "    }"),

    ("ignoring the base's rotation also stops the rider being carried round it",
     MOVER,
     "        env.baseCarryYaw = character != null && character.ignoreBaseRotation ? 0f\n"
     "                : MovementUtils.wrapDegrees(state.capturedBaseYaw() - wasYaw);",
     "        if (character != null && character.ignoreBaseRotation) {\n"
     "            env.baseCarry.zero();\n"
     "        }\n"
     "        env.baseCarryYaw = character != null && character.ignoreBaseRotation ? 0f\n"
     "                : MovementUtils.wrapDegrees(state.capturedBaseYaw() - wasYaw);"),

    ("the rider is turned by a platform even when the author asked for it not to be",
     MOVER,
     "        env.baseCarryYaw = character != null && character.ignoreBaseRotation ? 0f\n"
     "                : MovementUtils.wrapDegrees(state.capturedBaseYaw() - wasYaw);",
     "        env.baseCarryYaw = MovementUtils.wrapDegrees(state.capturedBaseYaw() - wasYaw);"),

    ("the base's facing is never read, so a turning platform turns nobody",
     BASED,
     "            return entity.getYRot();",
     "            return 0f;"),
]

# ⚠️ Not here: the `grounded` gate on looking for a base at all. Removing it survives every test,
# and the attempt to write one is worth recording — at the only height where "in the air" and
# "something is under my feet" can disagree (a couple of centimetres, the tick a jump leaves the
# ground) the body has landed again by the end of the tick, so the gate changes no answer. It earns
# its place by keeping a world query off every falling body in the game, which is a performance
# claim and not something a behaviour test can hold down.
#
# ⚠️ Not here either: the `env.resimulating` gate that stops a correction's replay re-querying the
# platform once per replayed tick. A GameTest server never corrects anything, so no entry in this
# table could ever kill it — the honest home for that claim is a multi-client scenario, and
# `mutate_impact.py` says the same about the same gate on the impact recorder. An entry here would
# always read SURVIVED and would be read as "nothing covers this" rather than "this table cannot
# reach it".

main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    else:
        main(only)
