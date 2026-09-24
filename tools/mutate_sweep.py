"""Mutation check for a turned body's own sweep — R9.4/R9.5 (doc 43).

A body whose up is not the world's is not moved by Entity.move: its box is stood along its up and
swept here (BoxCast, the separating-axis test extended to time), moved under Entity.move's contract
with Unreal Mover's machinery (OrientedMover: safe move, penetration resolve, slide, two-wall,
step-up), and given what Entity.move does besides colliding (EntityMovementTarget: cobwebs, fall
damage, the block it lands on, stepOn, the blocks it is in). And what is underfoot read along its
down (MoveEnvSampler, EntityMixin.getOnPos), and a landing's bounce reaching the mover — upright
bodies' too, which it never did.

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
SAMPLER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MoveEnvSampler.java"
MOVER_COMPONENT = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
LIVING_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/LivingEntityMixin.java"

TESTS = ["*BoxCastTest*", "*OrientedMoverTest*"]

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- the cast ----
    (TESTS,
     "a sweep stops a skin inside what it meets, so the next move starts inside it",
     CAST,
     "            double reach = reachA + reachB;",
     "            double reach = reachA + reachB - SKIN;"),

    (TESTS,
     "touching counts as overlapping, so a body a hair into a floor is stuck to it",
     CAST,
     "            if (overlap <= SKIN && (Math.abs(v) < EPSILON || s * v <= 0.0)) {",
     "            if (overlap <= 0.0 && (Math.abs(v) < EPSILON || s * v <= 0.0)) {"),

    (TESTS,
     "leaving a box it touches is a touch",
     CAST,
     "            if (overlap <= SKIN && (Math.abs(v) < EPSILON || s * v <= 0.0)) {",
     "            if (overlap <= SKIN && Math.abs(v) < EPSILON) {"),

    (TESTS,
     "a touch counts as starting inside",
     CAST,
     "            if (leastOverlap > SKIN) {",
     "            if (leastOverlap > 0.0) {"),

    (TESTS,
     "closing on a box it touches is a touch before the sweep began",
     CAST,
     "            out.time = Math.max(first, 0.0);",
     "            out.time = first;"),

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

    # ---- what is underfoot, along the body's down ----
    ("a turned body's ground is read under it the world's way up",
     SAMPLER,
     "        BlockPos below = MovementUtils.isWorldUp(up)\n",
     "        BlockPos below = true\n"),

    ("a turned body's ground is read over its feet",
     SAMPLER,
     "                : alongUp(entity, up, -0.5000001);",
     "                : alongUp(entity, up, 0.5000001);"),

    ("the mover samples every body as if it stood up",
     MOVER_COMPONENT,
     "        MoveEnvSampler.sample(entity, env, settings, state.up(new Vector3f()));",
     "        MoveEnvSampler.sample(entity, env, settings);"),

    ("a turned body's feet are in the block blockPosition floors them to",
     SAMPLER,
     "        BlockPos feet = upright ? entity.blockPosition() : alongUp(entity, up, 1.0E-5);",
     "        BlockPos feet = entity.blockPosition();"),

    ("a turned living body is asked vanilla's own ladder question",
     SAMPLER,
     "            env.climbable = upright ? living.onClimbable()\n"
     "                    : CommonHooks.isLivingOnLadder(at, entity.level(), feet, living).isPresent();",
     "            env.climbable = living.onClimbable();"),

    ("what a turned body stands on is under it the world's way up",
     ENTITY_MIXIN,
     "        org.joml.Vector3f up = entitystudio$turnedUp();\n        if (up == null) {\n            return;\n        }\n"
     "        Entity self = (Entity) (Object) this;\n        callback.setReturnValue(",
     "        org.joml.Vector3f up = entitystudio$turnedUp();\n        if (true) {\n            return;\n        }\n"
     "        Entity self = (Entity) (Object) this;\n        callback.setReturnValue("),

    # ---- the landing: a slime block's bounce, a bed's ----
    ("an upright body's landing never reaches its mover",
     ENTITY_MIXIN,
     "        if (!com.lowdragmc.entitystudio.runtime.movement.DrivenEntities.isDriven(entity)) {\n"
     "            original.call(block, level, entity);",
     "        if (true) {\n"
     "            original.call(block, level, entity);"),

    ("what a landing did is never handed over",
     TARGET,
     "            mover.absorbBlockPush(new Vec3(push.x, push.y, push.z));",
     ""),

    ("an ordinary landing is taken for a push",
     TARGET,
     "(float) (after.x - before.x), (float) after.y, (float) (after.z - before.z));",
     "(float) (after.x - before.x), (float) (after.y - before.y), (float) (after.z - before.z));"),

    ("a turned body lands by the world's y",
     TARGET,
     "        boolean turned = !com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up);\n"
     "        Vector3f v = new Vector3f();",
     "        boolean turned = false;\n"
     "        Vector3f v = new Vector3f();"),

    ("a turned body's landing never asks the block",
     TARGET,
     "        if (result.verticalCollision) {\n            landOn(",
     "        if (false) {\n            landOn("),

    # ---- the rest of Entity.move: footsteps, the fall a clip forgives, the fire checks ----
    # ⚠️ Not here, because nothing reaches it: the climb a ladder adds to the distance walked
    # (`climbed`) — a turned body climbing a ladder and being heard doing it has no test.
    ("a turned body never steps",
     TARGET,
     "        stepSounds(vanilla, up, result, under, state, asked);\n",
     ""),

    ("a turned body's steps are counted by the world's horizontal",
     TARGET,
     "        Vector3f moved = com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(up,\n"
     "                new Vector3f((float) result.mx, (float) result.my, (float) result.mz));",
     "        Vector3f moved = new Vector3f((float) result.mx, (float) result.my, (float) result.mz);"),

    ("a fast fall through water is never forgiven",
     TARGET,
     "        forgiveTheFallThroughWhatStopsIt(x0, y0, z0, result);\n",
     ""),

    ("the fire checks never close a turned body's move",
     TARGET,
     "        fireChecks(vanilla);\n",
     ""),

    # ---- a sneaking player at an edge ----
    ("a sneaking turned player walks off the edge",
     TARGET,
     "        asked = backOffFromEdge(asked, up, frame);\n",
     ""),

    ("a turned player keeps off an edge whether it sneaks or not",
     TARGET,
     "                || !((com.lowdragmc.entitystudio.mixin.PlayerInvoker) player).entitystudio$isStayingOnGroundSurface()",
     "                || !true"),

    # ---- the limbs vanilla draws, stepped by the mover once it has moved the body ----
    ("the mover never strides a driven body's limbs",
     MOVER_COMPONENT,
     "            strideVanillaLimbs(entity);\n",
     ""),

    ("vanilla's own stride runs as well",
     LIVING_MIXIN,
     "        if (DrivenEntities.isDriven((LivingEntity) (Object) this)) {\n            callback.cancel();",
     "        if (false) {\n            callback.cancel();"),

    ("a turned body's stride is measured the world's horizontal way",
     MOVER_COMPONENT,
     "        com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(upDirection(new Vector3f()), came);\n",
     ""),

    # ---- a teleport into something ----
    ("a turned body's teleport is resolved the world's way up",
     TARGET,
     "        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {\n"
     "            return teleportResolved(x, y, z);\n        }",
     "        if (true) {\n            return teleportResolved(x, y, z);\n        }"),

    ("the mover never says which way is up when it teleports",
     MOVER_COMPONENT,
     "!aimed.teleportResolved(x, y, z, state.up(new Vector3f()))",
     "!aimed.teleportResolved(x, y, z)"),

    ("a blocked turned teleport is lifted down its down",
     TARGET,
     "            double atX = x + up.x() * lift;",
     "            double atX = x - up.x() * lift;"),

    ("the ground at an edge is looked for down the world's down",
     TARGET,
     "        Vector3f at = com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(up,\n"
     "                new Vector3f((float) x, (float) -depth, (float) z));",
     "        Vector3f at = new Vector3f((float) x, (float) -depth, (float) z);"),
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
