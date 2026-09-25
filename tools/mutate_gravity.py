"""Mutation check for gravity and up — R9 (doc 43).

Unreal's rules for resolving a body's gravity and up (`MoverComponent.cpp:2257-2300`), kept in the
state (so replayed, saved and sent), changed by two instant effects, resolved into the environment at
the top of every step, and handed to the mixer.

    python tools/mutate_gravity.py
"""
import importlib.util
import pathlib
import sys

_notify = importlib.util.spec_from_file_location(
    "_mutate_notify", pathlib.Path(__file__).with_name("mutate_notify.py"))
_mod = importlib.util.module_from_spec(_notify)
_notify.loader.exec_module(_mod)

CORE = "src/main/java/com/lowdragmc/entitystudio/core/movement/"
OVERRIDES = CORE + "GravityOverrides.java"
STATE = CORE + "MoveState.java"
SOLVER = CORE + "MoveSolver.java"
UTILS = CORE + "MovementUtils.java"
SET_GRAVITY = CORE + "instant/SetGravityEffect.java"
SET_UP = CORE + "instant/SetUpDirectionEffect.java"
INTENT = CORE + "MoveIntent.java"
GRAPH = CORE + "graph/MoveGraphContext.java"
MOVER = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/MovementComponent.java"
DRAWN = "src/main/java/com/lowdragmc/entitystudio/runtime/movement/DrawnFrame.java"
DIRECTION = "src/main/java/com/lowdragmc/entitystudio/runtime/eventgraph/EsEventNodes.java"
ENTITY_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/EntityMixin.java"
LIVING_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/LivingEntityMixin.java"
PROJECTILE_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/ProjectileMixin.java"
ARROW_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/AbstractArrowMixin.java"
THROWN_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/ThrowableProjectileMixin.java"

# ⚠️ both: "*GravityTest*" does not match GravityFrameTest, and the first sweep of the R9.2 entries
# ran without it — ten survivors that were the pattern, not the tests
TESTS = ["*GravityTest*", "*GravityFrameTest*", "*GravityModesTest*"]
MOVER_TESTS = "*MoverGravityTest*"
DRAWN_TESTS = "*DrawnFrameTest*"
DIRECTION_TESTS = "*CalculateDirectionTest*"

