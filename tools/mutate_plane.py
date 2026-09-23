"""Mutation check for the planar constraint — Unreal's bConstrainToPlane, in two halves.

The direction half takes the off-plane part out of what is about to be executed; the location half
pulls back a body that has already drifted. Each is useless on its own: without the first a
constrained body banks speed it may not use, and without the second anything that moves the body
outside a proposal — vanilla's own collision slide, a shove, a teleport — walks it off the plane for
good.

⭐ Both halves are in `MoveSolver.constrainToPlane` now, and both are killable from JUnit. The
location half used to live in a `MoveExecutor` wrapper in the runtime, because it needs a position
and `MoveState` had none — so the rule existed in two files, ran at two different moments, and only
a GameTest could reach half of it.

    python tools/mutate_plane.py             # the JUnit table
    python tools/mutate_plane.py --gametest  # the GameTest table (one full run per entry)

⚠️ The precision entries are the point of the JUnit table. A plane named by a float cannot even be
expressed past a few million blocks, and the first version of this feature stored one as a
`Vector3f` origin — every game test failed by half a block because GameTest happened to place its
structures at Z = 10,875,603.
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

UTILS = "src/main/java/com/lowdragmc/entitystudio/core/movement/MovementUtils.java"
SETTINGS = ("src/main/java/com/lowdragmc/entitystudio/core/movement/settings/"
            "PlanarConstraintSettings.java")
SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
MODIFIER = "src/main/java/com/lowdragmc/entitystudio/core/movement/modifier/PlaneConstraintModifier.java"

# (suites, label, path, old, new)
MUTATIONS = [
    ("*PlanarConstraintTest*",
     "the projection assumes a unit normal, so a normal nobody normalised overshoots",
     UTILS,
     "        float along = v.dot(normal) / lengthSq;",
     "        float along = v.dot(normal);"),

    # ⚠️ Dropped, not softened. Clamping the length to 1e-8 instead was the first version of this
    # entry and it SURVIVED — rightly: a zero normal times any finite number is still zero, so the
    # clamp is an equivalent mutation and proves nothing. Removing the guard divides zero by zero.
    ("*PlanarConstraintTest*",
     "a zero normal is projected against anyway, and the vector comes back NaN",
     UTILS,
     "        if (lengthSq < 1e-8f) {\n"
     "            return;\n"
     "        }\n"
     "        float along = v.dot(normal) / lengthSq;",
     "        float along = v.dot(normal) / lengthSq;"),

    ("*PlanarConstraintTest*",
     "a zero normal measures a NaN distance, which moves the body nowhere anybody can name",
     UTILS,
     "        if (lengthSq < 1e-8f) {\n"
     "            return 0f;\n"
     "        }",
     ""),

    # ⚠️⚠️⚠️ The one the whole double-precision design exists for.
    ("*PlanarConstraintTest*",
     "the distance is measured in floats, so a plane far from spawn cannot be held",
     UTILS,
     "        double along = x * normal.x + y * normal.y + z * normal.z - offset;\n"
     "        return (float) (along / lengthSq);",
     "        float along = (float) x * normal.x + (float) y * normal.y + (float) z * normal.z\n"
     "                - (float) offset;\n"
     "        return along / lengthSq;"),

    ("*PlanarConstraintTest*",
     "naming a plane from a point lands somewhere else",
     UTILS,
     "        return x * normal.x + y * normal.y + z * normal.z;",
     "        return x * normal.x + y * normal.y;"),

    ("*SharedSettingsTest*",
     "the derived settings share the author's vector, so a modifier writes the author's plane",
     SETTINGS,
     "        planeConstraintNormal.set(from.planeConstraintNormal);",
     "        planeConstraintNormal = from.planeConstraintNormal;"),

    ("*SharedSettingsTest*",
     "the plane's offset is not carried, so it reverts on every modified tick",
     SETTINGS,
     "        planeConstraintOffset = from.planeConstraintOffset;",
     ""),

    ("*SharedSettingsTest*",
     "the offset is narrowed to float on the way through the copy taken every tick",
     SETTINGS,
     "        planeConstraintOffset = from.planeConstraintOffset;",
     "        planeConstraintOffset = (float) from.planeConstraintOffset;"),

    # ---- the direction half ----

    ("*PlanarConstraintTest*",
     "nothing is constrained at all, so the body walks off its plane",
     SOLVER,
     "                scratch.proposed.intoFrame(up, false);\n"
     "                constrainToPlane(state, scratch.proposed, plane);\n",
     "                scratch.proposed.intoFrame(up, false);\n"),

    # ⚠️ Only the velocity left out. The step is still constrained, so the body stays on its plane —
    # and banks speed it may not use, which is what the velocity assertion reads.
    ("*PlanarConstraintTest*",
     "only the step is constrained and the velocity banks speed it may never use",
     SOLVER,
     "        MovementUtils.projectOntoPlane(proposed.velocity, normal);\n",
     ""),

    ("*PlanarConstraintTest*",
     "only the velocity is constrained, so the step walks the body off the plane anyway",
     SOLVER,
     "        MovementUtils.projectOntoPlane(proposed.delta, normal);\n",
     ""),

    # ---- the location half: the one that used to need a world ----

    # ⚠️⚠️⚠️ Nothing proposed the shove, so without this nothing notices it. A constraint that only
    # cleaned the proposal would hold for a minute and then quietly stop being true.
    ("*PlanarConstraintTest*",
     "nothing pulls a body back, so anything that shoves it off the plane wins for good",
     SOLVER,
     "        if (off != 0f) {\n"
     "            proposed.delta.x -= normal.x * off;\n"
     "            proposed.delta.y -= normal.y * off;\n"
     "            proposed.delta.z -= normal.z * off;\n"
     "        }",
     ""),

    ("*PlanarConstraintTest*",
     "the correction is applied the wrong way and pushes the body further off",
     SOLVER,
     "            proposed.delta.x -= normal.x * off;\n"
     "            proposed.delta.y -= normal.y * off;\n"
     "            proposed.delta.z -= normal.z * off;",
     "            proposed.delta.x += normal.x * off;\n"
     "            proposed.delta.y += normal.y * off;\n"
     "            proposed.delta.z += normal.z * off;"),

    # ⚠️⚠️ The position is read in doubles all the way from the state. Narrowed here, a plane far
    # from spawn cannot be held — which is exactly how the first version of this feature died.
    # ⚠️ Not here: "the pull-back is applied twice". It was written, it SURVIVED, and the reason is
    # worth keeping — `constrainToPlane` is IDEMPOTENT. The second call projects the delta first,
    # which removes the correction the first call had just added, and then adds it back: P(P(d) −
    # n·off) − n·off = P(d) − n·off. So applying it twice is not a bug and needs no guard, which is
    # also why it is safe to run per slice.

    ("*PlanarConstraintTest*",
     "the body's position is narrowed to float before it is measured against the plane",
     SOLVER,
     "        float off = MovementUtils.offPlane(state.locationX(), state.locationY(),"
     " state.locationZ(),\n"
     "                normal, plane.planeConstraintOffset);",
     "        float off = MovementUtils.offPlane((float) state.locationX(),"
     " (float) state.locationY(),\n"
     "                (float) state.locationZ(), normal, (float) plane.planeConstraintOffset);"),
]

GAMETEST_MUTATIONS = [
    ("the solver does not constrain the proposal, so the body walks off its plane",
     SOLVER,
     "                scratch.proposed.intoFrame(up, false);\n"
     "                constrainToPlane(state, scratch.proposed, plane);\n",
     "                scratch.proposed.intoFrame(up, false);\n"),

    ("nothing pulls a body back, so anything that shoves it off the plane wins for good",
     SOLVER,
     "        if (off != 0f) {\n"
     "            proposed.delta.x -= normal.x * off;\n"
     "            proposed.delta.y -= normal.y * off;\n"
     "            proposed.delta.z -= normal.z * off;\n"
     "        }",
     ""),

    # ⚠️ RETIRED, and worth saying why rather than leaving a gap. There used to be an entry here for
    # "the plane is nested inside the impact recorder, so being held on it reads as hitting
    # something": the recorder measures what the world refused against what was attempted, and the
    # old wrapper changed the delta AFTER the recorder had taken the request. There is no wrapper
    # now — the pull-back is folded into the proposal before anything sweeps it — so the request the
    # recorder sees already includes the correction and there is no ordering left to get wrong.

    ("the solver reads the author's settings, so a modifier's plane is ignored",
     MOVER,
     "        MoveSolver.step(state, input, env, effective, modes(),",
     "        MoveSolver.step(state, input, env, settings, modes(),"),

    ("the modifier's plane is a normal with no offset, so it holds the body at the world origin",
     MODIFIER,
     "        plane.planeConstraintOffset = offset;",
     "        plane.planeConstraintOffset = 0;"),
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
