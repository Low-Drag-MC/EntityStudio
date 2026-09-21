"""Mutation check for the planar constraint — Unreal's bConstrainToPlane, in two halves.

The direction half lives in the solver (what is about to be executed) and the location half beside
the executor (where the body actually is), because `MoveState` and `MoveEnv` carry no position. Each
half is useless on its own: without the first a constrained body banks speed it may not use, and
without the second anything that moves the body outside a proposal — vanilla's own collision slide,
a shove, a teleport — walks it off the plane for good.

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
SETTINGS = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSettings.java"
SOLVER = "src/main/java/com/lowdragmc/entitystudio/core/movement/MoveSolver.java"
CONSTRAINER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/PlaneConstrainer.java"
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

    ("*MoveSettingsTest*",
     "the derived settings share the author's vector, so a modifier writes the author's plane",
     SETTINGS,
     "        planarConstraintNormal.set(other.planarConstraintNormal);",
     "        planarConstraintNormal = other.planarConstraintNormal;"),

    ("*MoveSettingsTest*",
     "the plane's offset is not carried, so it reverts on every modified tick",
     SETTINGS,
     "        planarConstraintOffset = other.planarConstraintOffset;",
     ""),

    ("*MoveSettingsTest*",
     "the offset is narrowed to float on the way through the copy taken every tick",
     SETTINGS,
     "        planarConstraintOffset = other.planarConstraintOffset;",
     "        planarConstraintOffset = (float) other.planarConstraintOffset;"),
]

GAMETEST_MUTATIONS = [
    ("the solver does not constrain the proposal, so the body walks off its plane",
     SOLVER,
     "            if (settings.planarConstraint) {\n"
     "                MovementUtils.projectOntoPlane(scratch.proposed.velocity,\n"
     "                        settings.planarConstraintNormal);\n"
     "                MovementUtils.projectOntoPlane(scratch.proposed.delta,\n"
     "                        settings.planarConstraintNormal);\n"
     "            }",
     ""),

    # ⚠️ Only the velocity left in. The step is still constrained, so the body stays on its plane —
    # and banks speed it may not use, which is what the third assertion of the walking test reads.
    ("only the step is constrained and the velocity banks speed it may never use",
     SOLVER,
     "                MovementUtils.projectOntoPlane(scratch.proposed.velocity,\n"
     "                        settings.planarConstraintNormal);\n",
     ""),

    # ⚠️⚠️⚠️ The half the solver cannot do. Nothing proposed the shove, so nothing notices it.
    ("nothing pulls a body back, so anything that shoves it off the plane wins for good",
     CONSTRAINER,
     "        adjusted.x -= normal.x * off;\n"
     "        adjusted.y -= normal.y * off;\n"
     "        adjusted.z -= normal.z * off;",
     ""),

    ("the correction is applied the wrong way and pushes the body further off",
     CONSTRAINER,
     "        adjusted.x -= normal.x * off;\n"
     "        adjusted.y -= normal.y * off;\n"
     "        adjusted.z -= normal.z * off;",
     "        adjusted.x += normal.x * off;\n"
     "        adjusted.y += normal.y * off;\n"
     "        adjusted.z += normal.z * off;"),

    # ⚠️⚠️⚠️ The ordering trap: the recorder measures what was refused against what was attempted,
    # and the correction changes what is attempted.
    ("the plane is nested inside the impact recorder, so being held on it reads as hitting something",
     MOVER,
     "                planes.begin(\n"
     "                        impacts.begin(executor, state, input.dt, legs != null && legs.grounded),\n"
     "                        hostEntity(), effective),",
     "                impacts.begin(\n"
     "                        planes.begin(executor, hostEntity(), effective),\n"
     "                        state, input.dt, legs != null && legs.grounded),"),

    ("the constrainer reads the author's settings, so a modifier's plane is ignored",
     MOVER,
     "                        hostEntity(), effective),",
     "                        hostEntity(), settings),"),

    ("the modifier's plane is a normal with no offset, so it holds the body at the world origin",
     MODIFIER,
     "        settings.planarConstraintOffset = offset;",
     "        settings.planarConstraintOffset = 0;"),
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
