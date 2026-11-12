package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntent;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.Boat;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3f;

/**
 * <b>A body standing on something that moves goes with it</b> — Unreal's based movement.
 *
 * <p>⚠️ Vanilla carries nothing — stand on a boat and it slides out from under you — so there was
 * no existing behaviour to match and no existing behaviour to break. What makes it reachable here
 * is that almost the only standable things in the game are boats and the like, and an EntityStudio
 * prefab can be mounted on one with {@code CONTROL} and drive it.
 *
 * <p>The platform is moved by hand rather than by a second mover, deliberately: what is under test
 * is finding a base and differencing it, and a test that also had to drive a boat correctly would
 * fail for two reasons and only report one.
 */
@GameTestHolder(EntityStudio.MODID)
public final class BasedMovementGameTest {

    private BasedMovementGameTest() {}

    /** How far the platform moves each tick. Big enough to measure, small enough not to leave the rider behind. */
    private static final double STEP = 0.08;

    private static final double EPS = 1e-6;

    private static Boat platform(GameTestHelper helper, BlockPos at) {
        Boat boat = helper.spawn(EntityType.BOAT, at);
        boat.setNoGravity(true);
        return boat;
    }

    /**
     * A body dropped onto {@code boat} and given time to land on it.
     *
     * <p>⚠️ It <b>asserts</b> that it landed on the boat rather than beside it, and every test here
     * goes through it. Without that, a rider that missed leaves the tests measuring a body standing
     * on the floor — which is carried nowhere, is not fast, and stops when nothing moves. Three
     * green assertions about nothing; two of them really were green before this check existed.
     */
    private static StudioEntity riderOn(GameTestHelper helper, Boat boat) {
        StudioEntity rider = helper.spawn(
                ESEntities.STUDIO_ENTITY.get(), BlockPos.containing(boat.getX(), boat.getY() + 2, boat.getZ()));
        MoverPrefabs.give(rider);
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        EntityStudio.LOGGER.info(
                "[es] boat top {} rider {} mode {}",
                boat.getBoundingBox().maxY,
                rider.getY(),
                rider.movement().state().modeId);
        assertTrue(
                helper,
                "the rider landed on the boat (top " + boat.getBoundingBox().maxY + ") rather than beside it: it is at "
                        + rider.getY(),
                rider.getY() > boat.getBoundingBox().maxY - 0.1);
        return rider;
    }

