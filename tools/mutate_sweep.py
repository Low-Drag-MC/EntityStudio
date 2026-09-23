"""Mutation check for a turned body's own sweep — R9.4/R9.5 (doc 43).

A body whose up is not the world's is not moved by Entity.move: its box is stood along its up and
swept here (BoxCast, the separating-axis test extended to time), moved under Entity.move's contract
with Unreal Mover's machinery (OrientedMover: safe move, penetration resolve, slide, two-wall,
step-up), and given what Entity.move does besides colliding (EntityMovementTarget: cobwebs, fall
damage, stepOn, the blocks it is in).

    python tools/mutate_sweep.py             # the JUnit table
    python tools/mutate_sweep.py --gametest  # the GameTest table (one full run per entry)
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

SWEEP = "src/main/java/com/lowdragmc/entitystudio/core/movement/sweep/"
CAST = SWEEP + "BoxCast.java"
MOVER = SWEEP + "OrientedMover.java"
BOX = SWEEP + "OrientedBox.java"
LIST = SWEEP + "BoxList.java"
TARGET = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/EntityMovementTarget.java"
ENTITY_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/EntityMixin.java"

TESTS = ["*BoxCastTest*", "*OrientedMoverTest*"]

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the cast ----
    (TESTS,
     "touching counts as overlapping, so a body on a floor is stuck to it",
     CAST,
     "            double reach = reachA + reachB - SKIN;",
     "            double reach = reachA + reachB;"),

    (TESTS,
     "the edge-to-edge axes are never looked at",
     CAST,
     "            if (!state.testCross(0.0, az, -ay) || !state.testCross(-az, 0.0, ax)\n"
     "                    || !state.testCross(ay, -ax, 0.0)) {",
     "            if (false) {"),

    (TESTS,
     "the turned box's own faces are never looked at",
     CAST,
     "            if (!state.test(a[i * 3], a[i * 3 + 1], a[i * 3 + 2])) {",
     "            if (false) {"),

    (TESTS,
     "the way out of an overlap points into it",
     CAST,
     "                outNx = -side * lx;\n                outNy = -side * ly;\n                outNz = -side * lz;",
     "                outNx = side * lx;\n                outNy = side * ly;\n                outNz = side * lz;"),

    (TESTS,
     "the contact normal points into the surface",
     CAST,
     "                firstNx = -side * lx;\n                firstNy = -side * ly;\n                firstNz = -side * lz;",
     "                firstNx = side * lx;\n                firstNy = side * ly;\n                firstNz = side * lz;"),

    (TESTS,
     "the first touch is taken as the last",
     CAST,
     "            if (enter > first) {",
     "            if (enter < first || first == Double.NEGATIVE_INFINITY) {"),

    (TESTS,
     "a box's reach ignores that it is turned",
     BOX,
     "        return e0 * Math.abs(axes[k]) + e1 * Math.abs(axes[3 + k]) + e2 * Math.abs(axes[6 + k]);",
     "        return k == 1 ? e1 : e0;"),

    (TESTS,
     "the box is centred on its feet rather than stood on them",
     BOX,
     "        this.x = x + axes[3] * halfHeight;\n        this.y = y + axes[4] * halfHeight;\n"
     "        this.z = z + axes[5] * halfHeight;",
     "        this.x = x;\n        this.y = y;\n        this.z = z;"),

    (TESTS,
     "among the boxes the latest touch wins",
     LIST,
     "        return a.time < b.time;",
     "        return a.time > b.time;"),

    # ---- the move ----
    (TESTS,
     "nothing slides: a blocked move stops dead",
     MOVER,
     "        floor |= recordFloor && noteFloor(box, hit, dx, dy, dz, s);\n        // what is left, along the surface",
     "        if (true) {\n            return floor;\n        }\n        // what is left, along the surface"),

    (TESTS,
     "a second surface stops the slide rather than turning it along the crease",
     MOVER,
     "        twoWall(slideX, slideY, slideZ, hit, s.firstNormal, dx, dy, dz, slide);",
     "        slide[0] = slide[1] = slide[2] = 0.0;"),

    (TESTS,
     "a box starting inside something is never pushed out",
     MOVER,
     "            if (!resolvePenetration(box, world, hit, s)) {",
     "            if (true) {"),

    (TESTS,
     "no step is ever tried",
     MOVER,
     "        if (stepHeight > 0.0 && (wasOnGround || (blockedAlongUp && askedUp < 0.0))",
     "        if (false && (wasOnGround || (blockedAlongUp && askedUp < 0.0))"),

    (TESTS,
     "a step is tried in the air too",
     MOVER,
     "        if (stepHeight > 0.0 && (wasOnGround || (blockedAlongUp && askedUp < 0.0))",
     "        if (stepHeight > 0.0 && (true || (blockedAlongUp && askedUp < 0.0))"),

    (TESTS,
     "a step lands on a top too steep to stand on",
     MOVER,
     "        if (walkable < WALKABLE_COSINE) {\n            return false;\n        }\n        double rise",
     "        double rise"),

    (TESTS,
     "a step that gets no further is taken anyway",
     MOVER,
     "            if (stepUp(s.stepped, world, dx, dy, dz, askedUp, stepHeight, s)\n"
     "                    && acrossSq(s.stepped, startX, startY, startZ) > acrossSq(box, startX, startY, startZ)) {",
     "            if (stepUp(s.stepped, world, dx, dy, dz, askedUp, stepHeight, s)) {"),

    (TESTS,
     "on the ground whenever anything along up stopped it, going up included",
     MOVER,
     "        out.onGround = out.verticalCollision && askedUp < 0.0;",
     "        out.onGround = out.verticalCollision;"),

    (TESTS,
     "the vertical is the world's y rather than the body's up",
     MOVER,
     "        madeUp = out.mx * ux + out.my * uy + out.mz * uz;",
     "        madeUp = out.my;"),

    ("*ImpactRecorderTest*",
     "an impact on a turned body is measured against the world's up",
     "src/main/java/com/lowdragmc/entitystudio/runtime/movement/ImpactRecorder.java",
     "        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {\n"
     "            record(delta, out.moved, out);",
     "        if (true) {\n"
     "            record(delta, out.moved, out);"),
]

# (label, path, old, new) — one full runGameTestServer each
GAMETEST_MUTATIONS = [
    ("a turned body is moved by Entity.move as if it stood up",
     TARGET,
     "        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {\n"
     "            sweep(delta, out);\n            return;\n        }\n        out.reset();",
     "        if (true) {\n            sweep(delta, out);\n            return;\n        }\n        out.reset();"),

    ("a turned body's fall is never counted or spent",
     TARGET,
     "        vanilla.entitystudio$checkFallDamage(alongUp, result.onGround, state, under);\n",
     ""),

    ("the blocks a turned body is in never touch it",
     TARGET,
     "        vanilla.entitystudio$tryCheckInsideBlocks();\n",
     ""),

    ("a cobweb's slowdown is ignored",
     TARGET,
     "        Vector3f asked = stuck(vanilla, delta, up);",
     "        Vector3f asked = delta;"),

    ("the box a turned body is known by stands the world's way up",
     ENTITY_MIXIN,
     "        org.joml.Vector3f up = entitystudio$turnedUp();\n        if (up == null) {\n            return;\n        }\n"
     "        Entity self = (Entity) (Object) this;\n        var box = new",
     "        org.joml.Vector3f up = entitystudio$turnedUp();\n        if (true) {\n            return;\n        }\n"
     "        Entity self = (Entity) (Object) this;\n        var box = new"),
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