# (suites, label, path, old, new)
MUTATIONS = [
    # ---- Unreal's rules ----
    (TESTS,
     "up does not follow gravity",
     OVERRIDES,
     "        return hasGravity ? MovementUtils.upFromGravity(gravity, dest) : dest.set(0f, 1f, 0f);",
     "        return dest.set(0f, 1f, 0f);"),

    # ⚠️ the review of 2026-09-25: a world pulling upward (a negative GRAVITY attribute) turned the
    # body over and then pulled it down its new down
    (TESTS,
     "up is worked out from the world's signed pull, so a world pulling upward stands the body on its head",
     CORE + "MoveEnv.java",
     "        overrides.upDirection(up);",
     "        if (overrides.hasUp()) {\n            overrides.upDirection(up);\n        } else {\n"
     "            MovementUtils.upFromGravity(gravityAcceleration, up);\n        }"),

    (TESTS,
     "a gravity too large to square has no up",
     UTILS,
     "        float x = gravity.x() / largest;\n"
     "        float y = gravity.y() / largest;\n"
     "        float z = gravity.z() / largest;\n",
     "        float x = gravity.x();\n"
     "        float y = gravity.y();\n"
     "        float z = gravity.z();\n"),

    (TESTS,
     "a zero gravity override is ignored",
     OVERRIDES,
     "        return hasGravity ? dest.set(gravity) : dest.set(0f, -worldMagnitude, 0f);",
     "        return hasGravity && gravity.lengthSquared() > 0f ? dest.set(gravity)"
     " : dest.set(0f, -worldMagnitude, 0f);"),

    (TESTS,
     "a zero up keeps the override",
     OVERRIDES,
     "        if (!override || direction.lengthSquared() < 1e-12f) {",
     "        if (!override) {"),

    (TESTS,
     "up is not normalised",
     OVERRIDES,
     "        float length = Math.abs(lengthSq - 1f) < 1e-6f ? 1f : (float) Math.sqrt(lengthSq);",
     "        float length = 1f;"),

    (TESTS,
     "a unit up is normalised again, so it does not survive the wire",
     OVERRIDES,
     "        float length = Math.abs(lengthSq - 1f) < 1e-6f ? 1f : (float) Math.sqrt(lengthSq);",
     "        float length = (float) Math.sqrt(lengthSq);"),

    (TESTS,
     "a NaN gravity is taken",
     OVERRIDES,
     "        if (!accel.isFinite()) {\n            return false;",
     "        if (false) {\n            return false;"),

    (TESTS,
     "an infinite up is taken",
     OVERRIDES,
     "        if (!direction.isFinite()) {\n            return false;",
     "        if (false) {\n            return false;"),

    (TESTS,
     "clearing keeps the override",
     OVERRIDES,
     "            boolean changed = hasGravity;\n            hasGravity = false;",
     "            boolean changed = hasGravity;"),

    (TESTS,
     "the same override again says it changed something",
     OVERRIDES,
     "        boolean changed = !hasGravity || !gravity.equals(accel);",
     "        boolean changed = true;"),

    (TESTS,
     "two different overrides match",
     OVERRIDES,
     "        return hasGravity == other.hasGravity && gravity.equals(other.gravity)\n"
     "                && hasUp == other.hasUp && up.equals(other.up);",
     "        return hasGravity == other.hasGravity && hasUp == other.hasUp;"),

    (TESTS,
     "the up override is not sent",
     OVERRIDES,
     "        out.bool(hasUp);\n        if (hasUp) {",
     "        out.bool(false);\n        if (false) {"),

    # ---- in the state ----
    (TESTS,
     "a snapshot drops the overrides",
     STATE,
     "        gravity.copyFrom(other.gravity);\n",
     ""),

    (TESTS,
     "states with different gravity match",
     STATE,
     "        if (!gravity.matches(other.gravity)) {\n            return false;\n        }\n",
     ""),

    # ---- resolved for the step ----
    (TESTS,
     "the step never resolves up",
     SOLVER,
     "        env.resolveGravity(state.gravity);\n",
     ""),

    (TESTS,
     "straight down is no turn at all",
     UTILS,
     "            return up.y() >= 0f ? dest.identity() : dest.set(1f, 0f, 0f, 0f);   // a half turn about x",
     "            return dest.identity();"),

    (TESTS,
     "the turn is by the whole angle rather than half of it",
     UTILS,
     "        double half = StrictMath.atan2(sin, up.y()) * 0.5;",
     "        double half = StrictMath.atan2(sin, up.y());"),

    # ---- the modes run in the body's frame (R9.3) ----
    (TESTS,
     "the solver never turns into the body's frame",
     SOLVER,
     "            boolean turned = !MovementUtils.isWorldUp(up);",
     "            boolean turned = false;"),

    (TESTS,
     "the velocity is not turned into the body's frame on the way in",
     SOLVER,
     "            if (turned) {\n                MovementUtils.worldToLocal(up, state.velocity);\n",
     "            if (turned) {\n"),

    (TESTS,
     "the stick stays in the world",
     SOLVER,
     "                MovementUtils.worldToLocal(up, state.velocity);\n"
     "                MovementUtils.worldToLocal(up, scratch.slice.intent);\n            }",
     "                MovementUtils.worldToLocal(up, state.velocity);\n            }"),

    (TESTS,
     "the velocity is left in the body's frame on the way out",
     SOLVER,
     "            // it, for what reads it below\n            intoFrame(state, scratch, up, turned, false);",
     "            // it, for what reads it below\n"),

    (TESTS,
     "the mixer's vertical in the body's frame is the world's up",
     SOLVER,
     "                mixer.mixProposedMoves(scratch.layered, LOCAL_UP, scratch.slice.dt, settings,",
     "                mixer.mixProposedMoves(scratch.layered, env.up, scratch.slice.dt, settings,"),

    (TESTS,
     "a platform's carry is taken as the body's",
     SOLVER,
     "            tracked.sweep(scratch.carry, env.up, scratch.sweep);",
     "            tracked.sweep(MovementUtils.worldToLocal(env.up, scratch.carry), env.up, scratch.sweep);"),

    (TESTS,
     "the last word is had in the body's frame",
     SOLVER,
     "                intoFrame(state, scratch, up, turned, false);\n"
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);",
     "                scratch.processGeneratedMovement.process(state, scratch.slice, scratch.proposed);"),

    (TESTS,
     "the sweep takes the body's frame for the world",
     SOLVER,
     "            inner.sweep(MovementUtils.localToWorld(up, world.set(delta)), up, out);",
     "            inner.sweep(world.set(delta), up, out);"),

    (TESTS,
     "what moved is left in the world",
     SOLVER,
     "            MovementUtils.worldToLocal(up, out.moved);\n",
     ""),

    (TESTS,
     "a world push is taken as the body's",
     CORE + "layered/LinearVelocityMove.java",
     "            com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(env.up, out.velocity);",
     ""),

    (TESTS,
     "a dash on a wall commits to the body's frame as if it were the world",
     CORE + "layered/LinearVelocityMove.java",
     "            com.lowdragmc.entitystudio.core.movement.MovementUtils.localToWorld(\n"
     "                    state.up(new Vector3f()), velocity);",
     ""),

    (TESTS,
     "a jump on a wall goes up the world",
     CORE + "instant/JumpImpulseEffect.java",
     "        if (com.lowdragmc.entitystudio.core.movement.MovementUtils.isWorldUp(up)) {",
     "        if (true) {"),

    (TESTS,
     "an overridden gravity pulls with the world's strength",
     CORE + "MoveEnv.java",
     "        if (!overridden) {\n            return velocityY <= 0f ? descentGravity : gravity;",
     "        if (true) {\n            return velocityY <= 0f ? descentGravity : gravity;"),

    (TESTS,
     "slow falling does not cap an overridden gravity",
     CORE + "MoveEnv.java",
     "        descentPull = descentGravity < gravity ? Math.min(pull, descentGravity) : pull;",
     "        descentPull = pull;"),

    (TESTS,
     "the pull is the whole gravity rather than its part along up",
     CORE + "MoveEnv.java",
     "        pull = -gravityAcceleration.dot(up);",
     "        pull = gravityAcceleration.length();"),

    # ---- the effects ----
    (TESTS,
     "the gravity effect says nothing changed",
     SET_GRAVITY,
     "        return state.turningWithUp(() -> state.gravity.setGravity(override, gravity));",
     "        state.gravity.setGravity(override, gravity);\n        return false;"),

    # ⚠️ Killed only by a flip from one turned up to another: from the world's up there is no twist,
    # and a test that only ever flipped away from the world's up could not see this at all
    (TESTS,
     "turning gravity does not turn the body with it",
     SET_GRAVITY,
     "        return state.turningWithUp(() -> state.gravity.setGravity(override, gravity));",
     "        return state.gravity.setGravity(override, gravity);"),

    (TESTS,
     "the gravity effect's copy shares its vector",
     SET_GRAVITY,
     "        copy.gravity.set(gravity);",
     "        copy.gravity.set(0f, 0f, 0f);"),

    (TESTS,
     "the gravity effect does not cross the wire",
     SET_GRAVITY,
     "        override = in.bool();\n        gravity.set(in.f32(), in.f32(), in.f32());",
     "        in.bool();\n        in.f32();\n        in.f32();\n        in.f32();"),

    (TESTS,
     "the up effect overrides nothing",
     SET_UP,
     "        return state.turningWithUp(() -> state.gravity.setUp(override, up));",
     "        return false;"),

    (TESTS,
     "turning up does not turn the body with it",
     SET_UP,
     "        return state.turningWithUp(() -> state.gravity.setUp(override, up));",
     "        return state.gravity.setUp(override, up);"),

    # ---- a body turned with its up (R9.6) ----
    (TESTS,
     "the twist is never taken",
     STATE,
     "                yaw = MovementUtils.wrapDegrees(yaw + MovementUtils.twistDegrees(before, after, yaw));\n",
     ""),

    (TESTS,
     "the twist is taken the wrong way round",
     UTILS,
     "        return wrapDegrees((float) -StrictMath.toDegrees(theta));",
     "        return wrapDegrees((float) StrictMath.toDegrees(theta));"),

    (TESTS,
     "a flip onto the ceiling turns about a fixed axis rather than the body's forward",
     UTILS,
     "                fromFrame.transform(Orientation.forward(yaw, 0f, new Vector3f())), new org.joml.Quaternionf());",
     "                new Vector3f(1f, 0f, 0f), new org.joml.Quaternionf());"),

    (TESTS,
     "opposite ups are no turn at all",
     UTILS,
     "            if (cos >= 0.0) {\n                return dest.identity();\n            }\n",
     "            if (true) {\n                return dest.identity();\n            }\n"),

    (TESTS,
     "the arc is by the whole angle rather than half of it",
     UTILS,
     "        double half = StrictMath.atan2(sin, cos) * 0.5;",
     "        double half = StrictMath.atan2(sin, cos);"),

    # ---- the angles are the body's own (R9.2) ----

    (TESTS,
     "the world orientation is the angles alone",
     STATE,
     "        return dest.premul(worldToGravity(new org.joml.Quaternionf()));",
     "        return dest;"),

    (TESTS,
     "the facing asked for is not turned into the body's frame",
     UTILS,
     "            Vector3f direction = worldToLocal(up, SCRATCH_V.get().set(input.orientationIntent));",
     "            Vector3f direction = SCRATCH_V.get().set(input.orientationIntent);"),

    (TESTS,
     "a request's push stays in the body's frame",
     INTENT,
     "            mover.addInputVector(MovementUtils.localToWorld(up, push));",
     "            mover.addInputVector(push);"),

    (TESTS,
     "a request's facing stays in the body's frame",
     INTENT,
     "        mover.setOrientationIntent(MovementUtils.localToWorld(up, facing));",
     "        mover.setOrientationIntent(facing);"),

    (TESTS,
     "a request's velocity stays in the body's frame",
     INTENT,
     "            mover.setVelocityInput(MovementUtils.localToWorld(up, velocity));",
     "            mover.setVelocityInput(velocity);"),

    (TESTS,
     "local to world turns the wrong way",
     UTILS,
     "        return isWorldUp(up) ? v : worldToGravity(up, SCRATCH_Q.get()).transform(v);",
     "        return isWorldUp(up) ? v : worldToGravity(up, SCRATCH_Q.get()).conjugate().transform(v);"),

    # ---- the mover ----
    (MOVER_TESTS,
     "the mover's gravity ignores the override",
     MOVER,
     "        return state.gravity.gravityAcceleration(env.gravity, dest);",
     "        return dest.set(0f, -env.gravity, 0f);"),

    (MOVER_TESTS,
     "the mover's up ignores the override",
     MOVER,
     "        return state.gravity.upDirection(dest);",
     "        return dest.set(0f, 1f, 0f);"),

    (MOVER_TESTS,
     "the inverse transform is the same one",
     MOVER,
     "        return worldToGravity(dest).conjugate();",
     "        return worldToGravity(dest);"),

    (MOVER_TESTS,
     "speed is the world's horizontal on a wall",
     MOVER,
     "        float along = state.velocity.dot(state.up(new Vector3f()));\n"
     "        return (float) Math.sqrt(Math.max(0f, state.velocity.lengthSquared() - along * along));",
     "        return state.horizontalSpeed();"),

    (MOVER_TESTS,
     "vertical speed is the world's y on a wall",
     MOVER,
     "        return state.velocity.dot(state.up(new Vector3f()));",
     "        return state.velocity.y;"),

    # ---- the drawn frame (R9.6) ----
    (DRAWN_TESTS,
     "a flip is cut rather than drawn",
     DRAWN,
     "        length = Math.max(1f, blendTicks * Math.min(1f, turn / QUARTER_TURN));",
     "        length = 1f;"),

    (DRAWN_TESTS,
     "a flip is not eased",
     DRAWN,
     "        float eased = length > 1f ? t * t * (3f - 2f * t) : t;",
     "        float eased = t;"),

    (DRAWN_TESTS,
     "a one-tick step is eased too, and stalls at every tick",
     DRAWN,
     "        float eased = length > 1f ? t * t * (3f - 2f * t) : t;",
     "        float eased = t * t * (3f - 2f * t);"),

    (DRAWN_TESTS,
     "a blend starts from the simulation's old frame rather than the drawing",
     DRAWN,
     "        evaluate(clock - 1f, from);\n",
     "        from.set(to);\n"),

    (DRAWN_TESTS,
     "the twist is left in where the frame starts",
     DRAWN,
     "        if (twistDegrees != 0f) {\n            from.mul(",
     "        if (false) {\n            from.mul("),

    (DRAWN_TESTS,
     "the first up is blended to from the world's",
     DRAWN,
     "            to.set(scratch);\n            from.set(scratch);",
     "            to.set(scratch);\n            from.identity();"),

    (DRAWN_TESTS,
     "upright while still turning back",
     DRAWN,
     "        return isSettled(time) && MovementUtils.isWorldUp(up);",
     "        return MovementUtils.isWorldUp(up);"),

    # ---- an animation graph reads a direction about the body's up ----
    (DIRECTION_TESTS,
     "a direction is read about the world's up on a wall",
     DIRECTION,
     "                com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(\n"
     "                        new Vector3f(up).normalize(), local);",
     ""),

    (DIRECTION_TESTS,
     "an unwired up is normalised into nothing",
     DIRECTION,
     "            if (up.lengthSquared() > 1e-12f) {\n"
     "                com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal(",
     "            if (true) {\n"
     "                com.lowdragmc.entitystudio.core.movement.MovementUtils.worldToLocal("),
]

