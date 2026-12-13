package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MoveCorrection;
import com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsBodyTarget;
import com.lowdragmc.entitystudio.runtime.movement.PhysicsMovementTarget;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.movement.RigidBodyInteraction;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.minebox3d.mc.CollisionCategories;
import com.lowdragmc.minebox3d.mc.LevelBodies;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityShapes;
import com.lowdragmc.minebox3d.mc.sync.BodySyncPayload;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyDef;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.CastHit;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Joint;
import com.lowdragmc.minebox3d.physics.QueryFilter;
import com.lowdragmc.minebox3d.physics.RevoluteJointDef;
import com.lowdragmc.minebox3d.physics.ShapeDef;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * The physics backend (doc 61 §3.2): a body whose mover has it on is a body of its level's physics,
 * moved by the physics — it pushes a crate the default backend stops at, stands and walks as its modes say, weighs a
 * plank down, rides a moving deck, kicks off what it jumps from, is shoved as a body, goes where it is put, and leaves
 * nothing behind when the backend goes off or it goes.
 *
 * <p>Each in a batch of its own and on the level's own ticks, as {@link RigidBaseGameTest}'s are: the physics steps at
 * the end of the level's tick, and bodies sailing off would sail into the next test's area.
 */
@GameTestHolder(EntityStudio.MODID)
public final class PhysicsBackendGameTest {

    private PhysicsBackendGameTest() {}

