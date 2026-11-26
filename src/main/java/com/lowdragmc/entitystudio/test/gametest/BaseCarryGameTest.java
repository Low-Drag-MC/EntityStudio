package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.BaseRef;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.runtime.control.ControllerComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.ProxyTimeline;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.BasedRiders;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MoveBatch;
import com.lowdragmc.entitystudio.runtime.movement.MoveSnapshot;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementRole;
import com.lowdragmc.entitystudio.runtime.movement.ReplayBackend;
import com.lowdragmc.entitystudio.runtime.movement.ServerPrediction;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.test.gametest.TestPlatforms.Platform;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;

/**
 * How a body on a base is carried (doc 58-2): the base settled at the end of the tick along the body's down,
 * the carry after the level's tick for a base that moves after its rider, what a body leaving takes along, a replay
 * catching up with a base that has moved on, the server comparing a claim on the base it is made on, and a watcher
 * drawing a rider on the base as it sees the base.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BaseCarryGameTest {

    private BaseCarryGameTest() {}

    private static final TestPlatforms PLATFORMS = TestPlatforms.KIND;

    /**
     * A lift going down faster than a body falls keeps its rider. The base used to be looked for at the top of
     * the tick, before the carry, in 0.08 under the feet: a lift down faster than that per tick had gone from under the
     * body by the time it looked, and the body fell after it. Found at the end of the tick, after the carry took the
     * body down with it, the lift is under the feet.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aLiftGoingDownFasterThanAFallKeepsItsRider(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat lift = helper.spawn(EntityType.BOAT, new BlockPos(3, 7, 2));
        lift.setNoGravity(true);
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 9, 2));
        MovementComponent mover = MoverPrefabs.give(rider);
        rider.setPos(lift.getX(), lift.getY() + 1.0, lift.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the lift", (long) lift.getId(), mover.state().movementBaseKey());

        for (int i = 0; i < 10; i++) {
            lift.setPos(lift.getX(), lift.getY() - 0.25, lift.getZ());
            ESGameTestHelpers.tick(rider);
            assertEq(helper, "standing on its top, tick " + i, lift.getBoundingBox().maxY, rider.getY(), 1e-3);
            assertEq(
                    helper,
                    "and still on it, tick " + i,
                    (long) lift.getId(),
                    mover.state().movementBaseKey());
        }
        helper.succeed();
    }

    /**
     * A base that moves after its rider's tick carries the rider before the tick is out — and only once: the
     * rider's own next tick finds nothing left to carry. What a rigid body stepped after the entities, or an entity
     * ticking after the rider, used to leave a tick behind.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBaseMovingAfterItsRiderCarriesItBeforeTheTickIsOut(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        MovementComponent mover = body.movement();
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            double x = body.getX();
            double z = body.getZ();
            float yaw = mover.state().yaw;

            platform.x += 0.3;
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "carried at the end of the level's tick", x + 0.3, body.getX(), 1e-6);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "and not again by its own", x + 0.3, body.getX(), 1e-6);

            MovementUtils.yawRotation(90f, platform.rotation);
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "swung round with the turn", platform.x, body.getX(), 1e-6);
            assertEq(helper, "a block south", z + 1.0, body.getZ(), 1e-6);
            assertEq(helper, "and turned with it", MovementUtils.wrapDegrees(yaw + 90f), mover.state().yaw, 1e-3f);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "neither carried nor turned again", platform.x, body.getX(), 1e-6);
            assertEq(helper, "nor turned again", MovementUtils.wrapDegrees(yaw + 90f), mover.state().yaw, 1e-3f);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A body leaving a base takes along what the base says a point of it goes at — Unreal's jump off a moving
     * platform, at the feet: a kind that knows its speed (a rigid body) is asked, whichever way round it and the body
     * tick. Here it moves after the body, so the tick of the jump itself carries nothing.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aJumpTakesTheSpeedItsBaseSays(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        CharacterMovementComponent mover = body.movement();
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.0);
            float deck = 0.2f * helper.getLevel().tickRateManager().tickrate();
            platform.velocity = new Vector3d(deck, 0, 0);
            ESGameTestHelpers.tick(body);
            for (int i = 0; i < 4; i++) {
                platform.x += 0.2;
                BasedRiders.carryRiders(helper.getLevel());
                ESGameTestHelpers.tick(body);
            }
            assertTrue(helper, "it can jump", mover.jump());
            ESGameTestHelpers.tick(body);
            float kept = mover.state().velocity.x;
            EntityStudio.LOGGER.info("[es] jumped off a deck the kind says goes {} b/s: {}", deck, kept);
            assertTrue(helper, "in the air", !mover.isGrounded());
            // less a tick of the air's braking, 0.4 b/s here, and not a fraction of it
            assertTrue(
                    helper,
                    "with the deck's speed: " + kept + " of " + deck,
                    kept > deck - 0.45f && kept <= deck + 1e-3f);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A body running two frames in one tick leaves an entity base at its speed, once — a server's copy of a
     * client's body runs none in one tick and two in the next. The speed is the entity's own last tick, which does not
     * care; the carry since the body's last frame was the base's travel over two ticks, and read as one tick's it sent
     * the body off at twice the boat's speed.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void twoFramesInOneTickLeaveAtTheBoatsSpeedOnce(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 3, 2));
        boat.setNoGravity(true);
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 5, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(rider);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the boat", (long) boat.getId(), mover.state().movementBaseKey());

        // the boat ticks after the body, as the level's order may have it: its own tick, then the carry after
        for (int i = 0; i < 3; i++) {
            ESGameTestHelpers.tick(rider);
            sail(boat, helper);
        }
        sail(boat, helper); // a tick the body runs no frame in
        assertTrue(helper, "it can jump", mover.jump());
        ESGameTestHelpers.tick(rider);
        float boatSpeed = 0.2f * helper.getLevel().tickRateManager().tickrate();
        float kept = mover.state().velocity.x;
        EntityStudio.LOGGER.info("[es] jumped off a boat going {} b/s after a skipped frame: {}", boatSpeed, kept);
        assertTrue(
                helper,
                "the boat's speed, once: " + kept + " of " + boatSpeed,
                kept > boatSpeed - 0.45f && kept <= boatSpeed + 1e-3f);
        ESGameTestHelpers.tick(rider); // the second frame of the tick
        assertTrue(helper, "still in the air", !mover.isGrounded());
        helper.succeed();
    }

    /**
     * A body standing on a sailing boat is on the ground to vanilla too. The carry after the level's tick is the
     * tick's last {@code Entity.move}, a move across with no fall, and it left {@code onGround} false under a mover
     * walking on the deck: the player model played a jump on a boat, and whatever else asks vanilla (the elytra's start,
     * the server's command checks) heard the body was in the air.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyStandingOnASailingBoatIsOnTheGround(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 3, 2));
        boat.setNoGravity(true);
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 5, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(rider);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the boat", (long) boat.getId(), mover.state().movementBaseKey());

        for (int i = 0; i < 4; i++) {
            ESGameTestHelpers.tick(rider);
            sail(boat, helper);
            assertTrue(helper, "walking on the deck (mode " + mover.modeId() + ")", mover.isOnGround());
            assertTrue(helper, "carried after the level's tick, and on the ground to vanilla", rider.onGround());
        }
        helper.succeed();
    }

    /**
     * A boat moved outside its own tick still gives its speed — rowed by another player, it is moved when that
     * player's packet is handled and its own tick sees it stand still ({@code xo} is where it already was). Measured
     * between the ends of the level's ticks, the jump takes the boat's speed all the same.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBoatMovedOutsideItsTickStillGivesItsSpeed(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 3, 2));
        boat.setNoGravity(true);
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 5, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(rider);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the boat", (long) boat.getId(), mover.state().movementBaseKey());

        // moved as a packet moves it, before the body's tick and never by its own: xo stays where it was spawned
        for (int i = 0; i < 4; i++) {
            boat.setPos(boat.getX() + 0.2, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
            BasedRiders.carryRiders(helper.getLevel());
        }
        assertTrue(helper, "it can jump", mover.jump());
        ESGameTestHelpers.tick(rider);
        float boatSpeed = 0.2f * helper.getLevel().tickRateManager().tickrate();
        float kept = mover.state().velocity.x;
        EntityStudio.LOGGER.info("[es] jumped off a boat moved outside its tick, going {} b/s: {}", boatSpeed, kept);
        assertTrue(
                helper,
                "the boat's speed: " + kept + " of " + boatSpeed,
                kept > boatSpeed - 0.45f && kept <= boatSpeed + 1e-3f);
        helper.succeed();
    }

    /**
     * A jump far from a big deck's middle is still a jump on the deck — "off the deck" is measured from where
     * the body left it, not from the deck's middle: twenty blocks out on a long ship, the jump is still measured against
     * the ship.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aJumpFarFromABigDecksMiddleIsStillOnTheDeck(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        CharacterMovementComponent mover = body.movement();
        try {
            PLATFORMS.standOn(body, body.getX() - 20.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            assertTrue(
                    helper,
                    "on the deck, twenty blocks from its middle",
                    mover.state().isCarriedByBase());
            assertTrue(helper, "it can jump", mover.jump());
            ESGameTestHelpers.tick(body);
            ESGameTestHelpers.tick(body);
            assertTrue(helper, "in the air", !mover.isGrounded());
            assertTrue(
                    helper,
                    "and still measured against the deck it left",
                    mover.state().hasMovementBase() && !mover.state().isCarriedByBase());
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A base made again under the same key keeps its rider — a rigid body's replica is rebuilt when its shapes
     * change (building on a ship): the handle held goes invalid, and the base is looked up again by its key rather than
     * fallen off for a tick (the client not carried while the server is, a correction after).
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBaseMadeAgainUnderItsKeyKeepsItsRider(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        MovementComponent mover = body.movement();
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            double x = body.getX();
            platform.generation++; // made again: the handle held is no longer it
            platform.x += 0.3;
            ESGameTestHelpers.tick(body);
            assertEq(helper, "carried by it all the same", x + 0.3, body.getX(), 1e-6);
            assertTrue(
                    helper,
                    "and still on it",
                    mover.state().isCarriedByBase() && mover.state().movementBaseKey() == platform.key);
            platform.generation++;
            platform.x += 0.2;
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "and after the level's tick too", x + 0.5, body.getX(), 1e-6);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * Carried is not walked: the deck's travel adds nothing to the distances the body counts walked and moved, as
     * vanilla counts none for a passenger. Swept by {@code Entity.move}, both carries did: a body standing on a sailing
     * deck bobbed its view and paced its footsteps as if it walked.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyCarriedByItsBaseIsNotWalked(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            BasedRiders.carryRiders(helper.getLevel());
            double x = body.getX();
            float walked = body.walkDist;
            float moved = body.moveDist;
            for (int i = 0; i < 5; i++) {
                platform.x += 0.3; // before the body's tick: the carry in it
                ESGameTestHelpers.tick(body);
                platform.x += 0.2; // after it: the carry after the level's tick
                BasedRiders.carryRiders(helper.getLevel());
            }
            assertEq(helper, "carried both ways", x + 2.5, body.getX(), 1e-6);
            assertEq(helper, "and walked nowhere", walked, body.walkDist, 1e-4f);
            assertEq(helper, "nor moved", moved, body.moveDist, 1e-4f);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A body standing on a sailing boat stands, its legs still: vanilla's limb swing is stepped by the body's own
     * stride across its base, not by the base's travel. Measured from where the entity was a tick ago, a boat that moved
     * before its rider's tick walked the rider in place.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyStandingOnASailingBoatDoesNotWalkInPlace(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 3, 2));
        boat.setNoGravity(true);
        Pig rider = ESGameTestHelpers.pig(helper, new BlockPos(6, 2, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(rider);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            rider.setOldPosAndRot(); // as the level does before each entity's tick: what the stride is measured from
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the boat", (long) boat.getId(), mover.state().movementBaseKey());
        double x = rider.getX();

        for (int i = 0; i < 10; i++) {
            boat.setOldPosAndRot();
            boat.setPos(boat.getX() + 0.2, boat.getY(), boat.getZ()); // the boat's tick, ahead of its rider's
            rider.setOldPosAndRot();
            ESGameTestHelpers.tick(rider);
            BasedRiders.carryRiders(helper.getLevel());
        }
        assertEq(helper, "carried along", x + 2.0, rider.getX(), 1e-3);
        float carried = rider.walkAnimation.speed();
        assertTrue(helper, "standing, its legs still: " + carried, carried < 0.05f);

        for (int i = 0; i < 3; i++) {
            mover.addInputVector(0f, 0f, 1f);
            rider.setOldPosAndRot();
            ESGameTestHelpers.tick(rider);
        }
        float walking = rider.walkAnimation.speed();
        assertTrue(helper, "and its own walk across the deck strides: " + walking, walking > 0.2f);
        helper.succeed();
    }

    /** One tick of the boat, as its own tick would take it, and the carry after the level's tick. */
    private static void sail(Boat boat, GameTestHelper helper) {
        boat.setOldPosAndRot();
        boat.setPos(boat.getX() + 0.2, boat.getY(), boat.getZ());
        BasedRiders.carryRiders(helper.getLevel());
    }

    /**
     * A body teleported off a turning base after its tick is not swung about it — the carry after the level's
     * tick would measure it against the base from where the teleport put it, and swing it about the base's pivot with
     * the teleport's distance for a lever. It is left where it was put, and its next tick asks what it stands on.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyTeleportedOffATurningBoatIsNotSwungAboutIt(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 3, 2));
        boat.setNoGravity(true);
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 5, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(rider);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the boat", (long) boat.getId(), mover.state().movementBaseKey());

        double toX = boat.getX() + 2.0;
        double toZ = boat.getZ() + 1.5;
        rider.setPos(toX, helper.absolutePos(new BlockPos(0, 2, 0)).getY(), toZ); // on the floor, beside the boat
        boat.setYRot(boat.getYRot() + 10f);
        BasedRiders.carryRiders(helper.getLevel());
        assertEq(helper, "not swung: x", toX, rider.getX(), 1e-9);
        assertEq(helper, "not swung: z", toZ, rider.getZ(), 1e-9);

        boat.setYRot(boat.getYRot() + 10f);
        ESGameTestHelpers.tick(rider);
        assertTrue(helper, "and off the boat once it looks", !mover.state().hasMovementBase());
        assertEq(helper, "still where it was put", toX, rider.getX(), 1e-3);
        helper.succeed();
    }

    /**
     * A correction with nothing to replay, on a boat that has moved on — the restore puts the body where the
     * server saw the boat, and the next tick carries it to where this side has the boat, rather than asking what it
     * stands on there (nothing, in mid-air where the boat was) and falling off. On a LAN the correction mostly names
     * the newest move, so there is nothing to replay.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aCorrectionWithNothingToReplayStaysOnTheBoat(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = helper.spawn(EntityType.BOAT, new BlockPos(3, 4, 2));
        boat.setNoGravity(true);
        StudioEntity rider = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 6, 2));
        CharacterMovementComponent mover = MoverPrefabs.give(rider);
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "on the boat", (long) boat.getId(), mover.state().movementBaseKey());
        double onDeck = rider.getX() - boat.getX();

        MoveSnapshot authoritative = new MoveSnapshot();
        authoritative.capture(mover, rider);
        var schema = mover.moveStateSchema();
        ESStateBytes wire = new ESStateBytes(128);
        schema.write(authoritative.state(), schema.allMask(), wire);
        schema.read(authoritative.state(), schema.allMask(), ESStateBytes.reading(wire.toByteArray()));
        // this side's boat, since: clear of where the body stood, so nothing is under it there
        boat.setPos(boat.getX() + 1.5, boat.getY(), boat.getZ());

        assertTrue(
                helper,
                "the correction applies",
                backend.correctAfter(mover, rider, backend.latestTick(), authoritative));
        ESGameTestHelpers.tick(rider);
        assertEq(
                helper,
                "carried to the boat, not fallen off it",
                (long) boat.getId(),
                mover.state().movementBaseKey());
        assertEq(helper, "where it stood on it", boat.getX() + onDeck, rider.getX(), 1e-6);
        assertEq(helper, "standing on it", boat.getBoundingBox().maxY, rider.getY(), 1e-3);
        helper.succeed();
    }

    /**
     * A replay re-reads a request made on a turning deck against the deck as it is turned now — Unreal converts
     * at simulation time and does not rewind bases. Pushed "forward on the deck" while it faced one way, replayed after
     * a quarter turn, the push goes the deck's new forward.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aReplayReadsADeckRequestAgainstTheDeckNow(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity body = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(3, 2, 2));
        MoverPrefabs.giveBody(body, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            PlayerInputComponent input = new PlayerInputComponent();
            input.setUseBaseRelativeMovement(true);
            root.addComponent(input);
            return root;
        });
        MovementComponent mover = ESEntityRuntime.mover(body);
        PlayerInputComponent input = ESEntityRuntime.find(body, PlayerInputComponent.class);
        assertTrue(helper, "the tree built", mover != null && input != null);
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(body);
        }
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "on the deck", platform.key, mover.state().movementBaseKey());

            input.externalIntent().look(0f, 0f).move(1f, 0f); // forward, along +Z while the deck faces 0
            ESGameTestHelpers.tick(body);
            int mark = backend.latestTick();
            float alongZ = mover.state().velocity.z;
            assertTrue(helper, "it pushed along +Z: " + mover.state().velocity, alongZ > 0.1f);

            MovementUtils.yawRotation(90f, platform.rotation); // the deck turns a quarter
            assertTrue(helper, "replayed", backend.replayFrom(mover, body, mark));
            // Minecraft's yaw: +Z turned by 90° points along −X
            assertEq(helper, "the deck's forward now: x", -alongZ, mover.state().velocity.x, 1e-3f);
            assertEq(helper, "and not the old one: z", 0f, mover.state().velocity.z, 1e-3f);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A correction on a base that has moved on since — bases are not rewound (Unreal's reconcile): the state
     * is put back where the server measured it on the base, the first replayed tick catches the body up with all the
     * base's travel since, and the rest carry nothing. The correction arrives as bytes, with no live base behind it, as
     * one from a server does: the replay finds the base again by its reference. A replay that did not carry left the
     * body where the base was when the correction was made.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aCorrectionOnABaseThatMovedOnCatchesUpWithIt(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        MovementComponent mover = body.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            for (int i = 0; i < 3; i++) {
                ESGameTestHelpers.tick(body);
            }
            int mark = backend.latestTick();
            MoveSnapshot authoritative = new MoveSnapshot();
            authoritative.capture(mover, body);
            // over the wire: the reference and the captured pose, and no object
            var schema = mover.moveStateSchema();
            ESStateBytes wire = new ESStateBytes(128);
            schema.write(authoritative.state(), schema.allMask(), wire);
            schema.read(authoritative.state(), schema.allMask(), ESStateBytes.reading(wire.toByteArray()));
            assertTrue(
                    helper,
                    "a decoded state holds no base",
                    authoritative.state().liveMovementBase() == null);

            for (int i = 0; i < 3; i++) {
                platform.x += 0.1;
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "carried along", platform.x + 1.0, body.getX(), 1e-6);

            assertTrue(helper, "the correction applies", backend.correctAfter(mover, body, mark, authoritative));
            assertEq(helper, "caught up with where the base is now", platform.x + 1.0, body.getX(), 1e-6);
            assertEq(helper, "still on it", platform.key, mover.state().movementBaseKey());
            assertTrue(helper, "found again", mover.state().liveMovementBase() != null);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * The server compares a claim made on a base on that base — Unreal's reconcile on the relative location.
     * The client sees the base somewhere else in the world (a round trip and an interpolation apart), so the same place
     * on the deck is a different place in the world: compared in the world, every move on a moving base would be
     * corrected. A claim made on another base, or none, is compared in the world.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aClaimOnTheSameBaseIsComparedOnTheBase(GameTestHelper helper) {
        StudioEntity onDeck = drivable(helper, new BlockPos(3, 2, 2));
        StudioEntity elsewhere = drivable(helper, new BlockPos(5, 2, 4));
        MovementComponent deckMover = ESEntityRuntime.mover(onDeck);
        MovementComponent otherMover = ESEntityRuntime.mover(elsewhere);
        assertTrue(helper, "the trees built", deckMover != null && otherMover != null);
        try {
            for (int seq = 0; seq < 6; seq++) {
                deckMover.prediction().receive(batch(onDeck, seq, 0, null));
                otherMover.prediction().receive(batch(elsewhere, seq, 0, null));
                ESGameTestHelpers.tick(onDeck);
                ESGameTestHelpers.tick(elsewhere);
            }
            Platform deck = PLATFORMS.standOn(onDeck, onDeck.getX() - 1.0, onDeck.getY(), onDeck.getZ(), 0.0);
            Platform other = PLATFORMS.standOn(elsewhere, elsewhere.getX(), elsewhere.getY(), elsewhere.getZ(), 0.0);
            deckMover.prediction().receive(batch(onDeck, 6, 0, null));
            otherMover.prediction().receive(batch(elsewhere, 6, 0, null));
            ESGameTestHelpers.tick(onDeck);
            ESGameTestHelpers.tick(elsewhere);
            deckMover.prediction().correctionFor(deckMover, onDeck);
            otherMover.prediction().correctionFor(otherMover, elsewhere);
            assertEq(helper, "on the deck", deck.key, deckMover.state().movementBaseKey());

            // five blocks off in the world, exactly right on the deck
            MoveState state = deckMover.state();
            deckMover
                    .prediction()
                    .receive(batch(
                            onDeck,
                            7,
                            5.0,
                            new MoveBatch.BaseClaim(
                                    state.movementBaseKind(),
                                    deck.key,
                                    BaseRef.NO_PART,
                                    state.relativeX(),
                                    state.relativeY(),
                                    state.relativeZ())));
            ESGameTestHelpers.tick(onDeck);
            assertTrue(
                    helper,
                    "right on the deck is right",
                    deckMover.prediction().correctionFor(deckMover, onDeck) == null);

            // and a block off on the deck, right in the world
            deckMover
                    .prediction()
                    .receive(batch(
                            onDeck,
                            8,
                            0,
                            new MoveBatch.BaseClaim(
                                    state.movementBaseKind(),
                                    deck.key,
                                    BaseRef.NO_PART,
                                    state.relativeX() + 1.0,
                                    state.relativeY(),
                                    state.relativeZ())));
            ESGameTestHelpers.tick(onDeck);
            assertTrue(
                    helper,
                    "a block off on the deck is corrected",
                    deckMover.prediction().correctionFor(deckMover, onDeck) != null);

            // on another base than the server's: compared in the world, where it is five blocks off
            MoveState otherState = otherMover.state();
            otherMover
                    .prediction()
                    .receive(batch(
                            elsewhere,
                            7,
                            5.0,
                            new MoveBatch.BaseClaim(
                                    otherState.movementBaseKind(),
                                    other.key + 1000,
                                    BaseRef.NO_PART,
                                    otherState.relativeX(),
                                    otherState.relativeY(),
                                    otherState.relativeZ())));
            ESGameTestHelpers.tick(elsewhere);
            assertTrue(
                    helper,
                    "a claim on another base is compared in the world",
                    otherMover.prediction().correctionFor(otherMover, elsewhere) != null);
        } finally {
            PLATFORMS.forget(onDeck);
            PLATFORMS.forget(elsewhere);
        }
        helper.succeed();
    }

    /**
     * A claim made in the air off a deck is compared on the deck it left, till the body comes down: the two
     * ends put the body in the air off the deck each sees, and have it go the same way from the same spot on it. A claim
     * on a base the body did not leave is compared in the world.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aClaimInTheAirIsComparedOnTheDeckItLeft(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        CharacterMovementComponent mover = body.movement();
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            assertEq(helper, "on the deck", platform.key, mover.state().movementBaseKey());

            assertTrue(helper, "it can jump", mover.jump());
            ESGameTestHelpers.tick(body);
            assertTrue(helper, "in the air", !mover.isGrounded());
            assertTrue(
                    helper,
                    "measured against the deck it left, not carried by it",
                    mover.state().hasMovementBase() && !mover.state().isCarriedByBase());
            MoveBatch.BaseClaim claim = mover.baseClaim();
            assertEq(helper, "claiming on the deck it left", platform.key, claim.key());

            ServerPrediction.Claim fiveOff = new ServerPrediction.Claim(
                    body.getX() + 5.0, body.getY(), body.getZ(), 0f, "", MoveBatch.NO_TRACK, 0, claim);
            assertEq(
                    helper,
                    "five off in the world, right on the deck",
                    0.0,
                    fiveOff.distanceSquared(mover, body),
                    1e-9);

            double x = body.getX();
            platform.x += 0.3; // the deck goes on under a body in the air
            ESGameTestHelpers.tick(body);
            assertEq(helper, "which is not carried", x, body.getX(), 1e-9);
            assertEq(
                    helper,
                    "and so is elsewhere on the deck",
                    claim.x() - 0.3,
                    mover.state().relativeX(),
                    1e-9);

            ServerPrediction.Claim elsewhere = new ServerPrediction.Claim(
                    body.getX() + 5.0,
                    body.getY(),
                    body.getZ(),
                    0f,
                    "",
                    MoveBatch.NO_TRACK,
                    0,
                    new MoveBatch.BaseClaim(
                            claim.kind(), claim.key() + 1000, BaseRef.NO_PART, claim.x(), claim.y(), claim.z()));
            assertEq(
                    helper,
                    "on a base it did not leave: in the world",
                    25.0,
                    elsewhere.distanceSquared(mover, body),
                    1e-6);

            for (int i = 0; i < 40 && !mover.isGrounded(); i++) {
                ESGameTestHelpers.tick(body);
            }
            assertTrue(helper, "down again", mover.isGrounded());
            assertTrue(helper, "carried by the deck again", mover.state().isCarriedByBase());
            assertEq(
                    helper,
                    "and claiming on it",
                    platform.key,
                    mover.baseClaim().key());
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A body in the air off a deck that has gone far away from it — a long fall off its edge — is measured in the world
     * again: the two ends' disagreement about how the deck is turned grows with the distance.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aBodyFarFromTheDeckItLeftIsMeasuredInTheWorld(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        CharacterMovementComponent mover = body.movement();
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX(), body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            assertTrue(helper, "it can jump", mover.jump());
            ESGameTestHelpers.tick(body);
            assertTrue(
                    helper,
                    "in the air off the deck",
                    mover.state().hasMovementBase() && !mover.state().isCarriedByBase());

            platform.x += 20.0; // the deck sails away under it
            ESGameTestHelpers.tick(body);
            assertTrue(
                    helper,
                    "too far from it to be measured against it",
                    !mover.state().hasMovementBase());
            assertTrue(helper, "and claimed in the world", mover.baseClaim().isNone());
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A correction made in the air off a deck puts the body off the deck as this end sees it: the server's
     * place relative to its deck, on this end's deck — not the server's world position, which off a deck the two ends
     * see apart is off this end's deck by that much, and would come down elsewhere on it.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aCorrectionInTheAirLandsOffThisEndsDeck(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        CharacterMovementComponent mover = body.movement();
        ReplayBackend backend = new ReplayBackend(64);
        mover.setBackend(backend);
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            ESGameTestHelpers.tick(body);
            assertTrue(helper, "it can jump", mover.jump());
            ESGameTestHelpers.tick(body);
            assertTrue(
                    helper,
                    "in the air off the deck",
                    mover.state().hasMovementBase() && !mover.state().isCarriedByBase());
            double x = body.getX();

            // the server's state of the same frame, measured against its deck — which it has half a block further on
            MoveSnapshot authoritative = new MoveSnapshot();
            authoritative.capture(mover, body);
            MoveState seenThere = new MoveState();
            seenThere.setLocationWorld(body.getX(), body.getY(), body.getZ());
            platform.x += 0.5;
            seenThere.setMovementBase(PLATFORMS.resolve(body.level(), platform.key, BaseRef.NO_PART));
            platform.x -= 0.5;
            authoritative.state().measureAgainstCaptureOf(seenThere);
            var schema = mover.moveStateSchema();
            ESStateBytes wire = new ESStateBytes(128);
            schema.write(authoritative.state(), schema.allMask(), wire);
            schema.read(authoritative.state(), schema.allMask(), ESStateBytes.reading(wire.toByteArray()));

            assertTrue(
                    helper,
                    "the correction applies",
                    backend.correctAfter(mover, body, backend.latestTick(), authoritative));
            assertEq(helper, "off this end's deck, where it was", x, body.getX(), 1e-9);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    /**
     * A watcher draws a rider on the base as the watcher sees the base, not where the server saw it: the two
     * are a round trip and an interpolation apart, and a rider placed by the server's capture slides about on the deck
     * it is drawn on (Unreal's does, doc 58 UE §7 #26).
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aWatcherDrawsARiderOnTheBaseAsItSeesIt(GameTestHelper helper) {
        StudioEntity body = TestPlatforms.standingBody(helper);
        MovementComponent mover = body.movement();
        mover.assumeRole(MovementRole.SIMULATED);
        ESGameTestHelpers.tick(body);
        assertTrue(helper, "a watched copy", mover.isInterpolating());
        try {
            Platform platform = PLATFORMS.standOn(body, body.getX() - 1.0, body.getY(), body.getZ(), 0.0);
            PLATFORMS.stepOff(body, platform);
            double y = body.getY();
            double z = body.getZ();
            double serverX = platform.x;
            long frame = ESGameTestHelpers.clearFrame(body.level());
            ProxyTimeline timeline = null;
            for (int n = 0; n < 8; n++) {
                timeline = ESGameTestHelpers.tellProxy(mover, body.level(), frame + n, said -> {
                    said.setLocationWorld(serverX + 1.0, y, z);
                    said.setMovementBase(PLATFORMS.resolve(body.level(), platform.key, BaseRef.NO_PART));
                });
            }
            platform.x = serverX + 2.0; // where this client sees it
            for (int i = 0; i < 5; i++) {
                timeline.advance();
                ESGameTestHelpers.tick(body);
            }
            assertEq(helper, "on the deck as this side sees it", platform.x + 1.0, body.getX(), 1e-6);
            assertEq(helper, "on it", platform.key, mover.state().movementBaseKey());

            platform.x += 0.5; // the base moving after the watched body's tick: drawn with it all the same
            BasedRiders.carryRiders(helper.getLevel());
            assertEq(helper, "put back on it after the level's tick", platform.x + 1.0, body.getX(), 1e-6);
        } finally {
            PLATFORMS.forget(body);
        }
        helper.succeed();
    }

    private static StudioEntity drivable(GameTestHelper helper, BlockPos at) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), at);
        MoverPrefabs.giveBody(entity, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            root.addComponent(new PlayerInputComponent());
            root.addComponent(new ControllerComponent());
            return root;
        });
        return entity;
    }

    /** "Nothing asked", numbered, claiming the body is where it is ({@code worldOff} further east) and on {@code base}. */
    private static MoveBatch batch(StudioEntity entity, int seq, double worldOff, MoveBatch.BaseClaim base) {
        MoveState state = entity.movement().state();
        return new MoveBatch(
                1,
                List.of(MoveIntent.NONE.withSeq(seq)),
                entity.getX() + worldOff,
                entity.getY(),
                entity.getZ(),
                state.yaw,
                state.modeId,
                MoveBatch.trackOf(state),
                MoveBatch.modifiersOf(state),
                base == null ? entity.movement().baseClaim() : base);
    }
}