# (label, path, old, new) — one full runGameTestServer each
GAMETEST_MUTATIONS = [
    ("the eyes stay up the world's up",
     ENTITY_MIXIN,
     "    private void entitystudio$eyesUpTheBodysUp(\n"
     "            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {\n"
     "        org.joml.Vector3f up = entitystudio$turnedUp();",
     "    private void entitystudio$eyesUpTheBodysUp(\n"
     "            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {\n"
     "        org.joml.Vector3f up = null;"),

    ("the eyes between ticks stay up the world's up",
     ENTITY_MIXIN,
     "            float partialTicks,\n"
     "            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {\n"
     "        org.joml.Vector3f up = entitystudio$turnedUp();",
     "            float partialTicks,\n"
     "            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {\n"
     "        org.joml.Vector3f up = null;"),

    ("a look is left in the body's frame",
     ENTITY_MIXIN,
     "            float xRot, float yRot,\n"
     "            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {\n"
     "        org.joml.Vector3f up = entitystudio$turnedUp();",
     "            float xRot, float yRot,\n"
     "            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.world.phys.Vec3> callback) {\n"
     "        org.joml.Vector3f up = null;"),

    ("a mover never tells the entity it is turned",
     MOVER,
     "            if (body.esBodyFrame() != this) {\n                body.esSetBodyFrame(this);\n            }",
     "            if (false) {\n                body.esSetBodyFrame(this);\n            }"),

    ("a body back upright is never told",
     MOVER,
     "        } else if (body.esBodyFrame() == this) {\n            body.esSetBodyFrame(null);\n        }",
     "        }"),

    ("a stopped mover leaves its frame on the entity",
     MOVER,
     "        if (entity != null && IESEntity.of(entity).esBodyFrame() == this) {\n"
     "            IESEntity.of(entity).esSetBodyFrame(null);\n        }",
     ""),

    ("a server takes a client's time to draw a flip",
     MOVER,
     "            float blendTicks = entity.level().isClientSide ? upBlendTime * 20f : 1f;",
     "            float blendTicks = upBlendTime * 20f;"),

    # ---- the vanilla that measures from the feet or the eyes the world's way up ----
    ("a turned body's eyes are looked for at the height above its feet",
     ENTITY_MIXIN,
     "        return entitystudio$turnedUp() == null ? original.call(self) : self.getEyePosition().y;",
     "        return original.call(self);"),

    ("a turned body's eyes are looked for over its feet",
     ENTITY_MIXIN,
     "        return original.call(eye.x, y, eye.z);",
     "        return original.call(x, y, z);"),

    ("a turned body shoots by its angles the world's way up",
     PROJECTILE_MIXIN,
     "        Vector3f up = IESEntity.of(shooter).esTurnedUp();\n        if (up == null) {",
     "        Vector3f up = IESEntity.of(shooter).esTurnedUp();\n        if (true) {"),

    ("a turned body on the ground lends its shot its motion along its up",
     PROJECTILE_MIXIN,
     "        if (shooter.onGround()) {\n            carried.y = 0f;\n        }\n",
     ""),

    ("an arrow leaves a turned body from over its feet",
     ARROW_MIXIN,
     "        Vector3f up = IESEntity.of(owner).esTurnedUp();\n        if (up != null) {",
     "        Vector3f up = IESEntity.of(owner).esTurnedUp();\n        if (false) {"),

    ("a snowball leaves a turned body from over its feet",
     THROWN_MIXIN,
     "        Vector3f up = IESEntity.of(shooter).esTurnedUp();\n        if (up != null) {",
     "        Vector3f up = IESEntity.of(shooter).esTurnedUp();\n        if (false) {"),

    ("what a turned player drops is left at its feet and thrown the world's way",
     "src/main/java/com/lowdragmc/entitystudio/mixin/PlayerMixin.java",
     "        if (item == null || up == null) {\n            return;\n        }\n        Vec3 eye =",
     "        if (true) {\n            return;\n        }\n        Vec3 eye ="),

    ("what a turned player drops is thrown by its angles the world's way",
     "src/main/java/com/lowdragmc/entitystudio/mixin/PlayerMixin.java",
     "        item.setDeltaMovement(world.x, world.y, world.z);\n",
     ""),

    ("a rider is not in its mount's frame",
     ENTITY_MIXIN,
     "        return vehicle == null ? null : IESEntity.of(vehicle).esBodyFrame();",
     "        return null;"),

    ("a rider is seated the world's way up",
     ENTITY_MIXIN,
     "        Entity self = (Entity) (Object) this;\n"
     "        net.minecraft.world.phys.Vec3 seat = self.getPassengerRidingPosition(passenger)",
     "        if (true) {\n            return;\n        }\n"
     "        Entity self = (Entity) (Object) this;\n"
     "        net.minecraft.world.phys.Vec3 seat = self.getPassengerRidingPosition(passenger)"),

    ("line of sight is from over the feet, turned or not",
     LIVING_MIXIN,
     "                && com.lowdragmc.entitystudio.runtime.entity.IESEntity.of(other).esTurnedUp() == null) {\n"
     "            return;",
     "                || true) {\n"
     "            return;"),
]