    /** {@link #riderOn}, with the player's own input component on it rather than nothing. */
    private static StudioEntity steeredRiderOn(GameTestHelper helper, Boat boat, boolean baseRelative) {
        StudioEntity rider = helper.spawn(
                ESEntities.STUDIO_ENTITY.get(), BlockPos.containing(boat.getX(), boat.getY() + 2, boat.getZ()));
        MoverPrefabs.giveBody(rider, () -> {
            ESObject root = new ESObject("Root");
            root.addComponent(new CharacterMovementComponent());
            PlayerInputComponent input = new PlayerInputComponent();
            input.setUseBaseRelativeMovement(baseRelative);
            root.addComponent(input);
            return root;
        });
        rider.setPos(boat.getX(), boat.getY() + 1.0, boat.getZ());
        for (int i = 0; i < 20; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertTrue(
                helper,
                "the rider landed on the boat rather than beside it",
                rider.getY() > boat.getBoundingBox().maxY - 0.1);
        return rider;
    }

    /**
     * ⭐⭐ <b>A request made on a deck means the same thing on the deck when it is simulated</b> —
     * Unreal's {@code bUseBaseRelativeMovement} / {@code bUsingMovementBase}, end to end.
     *
     * <p>The request is made while the boat faces 90° and simulated after it has turned to 180°,
     * which is what the server always sees a round trip later. "Forward along the world's +Z" was
     * forward along some line of the deck; after the deck's quarter turn that line points along
     * −X, and that is where the body has to go. The control is the same request made in world
     * space, which still goes along +Z.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aRequestMadeOnADeckTurnsWithTheDeck(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Vector3f relative = pushAfterTheDeckTurns(helper, new BlockPos(2, 3, 2), true);
        Vector3f world = pushAfterTheDeckTurns(helper, new BlockPos(6, 3, 2), false);
        EntityStudio.LOGGER.info("[es] base-relative push went {}, world-space push went {}", relative, world);
        assertTrue(
                helper,
                "relative to the deck, the push turned with it to −X: " + relative,
                relative.x < -0.5f && Math.abs(relative.z) < 0.3f);
        assertTrue(helper, "in world space it did not: " + world, world.z > 0.5f && Math.abs(world.x) < 0.3f);
        helper.succeed();
    }

    /** The rider's velocity after one "forward" request made at 90° and simulated at 180°. */
    private static Vector3f pushAfterTheDeckTurns(GameTestHelper helper, BlockPos at, boolean baseRelative) {
        Boat boat = platform(helper, at);
        boat.setYRot(90f);
        StudioEntity rider = steeredRiderOn(helper, boat, baseRelative);
        MovementComponent mover = rider.movement();
        PlayerInputComponent input = ESEntityRuntime.find(rider, PlayerInputComponent.class);
        assertTrue(helper, "the rider has the input component", input != null);
        assertEq(
                helper,
                "and knows what it stands on",
                (long) boat.getId(),
                mover.state().movementBaseKey());
        mover.state().velocity.zero();

        // made now: forward, looking along the world's +Z
        input.externalIntent().look(0f, 0f).move(1f, 0f);
        MoveIntentBuilder out = new MoveIntentBuilder();
        out.reset(mover.yaw(), 0f);
        input.produceInput(0, out);
        MoveIntent request = out.build(0);
        assertEq(
                helper,
                "the request says whether it is relative to the deck",
                baseRelative,
                CharacterIntentBlock.of(request).usingMovementBase);

        // simulated later, after the deck has turned a quarter — without carrying the rider round,
        // so what is measured is the request and not the platform's own turn
        boat.setYRot(180f);
        mover.state().updateCurrentMovementBase();
        request.applyTo(mover);
        ESGameTestHelpers.tick(rider);
        return new Vector3f(mover.state().velocity.x, 0f, mover.state().velocity.z);
    }

    /**
     * ⭐⭐⭐ <b>The rider goes with the platform.</b>
     *
     * <p>Not "roughly": the platform is moved a fixed amount per tick and the rider has to cover
     * the same ground, because the carry is the platform's own displacement and nothing else.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aRiderIsCarriedByWhatItStandsOn(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(1, 3, 1));
        StudioEntity rider = riderOn(helper, boat);
        double riderFrom = rider.getX();
        int ticks = 10;
        for (int i = 0; i < ticks; i++) {
            boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
        }

        double carried = rider.getX() - riderFrom;
        EntityStudio.LOGGER.info("[es] platform moved {}, rider moved {}", STEP * ticks, carried);
        // ⚠️ One tick's worth of slack: the first tick on a base carries nothing, because there is
        // no previous position to difference against and inventing one would be a lurch.
        assertTrue(
                helper,
                "the rider was carried " + carried + " of " + (STEP * ticks),
                carried > STEP * (ticks - 2) && carried < STEP * (ticks + 1));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Being carried is not going fast.</b>
     *
     * <p>The carry is swept on its own and never put into the velocity: while it stands on the
     * platform a body's velocity is its own, as Unreal's based movement keeps it ("keep same
     * velocity"). What it takes with it when it leaves is the next test's.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void beingCarriedDoesNotMakeTheBodyFast(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(1, 3, 1));
        StudioEntity rider = riderOn(helper, boat);

        for (int i = 0; i < 10; i++) {
            boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
        }

        float speed = rider.movement().horizontalSpeed();
        EntityStudio.LOGGER.info("[es] carried rider reports its own speed as {}", speed);
        assertTrue(helper, "a carried body is not moving under its own power, got " + speed, speed < 0.05f);
        helper.succeed();
    }

    /**
     * ⭐ <b>A jump off a moving platform keeps the platform's velocity</b> — Unreal's jump does
     * ({@code BasicInstantMovementEffects.cpp:224-246}). It used to leave with its own and nothing
     * else, and the deck sailed on beneath it.
     *
     * <p>The platform moves on the tick of the jump too, so the jump is taken from a deck that is
     * carrying the body at that moment — the one thing that makes "the platform's velocity"
     * something to have.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void jumpingOffAMovingPlatformKeepsItsVelocity(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(1, 3, 1));
        StudioEntity rider = riderOn(helper, boat);
        CharacterMovementComponent mover = rider.movement();
        // each step as the boat's own tick takes it: where it was kept first, which is what its speed is read from
        for (int i = 0; i < 4; i++) {
            boat.setOldPosAndRot();
            boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
        }

        assertTrue(helper, "it can jump", mover.jump());
        boat.setOldPosAndRot();
        boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
        ESGameTestHelpers.tick(rider);

        float deck = (float) (STEP * 20);
        EntityStudio.LOGGER.info("[es] jumped off a deck moving {} b/s: velocity {}", deck, mover.state().velocity);
        assertTrue(helper, "it is in the air", !mover.isGrounded());
        // the deck's speed, less a tick of the air's own braking — a body that left with only its
        // own, which was nothing, would have nothing to brake
        float kept = mover.state().velocity.x;
        assertTrue(
                helper,
                "and took the deck's velocity with it: " + kept + " of " + deck,
                kept > deck - 0.45f && kept <= deck + 1e-3f);
        helper.succeed();
    }

    /**
     * ⚠️ A body teleported off a moving platform is on nothing — Unreal's teleport leaves it with no
     * base ({@code BasicInstantMovementEffects.cpp:61-66}) — so the platform's travel that tick does
     * not follow it to where it landed.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aTeleportOffAMovingPlatformLeavesItBehind(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(1, 3, 1));
        StudioEntity rider = riderOn(helper, boat);
        MovementComponent mover = rider.movement();
        for (int i = 0; i < 4; i++) {
            boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
        }

        net.minecraft.core.BlockPos floor = helper.absolutePos(new BlockPos(3, 2, 3));
        double toX = floor.getX() + 0.5;
        double toZ = floor.getZ() + 0.5;
        assertTrue(
                helper,
                "queued",
                mover.queueInstantEffect(
                        com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect.to(toX, floor.getY(), toZ)));
        boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
        ESGameTestHelpers.tick(rider);

        assertEq(helper, "landed where it was sent, not a deck's step beyond it", toX, rider.getX(), 1e-4);
        assertTrue(helper, "on no platform", !mover.state().hasMovementBase());
        helper.succeed();
    }

    /**
     * <b>A body clear of a platform is not carried by it.</b>
     *
     * <p>⚠️ What this does <b>not</b> prove is the {@code grounded} gate, and the attempt is worth
     * recording. Removing that gate survives every test here, because at the only height where "in
     * the air" and "something is under my feet" can disagree — a couple of centimetres, the tick a
     * jump leaves the ground — the body has landed again by the time the tick ends, so the gate
     * changes no answer. It earns its place by keeping a world query off every falling body in the
     * game, and a performance guard is not something a behaviour test can hold down.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aBodyClearOfAPlatformIsNotCarried(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(1, 3, 1));
        StudioEntity rider = riderOn(helper, boat);
        MovementComponent mover = rider.movement();

        double x = rider.getX();
        for (int i = 0; i < 8; i++) {
            rider.setPos(rider.getX(), boat.getBoundingBox().maxY + 1.5, rider.getZ());
            mover.state().velocity.set(0f, 0f, 0f);
            boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
        }

        EntityStudio.LOGGER.info(
                "[es] airborne rider drifted {} while the platform moved {}", rider.getX() - x, STEP * 8);
        assertEq(helper, "a body clear of the platform does not drift with it", x, rider.getX(), 1e-4);
        helper.succeed();
    }

    /** Nothing under the body is nothing carried — and the body is left exactly where it was. */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void withNothingToStandOnNothingIsCarried(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity alone = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(alone);
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(alone);
        }
        double x = alone.getX();
        double z = alone.getZ();

        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.tick(alone);
        }
        assertEq(helper, "a body on plain ground is not carried anywhere", x, alone.getX(), EPS);
        assertEq(helper, "on either axis", z, alone.getZ(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A platform that turns swings its rider around it.</b>
     *
     * <p>The half that a carried <i>velocity</i> could not express at all, and the reason based
     * movement is now a base-relative position rather than a sampled speed: a velocity has no
     * rotation in it, so a body standing off-centre on a boat that spun on the spot stayed exactly
     * where it was while the deck turned underneath it.
     *
     * <p>The rider is put half a block along +X of the boat's middle and the boat is turned a
     * quarter turn; Minecraft's yaw takes +X to +Z, so the rider has to arrive half a block along
     * +Z instead. ⚠️ Turned in ten steps rather than in one, because a quarter turn in a single
     * tick is a 0.7-block sideways sweep and the test would be measuring what it collided with.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aTurningPlatformSwingsItsRiderAround(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(2, 3, 2));
        StudioEntity rider = riderOn(helper, boat);
        rider.setPos(boat.getX() + 0.5, rider.getY(), boat.getZ());
        ESGameTestHelpers.tick(rider); // one tick to take the offset as its place on the boat

        for (int i = 0; i < 10; i++) {
            boat.setYRot(boat.getYRot() + 9f);
            ESGameTestHelpers.tick(rider);
        }

        double alongX = rider.getX() - boat.getX();
        double alongZ = rider.getZ() - boat.getZ();
        EntityStudio.LOGGER.info("[es] after a quarter turn the rider sits at ({}, {}) of the boat", alongX, alongZ);
        assertEq(helper, "swung round to +Z of the boat", 0.5, alongZ, 0.15);
        assertEq(helper, "and off the +X it started on", 0.0, alongX, 0.15);
        helper.succeed();
    }

    /**
     * ⭐ <b>And turns the rider's facing with it.</b>
     *
     * <p>Standing on a rotating deck and ending up facing somewhere else is the whole point; a body
     * that kept its world facing would have the deck slide round underneath it.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aTurningPlatformTurnsTheRidersFacing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(2, 3, 2));
        StudioEntity rider = riderOn(helper, boat);
        ESGameTestHelpers.tick(rider);
        float from = rider.movement().yaw();

        for (int i = 0; i < 10; i++) {
            boat.setYRot(boat.getYRot() + 9f);
            ESGameTestHelpers.tick(rider);
        }

        float turned = rider.movement().yaw() - from;
        EntityStudio.LOGGER.info("[es] the boat turned 90 and the rider turned {}", turned);
        assertEq(helper, "the rider went round with the deck", 90f, turned, 2f);
        helper.succeed();
    }

    /**
     * ⚠️ <b>{@code ignoreBaseRotation} suppresses the facing and nothing else</b> — Unreal applies
     * it to the component's quaternion and leaves the position alone, because "ignore base rotation"
     * has never meant "ignore where the platform moved me to". A rider on a carousel who has asked
     * not to be turned is still carried around the circle.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void ignoringBaseRotationStillCarriesTheRiderRound(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(2, 3, 2));
        StudioEntity rider = riderOn(helper, boat);
        MovementComponent mover = rider.movement();
        mover.settings().characterMovement().ignoreBaseRotation = true;
        rider.setPos(boat.getX() + 0.5, rider.getY(), boat.getZ());
        ESGameTestHelpers.tick(rider);
        float from = mover.yaw();

        for (int i = 0; i < 10; i++) {
            boat.setYRot(boat.getYRot() + 9f);
            ESGameTestHelpers.tick(rider);
        }

        EntityStudio.LOGGER.info(
                "[es] ignoring base rotation: facing {} -> {}, offset ({}, {})",
                from,
                mover.yaw(),
                rider.getX() - boat.getX(),
                rider.getZ() - boat.getZ());
        assertEq(helper, "the facing was left alone", from, mover.yaw(), 1f);
        assertEq(helper, "and the rider still went round with the deck", 0.5, rider.getZ() - boat.getZ(), 0.15);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A constrained rider is held on its plane while the platform travels across it.</b>
     *
     * <p>Reaches the one thing inside the tick that reads where the body is <i>before</i> it has
     * moved: the plane's pull-back. Working out the carry moves the state's location by a tick of
     * the platform's travel — that is what a carry is — and the location has to be <b>put back</b>
     * before the solver runs, because the body has not gone anywhere yet and the sweep is what will
     * take it there.
     *
     * <p>Left pre-carried, the constraint measures the drift of a position the body has not reached,
     * subtracts a correction for it, and walks the rider <i>backwards</i> along the plane's normal
     * by one carry every tick — smoothly, and only for a constrained body on a moving platform,
     * which is why nothing else here notices.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aConstrainedRiderIsHeldOnItsPlaneWhileCarried(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(2, 3, 2));
        StudioEntity rider = riderOn(helper, boat);
        MovementComponent mover = rider.movement();
        double heldAt = rider.getZ();
        mover.settings().get(PlanarConstraintSettings.TYPE).constrainToPlane = true;
        mover.settings()
                .get(PlanarConstraintSettings.TYPE)
                .planeConstraintNormal
                .set(0f, 0f, 1f);
        mover.settings().get(PlanarConstraintSettings.TYPE).planeConstraintOffset = heldAt;

        // the platform travels ACROSS the plane, which is the only direction that can expose this
        for (int i = 0; i < 8; i++) {
            boat.setPos(boat.getX(), boat.getY(), boat.getZ() + STEP);
            ESGameTestHelpers.tick(rider);
        }

        EntityStudio.LOGGER.info(
                "[es] constrained rider held at {} after the boat moved {}", rider.getZ() - heldAt, STEP * 8);
        assertEq(helper, "held on its plane however far the platform travelled across it", heldAt, rider.getZ(), 0.05);
        helper.succeed();
    }

    /**
     * ⚠️ And the platform stopping stops the carry, on the tick it stops — the carry is this tick's
     * difference, not a velocity that keeps going.
     */
    @GameTest(template = "empty", timeoutTicks = 600)
    @PrefixGameTestTemplate(false)
    public static void aStoppedPlatformCarriesNothing(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        Boat boat = platform(helper, new BlockPos(1, 3, 1));
        StudioEntity rider = riderOn(helper, boat);

        for (int i = 0; i < 6; i++) {
            boat.setPos(boat.getX() + STEP, boat.getY(), boat.getZ());
            ESGameTestHelpers.tick(rider);
        }
        ESGameTestHelpers.tick(rider); // one tick of the platform standing still
        double settled = rider.getX();

        for (int i = 0; i < 6; i++) {
            ESGameTestHelpers.tick(rider);
        }
        assertEq(helper, "the rider stops when the platform does", settled, rider.getX(), 1e-4);
        helper.succeed();
    }
}