    /**
     * It pushes a crate the default backend stops at ({@link RigidBaseGameTest#aDrivenBodyWalkingIntoACrateStopsAtIt},
     * the same crate), and walks on behind it — and it is its body in the physics, with no proxy besides.
     */
    @GameTest(template = "empty", batch = "es_physics_crate", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itPushesACrate(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 12);
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 2.4, 4.5));
        Body crate =
                physics(helper).createBody(new BodyDef().type(BodyType.DYNAMIC).position(at.x, at.y, at.z));
        crate.createShape(new ShapeDef().density(20f), Geometry.Box.of(0.4f, 0.4f, 0.4f));
        StudioEntity walker = walker(helper, 3.5, 2.0, 2.0);
        CharacterMovementComponent mover = walker.movement();
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> {
                    helper.assertTrue(PhysicsBodyTarget.movesInThePhysics(walker), "a body of the physics");
                    helper.assertTrue(EntityShapes.isExcluded(walker), "with no proxy besides");
                    walking[0] = true;
                })
                .thenExecuteAfter(20, () -> {
                    walking[0] = false;
                    double went = crate.position(new Vector3d()).z - at.z;
                    double front = walker.getZ() + walker.getBbWidth() / 2;
                    EntityStudio.LOGGER.info(
                            "[es] the physics body pushed the crate {}, its front at {} of the crate's back {}",
                            went,
                            front,
                            at.z - 0.4 + went);
                    helper.assertTrue(went > 1.0, "the crate went along: " + went);
                    helper.assertTrue(front > at.z - 0.4 + 0.5, "and the body behind it: front at " + front);
                    crate.destroy();
                    finish(helper, walker, 7, 12);
                });
    }

    /** It stands where its feet are and walks at its mode's speed, as the default backend does. */
    @GameTest(template = "empty", batch = "es_physics_walk", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itStandsAndWalksAtItsModesSpeed(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 14);
        StudioEntity walker = walker(helper, 3.5, 2.6, 1.5);
        CharacterMovementComponent mover = walker.movement();
        double floor = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        boolean[] walking = new boolean[1];
        float[] speed = new float[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
            speed[0] = (float) Math.hypot(walker.getX() - walker.xo, walker.getZ() - walker.zo) * 20;
        });
        float walk = mover.settings().characterMovement().maxSpeed;
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(
                            Math.abs(walker.getY() - floor) < 0.05,
                            "its feet on the floor: " + (walker.getY() - floor));
                    walking[0] = true;
                })
                .thenExecuteAfter(30, () -> {
                    walking[0] = false;
                    helper.assertTrue(Math.abs(speed[0] - walk) < walk * 0.1f, "walking at " + walk + ": " + speed[0]);
                    helper.assertTrue(mover.isGrounded(), "on the ground all along");
                    helper.assertTrue(
                            Math.abs(walker.getY() - floor) < 0.05, "at its height: " + (walker.getY() - floor));
                    finish(helper, walker, 7, 14);
                });
    }

    /**
     * Standing on blocks, its feet are on them exactly, as {@code Entity.move} puts a body's: the spring holds the
     * body a few millimetres off its rest and a shape cast stops a hair off the floor, and feet a hair under a block's top
     * are in that block to vanilla — its shadow, drawn on the blocks under the feet' block, went (the user saw it
     * flicker), and a mob's move control jumped at it.
     */
    @GameTest(template = "empty", batch = "es_physics_feet", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsFeetAreOnTheBlocksExactly(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 14);
        StudioEntity walker = walker(helper, 3.5, 2.0, 1.5);
        CharacterMovementComponent mover = walker.movement();
        double floor = helper.absoluteVec(new Vec3(0, 2, 0)).y;
        double[] off = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        int[] under = new int[1];
        boolean[] watching = new boolean[1];
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
            if (watching[0] && mover.isGrounded()) {
                double y = walker.getY() - floor;
                off[0] = Math.min(off[0], y);
                off[1] = Math.max(off[1], y);
                under[0] += walker.getY() < floor ? 1 : 0;
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenIdle(5)
                .thenExecute(() -> watching[0] = true)
                .thenIdle(30)
                .thenExecute(() -> walking[0] = true)
                .thenExecuteAfter(30, () -> {
                    walking[0] = false;
                    EntityStudio.LOGGER.info(
                            "[es] its feet stood {}..{} off the floor, {} tick(s) in it", off[0], off[1], under[0]);
                    helper.assertTrue(
                            under[0] == 0 && off[0] > -1.0E-9 && off[1] < 1.0E-9,
                            "on the floor exactly: " + off[0] + ".." + off[1] + ", " + under[0] + " tick(s) in it");
                    finish(helper, walker, 7, 14);
                });
    }

    /** It weighs a plank down: what holds it up pushes on what it stands on — a seesaw tips under it. */
    @GameTest(template = "empty", batch = "es_physics_plank", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itWeighsAPlankDown(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 7);
        LevelPhysics physics = physics(helper);
        Vec3 hinge = helper.absoluteVec(new Vec3(4.5, 3.0, 3.5));
        Body pivot = physics.createBody(new BodyDef().position(hinge.x, hinge.y, hinge.z));
        Body plank = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(hinge.x, hinge.y, hinge.z));
        plank.createShape(new ShapeDef().density(100f), Geometry.Box.of(2.5f, 0.1f, 0.5f));
        physics.world().createJoint(new RevoluteJointDef().bodies(pivot, plank).worldFrame(hinge.x, hinge.y, hinge.z));
        StudioEntity walker = walker(helper, 6.5, 3.4, 3.5);
        CharacterMovementComponent mover = walker.movement();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing on the plank"))
                .thenIdle(30)
                .thenExecute(() -> {
                    Vector3f east = plank.rotation(new Quaternionf()).transform(new Vector3f(1, 0, 0));
                    helper.assertTrue(east.y < -0.2f, "the end it stands on went down: " + east);
                    helper.assertTrue(walker.getY() < hinge.y, "and the body with it: " + (walker.getY() - hinge.y));
                    pivot.destroy();
                    plank.destroy();
                    finish(helper, walker, 9, 7);
                });
    }

    /**
     * It rides a moving deck, the deck under it carrying it: where it stands on the deck holds while the deck goes
     * three blocks, and its mover's velocity is the walk's own — none, standing — not the deck's.
     */
    @GameTest(template = "empty", batch = "es_physics_deck", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itRidesAMovingDeck(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 12, 5);
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 3.0, 2.5));
        Body deck = physics(helper)
                .createBody(new BodyDef().type(BodyType.KINEMATIC).position(at.x, at.y, at.z));
        deck.createShape(new ShapeDef(), Geometry.Box.of(2.5f, 0.25f, 1.0f));
        StudioEntity walker = walker(helper, 3.5, 3.4, 2.5);
        CharacterMovementComponent mover = walker.movement();
        Vec3[] start = new Vec3[1];
        double[] worst = new double[1];
        float[] relative = new float[1];
        boolean[] sailing = new boolean[1];
        helper.onEachTick(() -> {
            if (sailing[0]) {
                worst[0] = Math.max(worst[0], offset(walker, deck).distanceTo(start[0]));
                relative[0] = Math.max(relative[0], Math.abs(mover.state().velocity.x));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() ->
                        helper.assertTrue(standing(walker, mover) && walker.getY() > at.y, "standing on the deck"))
                .thenIdle(10)
                .thenExecute(() -> {
                    start[0] = offset(walker, deck);
                    deck.setLinearVelocity(2, 0, 0);
                    sailing[0] = true;
                })
                .thenExecuteAfter(30, () -> {
                    sailing[0] = false;
                    double went = deck.position(new Vector3d()).x - at.x;
                    helper.assertTrue(went > 2.5, "the deck went along: " + went);
                    helper.assertTrue(worst[0] < 0.25, "and the body on it: off by at most " + worst[0]);
                    helper.assertTrue(relative[0] < 0.5f, "standing on it, not walking: " + relative[0]);
                    helper.assertTrue(mover.isGrounded(), "on it all along");
                    deck.destroy();
                    finish(helper, walker, 12, 5);
                });
    }

    /**
     * A jump kicks what it jumps off — ChaosCharacterJumpCheck's reaction: a heavy platform floating free takes
     * the body's weight while it stands, and as it jumps the body's momentum the other way, at once — where without the
     * reaction the weight going would only stop its sinking.
     */
    @GameTest(template = "empty", batch = "es_physics_jump", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aJumpKicksWhatItJumpsOff(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 3.5, 3.5));
        Body platform = physics(helper)
                .createBody(new BodyDef()
                        .type(BodyType.DYNAMIC)
                        .position(at.x, at.y, at.z)
                        .gravityScale(0));
        platform.createShape(new ShapeDef().density(2000f), Geometry.Box.of(1.5f, 0.15f, 1.5f));
        StudioEntity walker = walker(helper, 3.5, 3.8, 3.5);
        CharacterMovementComponent mover = walker.movement();
        float[] kick = new float[2];
        // the three ticks after the jump only: it comes down on the platform about ten ticks on, and that kicks it too
        int[] watching = new int[1];
        helper.onEachTick(() -> {
            float vy = platform.linearVelocity(new Vector3f()).y;
            if (watching[0] > 0) {
                watching[0]--;
                kick[0] = Math.min(kick[0], vy - kick[1]);
            }
            kick[1] = vy;
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing on the platform"))
                .thenIdle(5)
                .thenExecute(() -> {
                    kick[0] = 0;
                    watching[0] = 3;
                    helper.assertTrue(mover.jump(), "it can jump");
                })
                .thenExecuteAfter(4, () -> {
                    float mass = ((PhysicsMovementTarget) mover.target()).body().mass();
                    float expected = mass * mover.settings().characterMovement().jumpUpwardsSpeed / platform.mass();
                    EntityStudio.LOGGER.info(
                            "[es] a jump kicked the platform {} m/s in a tick, of {}", kick[0], expected);
                    helper.assertTrue(!mover.isGrounded(), "it jumped");
                    // its weight leaving would only have slowed the platform's sinking: a kick down is the reaction
                    helper.assertTrue(
                            kick[0] < -0.6f * expected,
                            "the platform kicked down: " + kick[0] + " m/s in a tick, of " + expected);
                    platform.destroy();
                    finish(helper, walker, 7, 7);
                });
    }

    /**
     * A jump rises as high as the default backend's: in the air the body goes at the velocity the mode asks,
     * the mode's gravity in it — not the mode's and the physics' both.
     */
    @GameTest(template = "empty", batch = "es_physics_jump_height", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void aJumpRisesAsHighAsTheDefaultBackends(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        StudioEntity physical = walker(helper, 2.5, 2.0, 3.5);
        StudioEntity swept = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(5, 3, 3));
        swept.setPos(helper.absoluteVec(new Vec3(5.5, 2.0, 3.5)));
        CharacterMovementComponent sweptMover = MoverPrefabs.give(swept);
        CharacterMovementComponent physicalMover = physical.movement();
        double[] from = new double[2];
        double[] rise = new double[2];
        helper.onEachTick(() -> {
            rise[0] = Math.max(rise[0], physical.getY() - from[0]);
            rise[1] = Math.max(rise[1], swept.getY() - from[1]);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        standing(physical, physicalMover) && sweptMover.isGrounded() && swept.tickCount > 2,
                        "both standing"))
                .thenIdle(5)
                .thenExecute(() -> {
                    from[0] = physical.getY();
                    from[1] = swept.getY();
                    rise[0] = rise[1] = 0;
                    helper.assertTrue(physicalMover.jump() && sweptMover.jump(), "both can jump");
                })
                .thenExecuteAfter(25, () -> {
                    EntityStudio.LOGGER.info(
                            "[es] a jump rose {} with the physics backend, {} with the default", rise[0], rise[1]);
                    helper.assertTrue(rise[1] > 1, "the default backend's jump: " + rise[1]);
                    helper.assertTrue(
                            Math.abs(rise[0] - rise[1]) < 0.08, "as high: " + rise[0] + " against " + rise[1]);
                    swept.discard();
                    finish(helper, physical, 7, 7);
                });
    }

    /** It is shoved as a body: a push from outside its move goes into its velocity, and it goes. */
    @GameTest(template = "empty", batch = "es_physics_shove", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itIsShovedAsABody(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 12);
        StudioEntity walker = walker(helper, 3.5, 2.0, 3.0);
        CharacterMovementComponent mover = walker.movement();
        double[] from = new double[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenIdle(5)
                .thenExecute(() -> {
                    from[0] = walker.getZ();
                    walker.push(0, 0.15, 0.3);
                })
                .thenExecuteAfter(15, () -> {
                    double went = walker.getZ() - from[0];
                    EntityStudio.LOGGER.info("[es] a shove of 6 m/s along and 3 up took the physics body {}", went);
                    helper.assertTrue(went > 0.5, "shoved along: " + went);
                    finish(helper, walker, 7, 12);
                });
    }

    /** It goes where it is put — a teleport takes its body along, rather than the body pulling it back. */
    @GameTest(template = "empty", batch = "es_physics_put", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itGoesWhereItIsPut(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 9);
        StudioEntity walker = walker(helper, 2.5, 2.0, 2.5);
        CharacterMovementComponent mover = walker.movement();
        Vec3 there = helper.absoluteVec(new Vec3(6.5, 2.0, 6.5));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> walker.teleportTo(there.x, there.y, there.z))
                .thenExecuteAfter(10, () -> {
                    helper.assertTrue(
                            walker.position().distanceTo(there) < 0.2,
                            "where it was put: " + walker.position().distanceTo(there));
                    Vector3d body =
                            ((PhysicsMovementTarget) mover.target()).body().position(new Vector3d());
                    helper.assertTrue(
                            Math.abs(body.x - walker.getX()) < 0.01 && Math.abs(body.z - walker.getZ()) < 0.01,
                            "and its body with it: " + body);
                    finish(helper, walker, 9, 9);
                });
    }

    /**
     * It leaves nothing behind: the backend turned off, its body goes and its proxy comes back, and it stands on
     * as the default backend; turned on again and the entity gone, the new body goes with it.
     */
    @GameTest(template = "empty", batch = "es_physics_off", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itLeavesNothingBehind(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        StudioEntity walker = walker(helper, 3.5, 2.0, 3.5);
        CharacterMovementComponent mover = walker.movement();
        List<Body> first = new ArrayList<>();
        List<Joint> firstJoints = new ArrayList<>();
        List<Body> second = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> {
                    first.addAll(bodiesOf(helper, walker));
                    helper.assertTrue(first.size() == 2, "its body and the anchor its joints hold to: " + first);
                    first.forEach(body -> firstJoints.addAll(body.joints()));
                    helper.assertTrue(firstJoints.size() >= 2, "the drive and the pogo: " + firstJoints);
                    mover.setRigidBodies(RigidBodyInteraction.WALLS);
                })
                .thenExecuteAfter(5, () -> {
                    helper.assertTrue(first.stream().noneMatch(Body::isValid), "its bodies went");
                    helper.assertTrue(firstJoints.stream().noneMatch(Joint::isValid), "and their joints");
                    helper.assertTrue(
                            mover.target() instanceof EntityMovementTarget, "moved as the default backend moves it");
                    helper.assertTrue(!EntityShapes.isExcluded(walker), "its proxy back");
                    // the spring held its feet to a hair over the floor: a hair in, Entity.move would have let it fall
                    helper.assertTrue(mover.isGrounded(), "standing on");
                    mover.setRigidBodies(RigidBodyInteraction.PHYSICS);
                })
                .thenExecuteAfter(5, () -> {
                    helper.assertTrue(mover.target() instanceof PhysicsMovementTarget, "a body again");
                    second.addAll(bodiesOf(helper, walker));
                    walker.discard();
                })
                .thenExecuteAfter(2, () -> {
                    helper.assertTrue(
                            second.size() == 2 && second.stream().noneMatch(Body::isValid),
                            "gone with the entity: " + second);
                    RigidBaseGameTest.forceChunks(helper, 7, 7, false);
                    helper.succeed();
                });
    }

    /**
     * Riding something, it is the vehicle's to move: its body goes while it rides and comes back when it gets off;
     * and a target handed to its mover from outside takes the body's place without leaving the body walking.
     */
    @GameTest(template = "empty", batch = "es_physics_ride", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsBodyGivesWayToARideAndToAnotherTarget(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        StudioEntity walker = walker(helper, 3.5, 2.0, 3.5);
        CharacterMovementComponent mover = walker.movement();
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(5, 2, 3));
        List<Body> riding = new ArrayList<>();
        List<Body> handed = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> {
                    riding.addAll(bodiesOf(helper, walker));
                    helper.assertTrue(walker.startRiding(boat, true), "it gets in");
                })
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(riding.stream().noneMatch(Body::isValid), "its bodies went while it rides");
                    helper.assertTrue(!(mover.target() instanceof PhysicsMovementTarget), "the default target's");
                    walker.stopRiding();
                })
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(mover.target() instanceof PhysicsMovementTarget, "off: a body again");
                    handed.addAll(bodiesOf(helper, walker));
                    mover.setTarget(new EntityMovementTarget(walker));
                    helper.assertTrue(
                            handed.size() == 2 && handed.stream().noneMatch(Body::isValid),
                            "replaced by a target from outside: its bodies went at once");
                    boat.discard();
                    finish(helper, walker, 7, 7);
                });
    }

    /**
     * Its own ragdoll passes through it: the capsule is what the entity's proxy was to MineBox3D — a body told
     * never to meet the entity (a ragdoll's, a physics asset's that meets entities) never meets it either; any other is
     * pushed out of it.
     */
    @GameTest(template = "empty", batch = "es_physics_own", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsOwnBodiesPassThroughIt(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        StudioEntity walker = walker(helper, 3.5, 2.0, 3.5);
        CharacterMovementComponent mover = walker.movement();
        Body[] boxes = new Body[2];
        Vector3d[] from = new Vector3d[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> {
                    for (int i = 0; i < 2; i++) {
                        // inside its capsule, floating, apart from each other
                        boxes[i] = physics(helper)
                                .createBody(new BodyDef()
                                        .type(BodyType.DYNAMIC)
                                        .gravityScale(0)
                                        .position(walker.getX(), walker.getY() + 1.5 - 0.5 * i, walker.getZ()));
                        ShapeDef shape = new ShapeDef().density(5f);
                        shape.enableCustomFiltering = true;
                        boxes[i].createShape(shape, Geometry.Box.of(0.1f, 0.1f, 0.1f));
                        from[i] = boxes[i].position(new Vector3d());
                    }
                    LevelBodies.setIgnoredEntity(boxes[0], walker);
                })
                .thenExecuteAfter(5, () -> {
                    double own = boxes[0].position(new Vector3d()).distance(from[0]);
                    double other = boxes[1].position(new Vector3d()).distance(from[1]);
                    helper.assertTrue(own < 0.01, "its own stays where it is, in it: moved " + own);
                    helper.assertTrue(other > 0.05, "another is pushed out: moved " + other);
                    for (Body box : boxes) {
                        box.destroy();
                    }
                    finish(helper, walker, 7, 7);
                });
    }

    /**
     * The bodies of an entity it ignores when moving pass through its capsule as its own do (doc 80 §11.20): a box of
     * that entity's inside it stays, another is pushed out; taken back, the first is pushed out too.
     */
    @GameTest(template = "empty", batch = "es_physics_move_ignore", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void theBodiesOfWhatItIgnoresWhenMovingPassThroughIt(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        StudioEntity walker = walker(helper, 3.5, 2.0, 3.5);
        CharacterMovementComponent mover = walker.movement();
        Entity car = helper.spawn(EntityType.ARMOR_STAND, new Vec3(0.5, 2, 6.5));
        Body[] boxes = new Body[2];
        Vector3d[] from = new Vector3d[2];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> {
                    for (int i = 0; i < 2; i++) {
                        // inside its capsule, floating, apart from each other; both the car's
                        boxes[i] = physics(helper)
                                .createBody(new BodyDef()
                                        .type(BodyType.DYNAMIC)
                                        .gravityScale(0)
                                        .position(walker.getX(), walker.getY() + 1.5 - 0.5 * i, walker.getZ()));
                        ShapeDef shape = new ShapeDef().density(5f);
                        shape.enableCustomFiltering = true;
                        boxes[i].createShape(shape, Geometry.Box.of(0.1f, 0.1f, 0.1f));
                        from[i] = boxes[i].position(new Vector3d());
                    }
                    LevelBodies.setIgnoredEntity(boxes[0], car);
                    com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).ignoreWhenMoving(car, true);
                })
                .thenExecuteAfter(5, () -> {
                    double ignored = boxes[0].position(new Vector3d()).distance(from[0]);
                    double other = boxes[1].position(new Vector3d()).distance(from[1]);
                    helper.assertTrue(ignored < 0.01, "the car's stays where it is, in it: moved " + ignored);
                    helper.assertTrue(other > 0.05, "a box of nobody's is pushed out: moved " + other);
                    com.lowdragmc.entitystudio.runtime.collision.Body.of(walker).ignoreWhenMoving(car, false);
                })
                .thenExecuteAfter(5, () -> {
                    double moved = boxes[0].position(new Vector3d()).distance(from[0]);
                    helper.assertTrue(moved > 0.05, "taken back, the car's is pushed out too: moved " + moved);
                    for (Body box : boxes) {
                        box.destroy();
                    }
                    car.discard();
                    finish(helper, walker, 7, 7);
                });
    }

    /**
     * Its physics collision off, its capsule meets nothing — a body shape's switch, off as a game turns its
     * character's capsule off for the ragdoll: a box inside it stays there, and it
     * stands on the deck it stood on, found by the ground query as ChaosMover's is; on again, the box is pushed out.
     */
    @GameTest(template = "empty", batch = "es_physics_collision_off", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsPhysicsCollisionOffItsCapsuleMeetsNothing(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        Vec3 deckAt = helper.absoluteVec(new Vec3(3.5, 2.75, 3.5));
        Body deck = physics(helper)
                .createBody(new BodyDef().type(BodyType.KINEMATIC).position(deckAt.x, deckAt.y, deckAt.z));
        deck.createShape(new ShapeDef(), Geometry.Box.of(1.5f, 0.25f, 1.5f));
        double deckTop = deckAt.y + 0.25;
        StudioEntity walker = walker(helper, 3.5, 3.1, 3.5);
        CharacterMovementComponent mover = walker.movement();
        Body[] box = new Body[1];
        Vector3d from = new Vector3d();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing on the deck"))
                .thenIdle(5)
                .thenExecute(() -> {
                    EntityShapes.setPhysicsCollision(walker, false);
                    // inside its capsule, floating — above where the ground query starts, which takes what it starts in
                    // for the ground (ChaosMover's sweep starts at the feet too)
                    box[0] = physics(helper)
                            .createBody(new BodyDef()
                                    .type(BodyType.DYNAMIC)
                                    .gravityScale(0)
                                    .position(walker.getX(), walker.getY() + 1.5, walker.getZ()));
                    box[0].createShape(new ShapeDef().density(5f), Geometry.Box.of(0.1f, 0.1f, 0.1f));
                    box[0].position(from);
                })
                .thenExecuteAfter(10, () -> {
                    double moved = box[0].position(new Vector3d()).distance(from);
                    double onDeck = walker.getY() - deckTop;
                    EntityShapes.setPhysicsCollision(walker, true);
                    if (moved >= 0.01 || !mover.isGrounded() || Math.abs(onDeck) > 0.05) {
                        box[0].destroy();
                        deck.destroy();
                    }
                    helper.assertTrue(moved < 0.01, "a box in it stays where it is: moved " + moved);
                    helper.assertTrue(mover.isGrounded() && Math.abs(onDeck) < 0.05, "on the deck still: " + onDeck);
                })
                .thenExecuteAfter(5, () -> {
                    double moved = box[0].position(new Vector3d()).distance(from);
                    box[0].destroy();
                    deck.destroy();
                    helper.assertTrue(moved > 0.05, "on again, pushed out: moved " + moved);
                    finish(helper, walker, 7, 7);
                });
    }

    /**
     * Its capsule follows its box, and a box too small for one stays with the default backend: a pig given the
     * physics backend, grown to twice its size, stands its capsule twice as tall; one shrunk to a twentieth is moved as
     * the default backend moves it — rather than taking the server down.
     */
    @GameTest(template = "empty", batch = "es_physics_box", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsCapsuleFollowsItsBox(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 7);
        Pig grown = helper.spawn(EntityType.PIG, new BlockPos(2, 2, 3));
        Pig tiny = helper.spawn(EntityType.PIG, new BlockPos(6, 2, 3));
        scale(tiny, 0.05);
        MoverPrefabs.give(grown, mover -> mover.setRigidBodies(RigidBodyInteraction.PHYSICS));
        MoverPrefabs.give(tiny, mover -> mover.setRigidBodies(RigidBodyInteraction.PHYSICS));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        grown.tickCount > 5 && PhysicsBodyTarget.movesInThePhysics(grown) && grown.onGround(),
                        "the pig a body, standing"))
                .thenIdle(10)
                .thenExecute(() -> {
                    double top = capsuleTop(helper, grown) - grown.getY();
                    helper.assertTrue(
                            Math.abs(top - grown.getBbHeight()) < 0.05,
                            "its capsule as tall as its box: " + top + " of " + grown.getBbHeight());
                    helper.assertTrue(!PhysicsBodyTarget.movesInThePhysics(tiny), "a box too small: no body");
                    scale(grown, 2);
                })
                .thenExecuteAfter(15, () -> {
                    double top = capsuleTop(helper, grown) - grown.getY();
                    helper.assertTrue(
                            Math.abs(top - grown.getBbHeight()) < 0.05,
                            "grown with it: " + top + " of " + grown.getBbHeight());
                    var mover = ESEntityRuntime.mover(grown);
                    helper.assertTrue(
                            grown.onGround(),
                            "still standing: " + mover.modeId() + ", at y "
                                    + (grown.getY() - helper.absoluteVec(new Vec3(0, 2, 0)).y) + ", going "
                                    + grown.getDeltaMovement());
                    grown.discard();
                    tiny.discard();
                    RigidBaseGameTest.forceChunks(helper, 9, 7, false);
                    helper.succeed();
                });
    }

    /**
     * It turns with a turning deck, standing still on it: where it stands on the deck holds while the deck turns
     * a quarter, and so much is its facing turned — UE's ground constraint, the point under its feet and its turn.
     */
    @GameTest(template = "empty", batch = "es_physics_turn", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itTurnsWithATurningDeck(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 9, 9);
        Vec3 at = helper.absoluteVec(new Vec3(4.5, 3.0, 4.5));
        Body deck = physics(helper)
                .createBody(new BodyDef().type(BodyType.KINEMATIC).position(at.x, at.y, at.z));
        deck.createShape(new ShapeDef(), Geometry.Box.of(2.5f, 0.25f, 2.5f));
        StudioEntity walker = walker(helper, 5.5, 3.4, 4.5);
        CharacterMovementComponent mover = walker.movement();
        Vector3f[] start = new Vector3f[1];
        float[] yaw = new float[1];
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(standing(walker, mover) && walker.getY() > at.y, "standing on it"))
                .thenIdle(5)
                .thenExecute(() -> {
                    start[0] = onDeck(walker, deck);
                    yaw[0] = mover.state().yaw;
                    deck.setAngularVelocity(0, 1, 0);
                })
                .thenExecuteAfter(30, () -> {
                    deck.setAngularVelocity(0, 0, 0);
                    float turned = (float)
                            Math.toDegrees(2 * Math.acos(Math.min(1, Math.abs(deck.rotation(new Quaternionf()).w))));
                    float faced = Math.abs(MovementUtils.wrapDegrees(mover.state().yaw - yaw[0]));
                    double slid = onDeck(walker, deck).distance(start[0]);
                    EntityStudio.LOGGER.info(
                            "[es] a deck turned {}°: the body slid {} on it and faced {}° round", turned, slid, faced);
                    helper.assertTrue(turned > 60, "the deck turned: " + turned);
                    helper.assertTrue(slid < 0.25, "and the body stayed where it stood on it: slid " + slid);
                    helper.assertTrue(Math.abs(faced - turned) < 10, "turned with it: " + faced + " of " + turned);
                    deck.destroy();
                    finish(helper, walker, 9, 9);
                });
    }

    /**
     * It lands on a rising lift: thrown up off a lift going up, it is off the ground until it stops rising from the
     * lift — not from the world — so it lands on the lift and walks again, rather than falling for good.
     */
    @GameTest(template = "empty", batch = "es_physics_lift", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itLandsOnARisingLift(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 7);
        Vec3 at = helper.absoluteVec(new Vec3(3.5, 2.5, 3.5));
        Body lift = physics(helper)
                .createBody(new BodyDef().type(BodyType.KINEMATIC).position(at.x, at.y, at.z));
        lift.createShape(new ShapeDef(), Geometry.Box.of(1.5f, 0.25f, 1.5f));
        StudioEntity walker = walker(helper, 3.5, 2.9, 3.5);
        CharacterMovementComponent mover = walker.movement();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(standing(walker, mover) && walker.getY() > at.y, "standing on it"))
                .thenExecute(() -> lift.setLinearVelocity(0, 1.5f, 0))
                .thenIdle(5)
                .thenExecute(() -> helper.assertTrue(mover.jump(), "it can jump"))
                .thenExecuteAfter(3, () -> helper.assertTrue(!mover.isGrounded(), "off it"))
                // half a second up and down from the lift; a second and a half to land
                .thenExecuteAfter(30, () -> {
                    double top = lift.position(new Vector3d()).y + 0.25;
                    boolean landed = mover.isGrounded();
                    double off = walker.getY() - top;
                    lift.destroy();
                    walker.discard();
                    helper.assertTrue(landed, "landed again");
                    helper.assertTrue(Math.abs(off) < 0.15, "on the lift: " + off);
                    RigidBaseGameTest.forceChunks(helper, 7, 7, false);
                    helper.succeed();
                });
    }

    /**
     * One of its client's frames a tick, and a tick with none still steps (doc 61 §3.9, Unreal's fixed-tick input
     * buffer): it starts once two are waiting; a burst is not spent at once; a backlog standing over the cushion loses its
     * oldest; starved, it runs the last request again as no frame of the client's and waits for two again, none of the
     * client's lost; and it is never corrected — a block off nor in another mode — its state going after each frame
     * instead (doc 61 §3.9.4).
     */
    @GameTest(template = "empty", batch = "es_physics_frames", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itRunsOneOfItsClientsFramesATick(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 14);
        StudioEntity walker = walker(helper, 3.5, 2.0, 1.5);
        CharacterMovementComponent mover = walker.movement();
        ServerPrediction[] prediction = new ServerPrediction[1];
        int[] sent = {0};
        int[] tick = {0};
        int[] starvedAt = {-1};
        int[] heldAt = {-1};
        double[] starvedZ = new double[1];
        List<Integer> ran = new ArrayList<>();
        helper.onEachTick(() -> {
            if (prediction[0] == null) {
                if (standing(walker, mover)) {
                    prediction[0] = mover.prediction();
                    send(prediction[0], walker, sent, 1, null);
                }
                return;
            }
            ServerPrediction p = prediction[0];
            int t = ++tick[0];
            int frame = p.frameRanAt(helper.getLevel().getGameTime());
            ran.add(frame);
            // not corrected, a block off nor in another mode: its state goes to its client every frame it runs instead
            helper.assertTrue(p.correctionFor(mover, walker) == null, "never corrected, at tick " + t);
            MoveCorrection state = p.frameStateFor(mover, helper.getLevel().getGameTime());
            helper.assertTrue(
                    frame == ServerPrediction.NONE_HEARD ? state == null : state != null && state.seq() == frame,
                    "its state after each frame it ran, and none on a tick that ran none: tick " + t);
            if (t == 1) {
                helper.assertTrue(
                        frame == ServerPrediction.NONE_HEARD && p.lastAppliedSeq() == -1,
                        "one waiting: not begun, ran " + frame);
                send(p, walker, sent, 1, null);
            } else if (t <= 10) {
                helper.assertTrue(frame == t - 2, "one a tick in order: " + ran);
                send(p, walker, sent, t == 10 ? 5 : 1, null);
            } else if (t == 11) {
                helper.assertTrue(
                        frame == 9 && p.backlog() == 5,
                        "a burst is not spent at once: ran " + frame + ", left " + p.backlog());
                send(p, walker, sent, 1, null);
            } else if (t <= 22) {
                if (t < 22) {
                    send(p, walker, sent, 1, null);
                } else {
                    int skips = 0;
                    for (int i = 10; i < 21; i++) {
                        int step = ran.get(i + 1) - ran.get(i);
                        helper.assertTrue(step == 1 || step == 2, "one a tick: " + ran);
                        skips += step - 1;
                    }
                    helper.assertTrue(skips == 1, "the standing backlog lost its oldest once in ten ticks: " + ran);
                }
            } else if (starvedAt[0] < 0) {
                if (frame == ServerPrediction.NONE_HEARD) {
                    helper.assertTrue(p.backlog() == 0, "starved only with none waiting");
                    starvedAt[0] = t;
                    starvedZ[0] = walker.getZ();
                } else {
                    helper.assertTrue(frame == ran.get(ran.size() - 2) + 1, "running what is left, one a tick: " + ran);
                }
            } else if (t == starvedAt[0] + 2) {
                helper.assertTrue(
                        frame == ServerPrediction.NONE_HEARD && p.lastAppliedSeq() == sent[0] - 1,
                        "in fault, no frame of the client's run: " + ran);
                helper.assertTrue(
                        walker.getZ() - starvedZ[0] > 0.2,
                        "and the body walking on the last request: " + (walker.getZ() - starvedZ[0]));
                send(p, walker, sent, 1, null);
            } else if (t == starvedAt[0] + 3) {
                helper.assertTrue(frame == ServerPrediction.NONE_HEARD, "one waiting: still in fault");
                send(p, walker, sent, 1, null);
            } else if (t == starvedAt[0] + 4) {
                helper.assertTrue(frame == sent[0] - 2, "two waiting: the next of the client's, none lost: " + ran);
                send(p, walker, sent, 1, "es:not_its_mode");
                heldAt[0] = t;
            } else if (t == heldAt[0] + 2) {
                helper.assertTrue(frame == sent[0] - 1, "the claim of another mode run, uncorrected: " + ran);
                finish(helper, walker, 7, 14);
            }
        });
    }

    // ---- the stage ----

    private static LevelPhysics physics(GameTestHelper helper) {
        LevelPhysics physics = LevelPhysics.of(helper.getLevel());
        if (physics == null) {
            helper.fail("Box3D is not available: physics could not start");
        }
        return physics;
    }

    /** A body with a mover whose physics backend is on, put down at a place in the structure. */
    private static StudioEntity walker(GameTestHelper helper, double x, double y, double z) {
        StudioEntity walker = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos((int) x, (int) y + 1, (int) z));
        walker.setPos(helper.absoluteVec(new Vec3(x, y, z)));
        MoverPrefabs.give(walker, mover -> mover.setRigidBodies(RigidBodyInteraction.PHYSICS));
        return walker;
    }

    /**
     * Its predicting copy runs its frames again from the server's word (doc 61 §3.9): the server's state of its
     * body for one of its frames, half a block off, runs the physics again from the tick that frame went into, each frame
     * since on its recorded input — it walks on from where the server had it, drawn from where it was; the server's own
     * body is no replica here. And the server's word of the mover a frame ended in (another mode) is where the run again
     * starts the next frame from.
     */
    @GameTest(template = "empty", batch = "es_physics_resim", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void itsPredictingCopyRunsItsFramesAgainFromTheServersWord(GameTestHelper helper) {
        RigidBaseGameTest.area(helper, 7, 16);
        StudioEntity walker = walker(helper, 3.5, 2.0, 1.5);
        CharacterMovementComponent mover = walker.movement();
        LevelPhysics physics = physics(helper);
        boolean[] walking = new boolean[1];
        helper.onEachTick(() -> {
            if (walking[0]) {
                mover.addInputVector(0f, 0f, 1f);
            }
        });
        int[] counts = new int[3];
        double[] was = new double[2];
        int[] frame = new int[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(standing(walker, mover), "standing"))
                .thenExecute(() -> {
                    mover.assumeRole(MovementRole.AUTONOMOUS);
                    walking[0] = true;
                })
                .thenExecuteAfter(15, () -> {
                    ReplayBackend replay = (ReplayBackend) mover.backend();
                    Body own = ((PhysicsMovementTarget) mover.target()).body();
                    frame[0] = replay.latestTick() - 3;
                    long tick = replay.physicsTickOf(frame[0]);
                    Vector3d then = physics.rewind().history().position(tick, own, new Vector3d());
                    helper.assertTrue(tick != Long.MIN_VALUE && then != null, "the frame's tick recorded: " + tick);
                    Vector3f v = own.linearVelocity(new Vector3f());
                    var state = new BodySyncPayload.State(
                            900, then.x, then.y, then.z + 0.5, 0, 0, 0, 1, v.x, v.y, v.z, 0, 0, 0);
                    physics.sync()
                            .apply(new BodySyncPayload(
                                    List.of(new BodySyncPayload.Spawn(
                                            900,
                                            PhysicsMovementTarget.BODY_NAME,
                                            0,
                                            EntityShapes.tagOf(walker),
                                            0,
                                            new long[0],
                                            List.of(),
                                            state,
                                            null,
                                            null)),
                                    List.of(),
                                    new int[0],
                                    false,
                                    0,
                                    BodySyncPayload.NO_FRAME));
                    helper.assertTrue(physics.sync().replica(900) == null, "the server's body of it is its own here");
                    counts[0] = physics.rewind().resimulations();
                    counts[2] = mover.rollbackEpoch();
                    was[0] = own.position(new Vector3d()).z;
                    physics.sync()
                            .apply(new BodySyncPayload(List.of(), List.of(state), new int[0], false, 0, frame[0]));
                })
                .thenExecuteAfter(1, () -> {
                    Body own = ((PhysicsMovementTarget) mover.target()).body();
                    double moved = own.position(new Vector3d()).z - was[0];
                    helper.assertTrue(physics.rewind().resimulations() == counts[0] + 1, "run again once");
                    // its frames run again with it: the first put back to its own start, once
                    helper.assertTrue(
                            mover.rollbackEpoch() == counts[2] + 1,
                            "its frames run again from the first's start: " + (mover.rollbackEpoch() - counts[2])
                                    + " rollback(s)");
                    helper.assertTrue(
                            moved > 0.5 + 0.1 && moved < 0.5 + 0.35, "walked on a tick from half a block on: " + moved);
                    helper.assertTrue(mover.isGrounded(), "on the ground still");
                    helper.assertTrue(
                            mover.visualOffset(1).z < -0.4, "drawn from where it was: " + mover.visualOffset(1));
                })
                .thenExecuteAfter(5, () -> {
                    // the server's state after one of its frames, in another mode than this copy ran it in
                    ReplayBackend replay = (ReplayBackend) mover.backend();
                    frame[0] = replay.latestTick() - 3;
                    String mode = mover.state().modeId;
                    mover.state().modeId = MovementModes.FALLING;
                    MoveCorrection state = MoveCorrection.of(frame[0], mover);
                    mover.state().modeId = mode;
                    mover.receiveFrameState(state);
                    counts[0] = physics.rewind().resimulations();
                })
                .thenExecuteAfter(1, () -> {
                    // asks for nothing by itself: Unreal does not hold the mover's state against the client's
                    helper.assertTrue(physics.rewind().resimulations() == counts[0], "kept, nothing run again for it");
                    // then the body found off at that frame: the run again starts the next one from the server's state
                    ReplayBackend replay = (ReplayBackend) mover.backend();
                    Body own = ((PhysicsMovementTarget) mover.target()).body();
                    long tick = replay.physicsTickOf(frame[0]);
                    Vector3d then = physics.rewind().history().position(tick, own, new Vector3d());
                    helper.assertTrue(then != null, "the frame's tick recorded");
                    var off =
                            new BodySyncPayload.State(900, then.x, then.y, then.z + 0.5, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0);
                    physics.sync().apply(new BodySyncPayload(List.of(), List.of(off), new int[0], false, 0, frame[0]));
                    counts[0] = physics.rewind().resimulations();
                    counts[2] = mover.rollbackEpoch();
                })
                .thenExecuteAfter(1, () -> {
                    ReplayBackend replay = (ReplayBackend) mover.backend();
                    MoveSnapshot next = replay.snapshotAt(frame[0] + 1);
                    helper.assertTrue(physics.rewind().resimulations() == counts[0] + 1, "the physics run again");
                    helper.assertTrue(
                            mover.rollbackEpoch() == counts[2] + 1,
                            "from the server's state, put in once: " + (mover.rollbackEpoch() - counts[2])
                                    + " rollback(s)");
                    helper.assertTrue(
                            next != null && MovementModes.FALLING.equals(next.state().modeId),
                            "the next frame starting in the server's mode: "
                                    + (next == null ? null : next.state().modeId));
                    helper.assertTrue(
                            MovementModes.WALKING.equals(mover.state().modeId) && mover.isGrounded(),
                            "and on the ground it walks again: " + mover.state().modeId);
                    walking[0] = false;
                    finish(helper, walker, 7, 16);
                });
    }

    /** {@code count} of the client's frames walking on, each claiming its body a block off where it is, in {@code mode}. */
    private static void send(
            ServerPrediction prediction, StudioEntity walker, int[] sent, int count, @Nullable String mode) {
        var state = walker.movement().state();
        for (int i = 0; i < count; i++) {
            MoveIntent move = new MoveIntent(sent[0]++);
            move.block(CharacterIntentBlock.TYPE).forward = 1f;
            prediction.receive(new MoveBatch(
                    1,
                    List.of(move),
                    walker.getX() + 1,
                    walker.getY(),
                    walker.getZ(),
                    state.yaw,
                    mode == null ? state.modeId : mode,
                    MoveBatch.trackOf(state),
                    MoveBatch.modifiersOf(state)));
        }
    }

    private static boolean standing(StudioEntity walker, CharacterMovementComponent mover) {
        return walker.tickCount > 2 && mover.isGrounded() && mover.target() instanceof PhysicsMovementTarget;
    }

    private static void finish(GameTestHelper helper, StudioEntity walker, int x1, int z1) {
        walker.discard();
        RigidBaseGameTest.forceChunks(helper, x1, z1, false);
        helper.succeed();
    }

    /** The bodies a physics backend made for {@code entity}: its own and its anchor, found by name about it. */
    private static List<Body> bodiesOf(GameTestHelper helper, Entity entity) {
        List<Body> found = new ArrayList<>();
        for (Body body : physics(helper).world().bodies()) {
            String name = body.name();
            if (name != null
                    && name.startsWith(PhysicsMovementTarget.BODY_NAME)
                    && body.position(new Vector3d()).distance(entity.getX(), entity.getY(), entity.getZ()) < 3) {
                found.add(body);
            }
        }
        return found;
    }

    private static void scale(LivingEntity entity, double scale) {
        entity.getAttribute(Attributes.SCALE).setBaseValue(scale);
        entity.refreshDimensions();
    }

    /** The top of the capsule over {@code entity}, by a ray down onto it. */
    private static double capsuleTop(GameTestHelper helper, Entity entity) {
        CastHit hit = physics(helper)
                .world()
                .castRayClosest(
                        entity.getX(),
                        entity.getY() + 5,
                        entity.getZ(),
                        0,
                        -5,
                        0,
                        new QueryFilter(-1L, CollisionCategories.ENTITY));
        return hit == null ? Double.NaN : hit.y();
    }

    /** Where it stands on a turned deck, in the deck's own frame. */
    private static Vector3f onDeck(Entity entity, Body deck) {
        Vector3d p = deck.position(new Vector3d());
        return deck.rotation(new Quaternionf())
                .conjugate()
                .transform(new Vector3f(
                        (float) (entity.getX() - p.x), (float) (entity.getY() - p.y), (float) (entity.getZ() - p.z)));
    }

    private static Vec3 offset(StudioEntity walker, Body deck) {
        Vector3d p = deck.position(new Vector3d());
        return new Vec3(walker.getX() - p.x, walker.getY() - p.y, walker.getZ() - p.z);
    }
}