SHADOW = "src/main/java/com/lowdragmc/entitystudio/client/render/TurnedShadow.java"
SHADOW_LAYERS = "src/main/java/com/lowdragmc/entitystudio/client/render/ShadowLayers.java"
DISPATCHER_MIXIN = "src/main/java/com/lowdragmc/entitystudio/mixin/client/EntityRenderDispatcherMixin.java"

MUTATIONS += [
    ("*ShadowLayersTest*",
     "feet a hair inside the face they stand on are floored into the layer below",
     SHADOW_LAYERS,
     "        double nudged = feet + 1.0E-4;",
     "        double nudged = feet;"),

    ("*ShadowLayersTest*",
     "a face above the feet is shaded",
     SHADOW_LAYERS,
     "        return face <= Math.floor(nudged) && face >= Math.floor(nudged - reach);",
     "        return face <= Math.floor(nudged) + 1 && face >= Math.floor(nudged - reach);"),

    ("*ShadowLayersTest*",
     "a shadow reaches down without end",
     SHADOW_LAYERS,
     "        return face <= Math.floor(nudged) && face >= Math.floor(nudged - reach);",
     "        return face <= Math.floor(nudged);"),

    ("*ShadowLayersTest*",
     "feet a hair inside make the shadow darker than on the face",
     SHADOW_LAYERS,
     "        return Math.max(0.0, feet - face);",
     "        return feet - face;"),
]

