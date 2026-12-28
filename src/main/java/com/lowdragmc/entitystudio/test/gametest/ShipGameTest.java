package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.runtime.collision.BlockColumnProbe;
import com.lowdragmc.entitystudio.runtime.collision.Collision;
import com.lowdragmc.entitystudio.runtime.collision.HitResult;
import com.lowdragmc.entitystudio.runtime.collision.LineOfSight;
import com.lowdragmc.entitystudio.runtime.collision.OverlapResult;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.entity.StudioLivingEntity;
import com.lowdragmc.entitystudio.runtime.movement.BasedRiders;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.base.MineBox3DBodyKind;
import com.lowdragmc.entitystudio.runtime.movement.base.MovementBaseKinds;
import com.lowdragmc.entitystudio.runtime.movement.base.ShipBaseKind;
import com.lowdragmc.entitystudio.runtime.movement.base.ShipObstacles;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.ship.ShipCargo;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import com.lowdragmc.minebox3d.physics.Body;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Another mod's ship (doc 99 §3), a {@link TestShip} here: bodies a mover moves stand on it and go with it, what is asked
 * of the world's blocks meets its blocks, and a body nothing moves stays where it was put on it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ShipGameTest {

    private ShipGameTest() {}

    private static final Quaternionf UPRIGHT = new Quaternionf();
    /** How high over the test its ships are, clear of the tests round it. */
    private static final double SEA = 12.0;

    // ---- standing on one

    /** A body falling onto a ship lands on its deck, stands on the ship, and asks its blocks what it stands on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyLandsOnAShip(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.set(0, -1, 0, Blocks.GOLD_BLOCK.defaultBlockState());
            StudioLivingEntity body = body(helper, ship.at(0, 1.5, 0), 0f);
            CharacterMovementComponent mover = MoverPrefabs.give(body);
            ticks(body, 30);
            assertStandsOn(helper, ship, body);
            assertEq(helper, "with its feet on the deck", 0.0, ship.on(body.position()).y, 1e-6);
            assertTrue(helper, "on the ground to vanilla as well", body.onGround());
            assertEq(helper, "on the ship's own block", ship.place(0, -1, 0), body.getOnPos());
            assertTrue(helper, "and can jump off it", mover.jump());
            ticks(body, 4);
            assertTrue(helper, "jumped", ship.on(body.position()).y > 0.5);
            ticks(body, 30);
            assertStandsOn(helper, ship, body);
        });
    }

    /** Sailing and turning, a ship takes along what stands on it, and turns it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aShipCarriesAndTurnsWhoStandsOnIt(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioLivingEntity body = body(helper, ship.at(2, 0, 1), 0f);
            CharacterMovementComponent mover = MoverPrefabs.give(body);
            ticks(body, 10);
            assertStandsOn(helper, ship, body);
            Vec3 before = ship.on(body.position());
            float yaw = mover.state().yaw;
            Quaterniond turning = new Quaterniond().rotationY(Math.toRadians(3));
            for (int i = 0; i < 20; i++) {
                ship.sail(0.3, 0.05, -0.1, turning);
                tick(body);
                assertStandsOn(helper, ship, body);
                assertEq(helper, "in its place, tick " + i, 0.0, before.distanceTo(ship.on(body.position())), 2e-3);
            }
            assertEq(helper, "turned with it", MovementUtils.wrapDegrees(yaw - 60f), mover.state().yaw, 0.05f);
        });
    }

    /** A pig a mover moves is carried the same: the ship's own mod has vanilla's bodies, and this is no more one. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLivingBodyIsCarriedToo(GameTestHelper helper) {
        onAShip(helper, ship -> {
            Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(2, (int) SEA, 2));
            pig.setPos(ship.at(1, 0, 1));
            MoverPrefabs.give(pig);
            ticks(pig, 10);
            assertStandsOn(helper, ship, pig);
            Vec3 before = ship.on(pig.position());
            for (int i = 0; i < 10; i++) {
                ship.sail(0.3, 0, 0);
                tick(pig);
            }
            assertEq(helper, "in its place", 0.0, before.distanceTo(ship.on(pig.position())), 2e-3);
        });
    }

    /** On a deck that leans over, a body keeps standing where it was: the lean alone moves nobody. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLeaningDeckKeepsWhoStandsOnIt(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioLivingEntity body = body(helper, ship.at(1, 0, 0), 0f);
            MoverPrefabs.give(body);
            ticks(body, 10);
            Quaterniond leaning = new Quaterniond().rotationZ(Math.toRadians(1));
            for (int i = 0; i < 25; i++) {
                ship.sail(0, 0, 0, leaning);
                tick(body);
                assertStandsOn(helper, ship, body);
            }
            Vec3 leant = ship.on(body.position());
            assertTrue(helper, "about where it stood: " + leant, Math.abs(leant.x - 1) < 0.2);
            ship.sail(0, 0, 0);
            for (int i = 0; i < 40; i++) {
                tick(body);
                assertStandsOn(helper, ship, body);
            }
            assertEq(helper, "not creeping down it", 0.0, leant.distanceTo(ship.on(body.position())), 5e-3);
        });
    }

    /** Stood on its side a deck is no ground: what stood there slides off it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDeckTooSteepHoldsNobody(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.sail(0, 0, 0, new Quaterniond().rotationZ(Math.toRadians(60)));
            ship.sail(0, 0, 0);
            StudioLivingEntity body = body(helper, ship.at(2, 0.5, 0), 0f);
            CharacterMovementComponent mover = MoverPrefabs.give(body);
            double y = body.getY();
            for (int i = 0; i < 15; i++) {
                tick(body);
                assertTrue(helper, "not standing, tick " + i, i < 1 || !mover.isGrounded());
            }
            assertTrue(helper, "down it: " + (y - body.getY()), body.getY() < y - 1.0);
            assertTrue(helper, "and not through it", ShipObstacles.noCollision(body, inside(body)));
        });
    }

    /** Pressed against the wall on the low side of a ship that leans, a body still stands on it and goes with it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void againstTheWallOnTheLowSide(GameTestHelper helper) {
        onAShip(helper, ship -> {
            for (int z = -4; z <= 4; z++) {
                for (int y = 0; y <= 2; y++) {
                    ship.set(-4, y, z, Blocks.STONE.defaultBlockState());
                }
            }
            ship.sail(0, 0, 0, new Quaterniond().rotationZ(Math.toRadians(20)));
            ship.sail(0, 0, 0);
            StudioLivingEntity body = body(helper, ship.at(-2, 0.3, 0), 90f);
            MoverPrefabs.give(body);
            MoverPrefabs.walk(body, 4f);
            ticks(body, 20);
            assertTrue(helper, "against the wall", body.horizontalCollision);
            Vec3 before = ship.on(body.position());
            for (int i = 0; i < 20; i++) {
                ship.sail(0.3, 0.1, 0.2);
                tick(body);
                assertStandsOn(helper, ship, body);
                assertEq(helper, "in its place, tick " + i, 0.0, before.distanceTo(ship.on(body.position())), 5e-3);
            }
        });
    }

    /** Beside a ship as anywhere, a rigid body carries who stands on it: a lift at the quay, a crane's platform. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRigidBodyBesideAShipCarriesToo(GameTestHelper helper) {
        onAShip(helper, ship -> {
            // its top level with the deck, its side against the deck's
            Vec3 middle = ship.at(6.05, -0.25, 0);
            Body lift = RigidBaseGameTest.deck(helper, 8.55, SEA - 0.25, 2.5, 1.5f, 0.25f, 1.5f, new Quaternionf());
            try {
                StudioLivingEntity body = body(helper, ship.at(5.2, 0.2, 0), 0f);
                CharacterMovementComponent mover = MoverPrefabs.give(body);
                ticks(body, 10);
                assertTrue(helper, "standing", mover.isGrounded());
                assertEq(
                        helper,
                        "on the lift",
                        MovementBaseKinds.indexOf(MineBox3DBodyKind.INSTANCE),
                        mover.state().movementBaseKind());
                Vec3 at = body.position();
                for (int i = 1; i <= 5; i++) {
                    lift.setTransform(middle.x, middle.y + 0.1 * i, middle.z, new Quaternionf());
                    tick(body);
                }
                assertEq(helper, "lifted with it", 0.0, at.add(0, 0.5, 0).distanceTo(body.position()), 1e-2);
            } finally {
                lift.destroy();
            }
        });
    }

    /** Leaving a ship under way, a body keeps the speed of the place it stood on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aJumpKeepsTheShipsSpeed(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioLivingEntity body = body(helper, ship.at(0, 0, 0), 0f);
            CharacterMovementComponent mover = MoverPrefabs.give(body);
            ticks(body, 10);
            for (int i = 0; i < 4; i++) {
                ship.sail(0.2, 0, 0);
                tick(body);
            }
            assertTrue(helper, "it can jump", mover.jump());
            ship.sail(0.2, 0, 0);
            tick(body);
            float speed = 0.2f * helper.getLevel().tickRateManager().tickrate();
            float kept = mover.state().velocity.x;
            assertTrue(helper, "in the air", !mover.isGrounded());
            // less a tick of the air's braking
            assertTrue(helper, kept + " of " + speed, kept > speed - 0.45f && kept <= speed + 1e-2f);
        });
    }

    /** Its walls stop a body that walks into them, and its steps are climbed, whichever way it is turned. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnedShipsWallsAndSteps(GameTestHelper helper) {
        for (double turn : new double[] {0, 30, 45, 100}) {
            try (TestShip ship = launch(helper)) {
                ship.sail(0, 0, 0, new Quaterniond().rotationY(Math.toRadians(turn)));
                ship.sail(0, 0, 0);
                for (int z = -4; z <= 4; z++) {
                    ship.set(1, 0, z, Blocks.STONE_SLAB.defaultBlockState());
                    ship.set(2, 0, z, Blocks.STONE.defaultBlockState());
                    ship.set(2, 1, z, Blocks.STONE.defaultBlockState());
                }
                Vec3 ahead = ship.at(1, 0, 0).subtract(ship.at(0, 0, 0));
                StudioLivingEntity body =
                        body(helper, ship.at(-1, 0, 0), (float) Math.toDegrees(Math.atan2(-ahead.x, ahead.z)));
                MoverPrefabs.give(body);
                MoverPrefabs.walk(body, 4f);
                ticks(body, 40);
                Vec3 on = ship.on(body.position());
                double reach = body.getBbWidth()
                        * 0.5
                        * (Math.abs(Math.cos(Math.toRadians(turn))) + Math.abs(Math.sin(Math.toRadians(turn))));
                assertEq(helper, turn + ": up on the slab", 0.5, on.y, 1e-3);
                assertEq(helper, turn + ": and against the wall", 1.5 - reach, on.x, 5e-3);
                assertTrue(helper, turn + ": clear of its blocks", ShipObstacles.noCollision(body, inside(body)));
            }
        }
        helper.succeed();
    }

    /** Whether a body has room counts a ship's blocks: standing on the deck it has, in it or under it it has not. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void roomAmongAShipsBlocks(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.sail(0, 0, 0, new Quaterniond().rotationY(Math.toRadians(20)));
            ship.set(2, 1, 0, Blocks.STONE.defaultBlockState());
            StudioLivingEntity body = body(helper, ship.at(0, 0, 0), 0f);
            assertTrue(helper, "on the deck", ShipObstacles.noCollision(body, inside(body)));
            assertTrue(
                    helper,
                    "not in it",
                    !ShipObstacles.noCollision(body, inside(body).move(0, -0.2, 0)));
            Vec3 under = ship.at(2, 0, 0).subtract(body.position());
            assertTrue(
                    helper,
                    "nor with its head in a beam",
                    !ShipObstacles.noCollision(body, inside(body).move(under)));
            AABB low = inside(body).move(under).setMaxY(body.getY() + 0.9);
            assertTrue(helper, "but under it, ducked", ShipObstacles.noCollision(body, low));
            Vec3 beam = ship.at(2, 1.5, 0);
            AABB beside = new AABB(beam, beam).inflate(0.2, 0.2, 0.2).move(0, 0, -1.5);
            assertTrue(helper, "a box beside the beam", !ShipObstacles.blocked(body, beside));
            assertTrue(helper, "one long enough to reach it", ShipObstacles.blocked(body, beside.inflate(0, 0, 1)));
            assertTrue(
                    helper,
                    "and off it",
                    ShipObstacles.noCollision(body, inside(body).move(9, -0.5, 0)));
        });
    }

    /** A ship running into a body standing on the world's ground shoves it along and is not run into by it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aShipShovesWhoIsInItsWay(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        try (TestShip ship = TestShip.launch(helper, -2.5, 3.5, 2.5)) {
            // its deck at the height of the body's middle, its edge at x 2
            StudioLivingEntity body = body(helper, helper.absoluteVec(new Vec3(2.8, 2, 2.5)), 0f);
            MoverPrefabs.give(body);
            ticks(body, 10);
            double x = body.getX();
            for (int i = 0; i < 20; i++) {
                ship.sail(0.1, 0, 0);
                tick(body);
            }
            assertTrue(helper, "moved out of its way: " + (body.getX() - x), body.getX() - x > 1.5);
            assertTrue(helper, "and not in it", ShipObstacles.noCollision(body, inside(body)));
            assertEq(helper, "on the ground still", helper.absoluteVec(new Vec3(0, 2, 0)).y, body.getY(), 1e-3);
        }
        helper.succeed();
    }

    // ---- asked about

    /** Rays, sweeps, overlaps and lines of sight meet a leaning ship's blocks where it is in the world. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatIsAskedOfBlocksMeetsAShips(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.sail(0, 0, 0, new Quaterniond().rotationY(Math.toRadians(40)).rotateZ(Math.toRadians(30)));
            Vec3 deck = ship.at(1, 0, 1);
            Vec3 above = deck.add(0, 3, 0);
            Vec3 below = deck.add(0, -3, 0);
            Vec3 normal = ship.at(0, 1, 0).subtract(ship.at(0, 0, 0));

            HitResult ray = Collision.trace(helper.getLevel(), above, below)
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .single();
            assertTrue(helper, "a ray meets it", ray != null && ray.blocking());
            assertEq(helper, "on its deck", 0.0, deck.distanceTo(ray.impactPoint()), 1e-4);
            assertEq(helper, "three blocks down", 3.0, ray.distance(), 1e-4);
            assertEq(helper, "half way", 0.5f, ray.time(), 1e-4f);
            assertEq(helper, "named where it stands", ship.place(1, -1, 1), ray.blockPos());
            assertEq(helper, "its top", Direction.UP, ray.face());
            assertEq(helper, "facing as the deck does", 0.0, normal.distanceTo(vec(ray.impactNormal())), 1e-4);

            HitResult swept = Collision.sweep(helper.getLevel(), EsShape.sphere(0.4f), UPRIGHT, above, below)
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .single();
            assertTrue(helper, "a sweep meets it", swept != null && swept.blocking());
            assertEq(helper, "resting on it", 0.4, ship.on(swept.location()).y, 1e-2);
            assertEq(helper, "facing as it does", 0.0, normal.distanceTo(vec(swept.impactNormal())), 1e-2);

            // a block of the world's before it is met first
            BlockPos roof = BlockPos.containing(deck.add(0, 2, 0));
            helper.getLevel().setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
            HitResult nearer = Collision.trace(helper.getLevel(), above, below)
                    .byChannel(CollisionChannels.ATTACK_ID)
                    .single();
            assertEq(helper, "the world's first", roof, nearer.blockPos());
            helper.getLevel().removeBlock(roof, false);

            List<OverlapResult> in = blocksAt(helper, ship.at(1, 0.3, 1));
            assertTrue(
                    helper,
                    "an overlap finds the block by it: " + in,
                    in.stream().anyMatch(each -> ship.place(1, -1, 1).equals(each.blockPos())));
            assertEq(helper, "and none a block over it", List.of(), blocksAt(helper, ship.at(1, 1, 1)));

            assertTrue(helper, "it hides what is under it", !LineOfSight.clear(helper.getLevel(), above, below));
            assertTrue(helper, "both ways", !LineOfSight.noBlockBetween(helper.getLevel(), below, above));
            assertTrue(
                    helper,
                    "not what is over it",
                    LineOfSight.clear(helper.getLevel(), ship.at(-3, 1, 0), ship.at(3, 1, 0)));
        });
    }

    /** A foot is put on the deck of a ship that leans, not on the ground close under it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFootStandsOnItsDeck(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.sail(0, 0, 0, new Quaterniond().rotationY(Math.toRadians(70)).rotateX(Math.toRadians(20)));
            ship.set(2, 0, 0, Blocks.STONE_SLAB.defaultBlockState());
            StudioLivingEntity body = body(helper, ship.at(1, 0, 0), 0f);
            BlockColumnProbe probe = new BlockColumnProbe(body);
            Vec3 deck = ship.at(0.8, 0, 0.3);
            BlockPos ground = BlockPos.containing(deck.add(0, -1.2, 0));
            helper.getLevel().setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
            Vector3f hit = new Vector3f();
            Vector3f normal = new Vector3f();
            assertTrue(
                    helper,
                    "the ground, before a frame has seen the ship",
                    probe.sweepColumn(deck.x, deck.z, deck.y + 0.5, deck.y - 1.5, 0f, hit, normal));
            assertEq(helper, "under it", ground.getY() + 1f, hit.y, 1e-3f);

            probe.seeShips(1f);
            assertTrue(
                    helper, "its deck", probe.sweepColumn(deck.x, deck.z, deck.y + 0.5, deck.y - 1.5, 0f, hit, normal));
            assertEq(helper, "where it is", (float) deck.y, hit.y, 1e-3f);
            Vec3 up = ship.at(0, 1, 0).subtract(ship.at(0, 0, 0));
            assertEq(helper, "leaning as it does", 0.0, up.distanceTo(vec(normal)), 1e-4);
            Vec3 slab = ship.at(2, 0.5, 0.1);
            assertTrue(
                    helper,
                    "a slab on it",
                    probe.sweepColumn(slab.x, slab.z, slab.y + 0.5, slab.y - 1.5, 0f, hit, normal));
            assertEq(helper, "its top", (float) slab.y, hit.y, 1e-3f);

            helper.getLevel().removeBlock(ground, false);
            ship.sink();
            probe.seeShips(1f);
            assertTrue(
                    helper,
                    "and nothing where it was",
                    !probe.sweepColumn(deck.x, deck.z, deck.y + 0.5, deck.y - 1.5, 0f, hit, normal));
        });
    }

    /** A place among a ship's blocks is told from one in the world, and put where it is. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlaceAmongItsBlocks(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.sail(0.5, 0.25, 0, new Quaterniond().rotationX(Math.toRadians(15)));
            Vec3 among = ship.among(1, 2, 3);
            Vec3 world = ship.at(1, 2, 3);
            assertEq(helper, "among them", 0.0, world.distanceTo(Ships.inWorld(helper.getLevel(), among)), 1e-6);
            assertEq(helper, "in the world as it is", world, Ships.inWorld(helper.getLevel(), world));
            Vec3 under = ship.at(1, -0.1, 0);
            assertEq(
                    helper,
                    "the ship's block there",
                    ship.place(1, -1, 0),
                    Ships.blockAt(helper.getLevel(), under.x, under.y, under.z));
            Vec3 over = ship.at(1, 0.6, 0);
            assertEq(
                    helper,
                    "and none over it",
                    BlockPos.containing(over),
                    Ships.blockAt(helper.getLevel(), over.x, over.y, over.z));
        });
    }

    // ---- put on one

    /** A body nothing moves, spawned on a deck, keeps its place on it while it sails, turns and leans, and leans with it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBodyPutOnAShipGoesWithIt(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioEntity crate = crate(helper, ship.at(2, 0, 1), 90f);
            tick(crate);
            assertTrue(helper, "aboard", crate.cargo().aboard());
            Quaternionf before = crate.esLocalOrientation(1f, new Quaternionf());
            Quaterniond by = new Quaterniond().rotationY(Math.toRadians(5)).rotateX(Math.toRadians(1));
            Quaternionf turned = new Quaternionf();
            for (int i = 0; i < 20; i++) {
                ship.sail(0.4, 0.1, -0.2, by);
                turned.premul(new Quaternionf(by));
                tick(crate);
                assertEq(
                        helper, "in its place, tick " + i, 0.0, ship.at(2, 0, 1).distanceTo(crate.position()), 1e-6);
            }
            Quaternionf now = crate.esLocalOrientation(1f, new Quaternionf());
            assertTurned(helper, "turned with it", turned.mul(before, new Quaternionf()), now);
            assertEq(helper, "its yaw as well", yawOf(now), crate.getYRot(), 0.05f);

            // moved a little by something else, it is on it from there, however far that goes in a tick
            crate.setPos(ship.at(-1, 0, 0));
            ship.sail(12, 0, 0, by);
            Vec3 there = ship.at(-1, 0, 0);
            tick(crate);
            assertEq(helper, "carried from where it was moved to", 0.0, there.distanceTo(crate.position()), 1e-4);

            // moved off, it is off
            crate.setPos(ship.at(0, 20, 0));
            Vec3 off = crate.position();
            tick(crate);
            ship.sail(1, 0, 0);
            tick(crate);
            assertTrue(helper, "off it", !crate.cargo().aboard());
            assertEq(helper, "where it was put", off, crate.position());
            assertEq(
                    helper,
                    "and nobody told it is on one",
                    ShipCargo.Seat.NONE.ship(),
                    crate.seat().ship());
        });
    }

    /** Its ship gone, a body stays where that left it, turned as it was. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aShipGoneLeavesItWhereItWas(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioEntity crate = crate(helper, ship.at(1, 0, 0), 30f);
            tick(crate);
            ship.sail(1, 1, 0, new Quaterniond().rotationY(1.0).rotateZ(0.4));
            tick(crate);
            Vec3 at = crate.position();
            Quaternionf turned = crate.esLocalOrientation(1f, new Quaternionf());
            ship.sink();
            tick(crate);
            assertTrue(helper, "off it", !crate.cargo().aboard());
            assertEq(helper, "where it was", at, crate.position());
            assertTurned(helper, "as it was", turned, crate.esLocalOrientation(1f, new Quaternionf()));
        });
    }

    /** One standing in the world is not picked up by a ship passing by, and is by one at rest: made of the ground it stood on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void onlyAShipAtRestTakesUpWhatStoodThere(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioEntity crate = crate(helper, ship.at(0, 0, 0), 0f);
            Vec3 at = crate.position();
            crate.tickCount = 100;
            for (int i = 0; i < 20; i++) {
                ship.sail(0.2, 0, 0);
                crate.tickCount++;
                tick(crate);
                assertEq(helper, "left where it stands, tick " + i, at, crate.position());
            }
            ship.sail(0, 0, 0);
            for (int i = 0; i < 10; i++) {
                crate.tickCount++;
                tick(crate);
            }
            assertTrue(helper, "aboard", crate.cargo().aboard());
            assertEq(helper, "and not moved by that", 0.0, at.distanceTo(crate.position()), 1e-6);
        });
    }

    /** On the world's own ground a ship lies against it, it is the ground it stands on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void notOffTheGroundItLiesAgainst(GameTestHelper helper) {
        onAShip(helper, ship -> {
            Vec3 pier = ship.at(4.55, 0, 0);
            BlockPos ground = BlockPos.containing(pier.x, pier.y - 0.5, pier.z);
            helper.getLevel().setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
            StudioEntity crate = crate(helper, pier, 0f);
            tick(crate);
            assertTrue(helper, "not aboard", !crate.cargo().aboard());
            helper.getLevel().removeBlock(ground, false);
            tick(crate);
            assertTrue(helper, "aboard, with no ground there", crate.cargo().aboard());
        });
    }

    /** Saved aboard, it comes back to its place on the ship wherever that is by then, though it loads before the ship. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void savedAboardItComesBackToItsPlace(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioEntity crate = crate(helper, ship.at(2, 0, -1), 45f);
            crate.setSaved(true);
            tick(crate);
            ship.sail(0.5, 0, 0, new Quaterniond().rotationY(0.3));
            tick(crate);
            CompoundTag saved = new CompoundTag();
            assertTrue(helper, "it saves", crate.save(saved));
            crate.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);

            ship.sink();
            ship.sail(3, 1, 0, new Quaterniond().rotationY(0.3));
            StudioEntity back = load(helper, saved);
            Vec3 at = back.position();
            for (int i = 0; i < 5; i++) {
                back.tickCount++;
                tick(back);
            }
            assertEq(helper, "waits where it was", at, back.position());
            CompoundTag again = new CompoundTag();
            assertTrue(helper, "saved again, waiting", back.save(again));
            back.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            back = load(helper, again);
            back.tickCount = 50;

            ship.raise();
            tick(back);
            assertTrue(helper, "aboard", back.cargo().aboard());
            assertEq(helper, "in its place", 0.0, ship.at(2, 0, -1).distanceTo(back.position()), 1e-4);

            CompoundTag other = new CompoundTag();
            assertTrue(helper, "saved on this one", back.save(other));
            back.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            ship.rename();
            back = load(helper, other);
            Vec3 left = back.position();
            back.tickCount = 50;
            ship.sail(1, 0, 0);
            tick(back);
            assertEq(helper, "and another ship is not it", left, back.position());
        });
    }

    /** A copy of one aboard is where the copy is put: on the ship there, or off it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCopyOfOneAboardIsWhereItIsPut(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioEntity crate = crate(helper, ship.at(2, 0, -1), 45f);
            crate.setSaved(true);
            tick(crate);
            CompoundTag saved = new CompoundTag();
            assertTrue(helper, "it saves", crate.save(saved));
            saved.remove("UUID");

            StudioEntity copy = load(helper, saved);
            copy.setPos(ship.at(-2, 0, 1));
            tick(copy);
            assertTrue(helper, "aboard", copy.cargo().aboard());
            assertEq(helper, "where it was put", 0.0, ship.at(-2, 0, 1).distanceTo(copy.position()), 1e-6);

            StudioEntity ashore = load(helper, saved);
            Vec3 at = ship.at(0, 5, 0);
            ashore.setPos(at);
            tick(ashore);
            ship.sail(0.5, 0, 0);
            tick(ashore);
            assertTrue(helper, "not aboard", !ashore.cargo().aboard());
            assertEq(helper, "and left there", at, ashore.position());
        });
    }

    /** Its ship known by another of its chunks when it is loaded, one saved aboard is in its place all the same. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void savedAboardUnderAnotherNumber(GameTestHelper helper) {
        onAShip(helper, ship -> {
            StudioEntity crate = crate(helper, ship.at(2, 0, -1), 45f);
            crate.setSaved(true);
            tick(crate);
            CompoundTag saved = new CompoundTag();
            assertTrue(helper, "it saves", crate.save(saved));
            crate.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            ship.knownBy(1, 0);
            StudioEntity back = load(helper, saved);
            back.tickCount = 50;
            tick(back);
            assertTrue(helper, "aboard", back.cargo().aboard());
            assertEq(helper, "in its place", 0.0, ship.at(2, 0, -1).distanceTo(back.position()), 1e-4);
        });
    }

    /** A place among a ship's blocks given to a spawn is one on the ship: a body there is aboard, and one with a mover stands. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSpawnAmongItsBlocksIsOnTheShip(GameTestHelper helper) {
        onAShip(helper, ship -> {
            ship.sail(0, 0, 0, new Quaterniond().rotationY(1.0));
            ship.sail(0, 0, 0);
            ESAssets.installServer(ESGameTestHelpers.oneTree(new ESObject("crate")));
            StudioEntity crate = StudioEntities.spawn(
                    helper.getLevel(),
                    MoverPrefabs.REF,
                    ship.among(2, 0, 2),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    tree -> {});
            assertTrue(helper, "spawned", crate != null);
            assertEq(helper, "there on the ship", 0.0, ship.at(2, 0, 2).distanceTo(crate.position()), 1e-6);
            ship.sail(2, 0, 0);
            tick(crate);
            assertEq(helper, "aboard", 0.0, ship.at(2, 0, 2).distanceTo(crate.position()), 1e-6);
            crate.discard();

            StudioLivingEntity living = StudioEntities.spawnLiving(
                    helper.getLevel(),
                    MoverPrefabs.REF,
                    ship.among(-2, 0, 0),
                    new Quaternionf(),
                    StudioEntities.Options.DEFAULT,
                    tree -> {});
            assertTrue(helper, "a living one", living != null);
            assertEq(helper, "there too", 0.0, ship.at(-2, 0, 0).distanceTo(living.position()), 1e-6);
            living.discard();

            StudioEntity walker = crate(helper, ship.at(0, 0, 0), 0f);
            tick(walker);
            assertTrue(helper, "aboard while nothing moves it", walker.cargo().aboard());
            MoverPrefabs.give(walker);
            ticks(walker, 5);
            assertTrue(
                    helper, "and on its own feet with a mover", !walker.cargo().aboard());
            assertStandsOn(helper, ship, walker);
        });
    }

    // ----

    /** Runs {@code test} with a ship over the test's middle, and has it gone after, whatever comes of it. */
    private static void onAShip(GameTestHelper helper, Consumer<TestShip> test) {
        try (TestShip ship = launch(helper)) {
            test.accept(ship);
        }
        helper.succeed();
    }

    private static TestShip launch(GameTestHelper helper) {
        return TestShip.launch(helper, 2.5, SEA, 2.5);
    }

    /** A body of a size, for a mover to move. */
    private static StudioLivingEntity body(GameTestHelper helper, Vec3 at, float yaw) {
        StudioLivingEntity body = helper.spawn(ESEntities.STUDIO_LIVING.get(), new BlockPos(2, (int) SEA + 2, 2));
        body.moveTo(at.x, at.y, at.z, yaw, 0f);
        body.setYBodyRot(yaw);
        body.setYHeadRot(yaw);
        return body;
    }

    /** One nothing moves. */
    private static StudioEntity crate(GameTestHelper helper, Vec3 at, float yaw) {
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, (int) SEA + 2, 2));
        body.moveTo(at.x, at.y, at.z, yaw, 0f);
        return body;
    }

    private static StudioEntity load(GameTestHelper helper, CompoundTag saved) {
        Entity back = EntityType.loadEntityRecursive(saved, helper.getLevel(), loaded -> loaded);
        assertTrue(helper, "it loads", back instanceof StudioEntity);
        helper.getLevel().addFreshEntity(back);
        return (StudioEntity) back;
    }

    /** A tick of {@code body} and what comes after the level's. */
    private static void tick(Entity body) {
        ESGameTestHelpers.tick(body);
        BasedRiders.carryRiders((ServerLevel) body.level());
    }

    private static void ticks(Entity body, int times) {
        for (int i = 0; i < times; i++) {
            tick(body);
        }
    }

    private static void assertStandsOn(GameTestHelper helper, TestShip ship, Entity body) {
        var mover = ESEntityRuntime.mover(body);
        assertTrue(
                helper,
                "standing, at " + ship.on(body.position()),
                mover instanceof CharacterMovementComponent character && character.isGrounded());
        assertEq(
                helper,
                "on a ship",
                MovementBaseKinds.indexOf(ShipBaseKind.INSTANCE),
                mover.state().movementBaseKind());
        assertEq(helper, "on this one", ship.key(), mover.state().movementBaseKey());
    }

    private static AABB inside(Entity body) {
        return body.getBoundingBox().deflate(1.0E-7);
    }

    private static List<OverlapResult> blocksAt(GameTestHelper helper, Vec3 at) {
        return Collision.overlap(helper.getLevel(), EsShape.sphere(0.4f), UPRIGHT, at)
                .byChannel(CollisionChannels.ATTACK_ID)
                .multi()
                .stream()
                .filter(each -> each.blockPos() != null)
                .toList();
    }

    private static Vec3 vec(Vector3f v) {
        return new Vec3(v.x, v.y, v.z);
    }

    private static float yawOf(Quaternionf turned) {
        return MovementUtils.wrapDegrees((float) -Math.toDegrees(StudioEntities.heading(turned)));
    }

    private static void assertTurned(GameTestHelper helper, String label, Quaternionf expected, Quaternionf actual) {
        float apart = 1f - Math.abs(expected.dot(actual));
        assertTrue(helper, label + ": " + expected + " and " + actual, apart < 1e-4f);
    }
}