# (label, path, old, new) — one es_wall_walk each, headless
UITEST_MUTATIONS = [
    ("a turned body casts no shadow",
     DISPATCHER_MIXIN,
     "            com.lowdragmc.entitystudio.client.render.TurnedShadow.render(stack, buffers, entity, weight,\n"
     "                    partialTicks, level, size, frame);",
     ""),

    ("a turned body's shadow is looked for from the block its feet floor into",
     SHADOW,
     "                    double depth = c == 0 ? -1.0 : reach + 1.0;",
     "                    double depth = c == 0 ? 0.0 : reach + 1.0;"),
]


def run_wall_walk(_entry=None):
    """One es_wall_walk through the parallel runner, headless; None when it passed (SURVIVED).

    ⚠️ Seeded from the main checkout's client assets: a worktree's own `runs/` can be stale (see the
    environment notes), and a scenario that dies on a missing asset reads as a mutation killed.
    """
    import subprocess
    main_checkout = pathlib.Path(__file__).resolve().parents[1]
    while main_checkout.parent.name == "worktrees":
        main_checkout = main_checkout.parent.parent.parent
    proc = subprocess.run(
        _mod.launcher() + ["runParTest", "verifyParTest", "-PldTest=es_wall_walk", "-PldTestJobs=1",
                           "-PldTestHeadless",
                           "-PldMpSeedFrom=" + str(main_checkout / "runs" / "client" / "ldlib2"),
                           "--console=plain"],
        capture_output=True, **_mod.DECODE, timeout=1800)
    text = proc.stdout + proc.stderr
    if _mod.compile_failed(text):
        return ["(COMPILE FAILED — the mutation is invalid, not killed)"]
    report = pathlib.Path("build/ldlib2-uitest-par/report.txt")
    said = report.read_text(encoding="utf-8", errors="replace") if report.is_file() else ""
    if proc.returncode == 0 and "PASS (1/1" in said:
        return None
    lines = [line.strip() for line in said.splitlines() if "FAIL" in line or "ERR" in line]
    return lines[:5] or ["(failed with no recognisable report)"]


def main_uitest(only=None):
    table = _mod.select(UITEST_MUTATIONS, only, 0)
    if not table:
        print("no uitest mutation label contains", repr(only))
        return
    fails = run_wall_walk()
    if fails:
        print("ABORTED: es_wall_walk does not pass unmutated:", *fails[:5], sep="\n  ")
        return
    print("baseline   green")
    _mod.sweep(table, run_wall_walk, lambda entry: entry)


main = _mod.main

if __name__ == "__main__":
    _mod.MUTATIONS = MUTATIONS
    _mod.GAMETEST_MUTATIONS = GAMETEST_MUTATIONS
    only = _mod.argv_value("--only")
    if "--gametest" in sys.argv:
        _mod.main_gametest(only)
    elif "--uitest" in sys.argv:
        main_uitest(only)
    else:
        main(only)
