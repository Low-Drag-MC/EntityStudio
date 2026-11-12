package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.List;
import java.util.Random;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * <b>Where a body is, and what it is standing on</b> — {@link MoveState}'s transform, which is
 * stored relative to the movement base and read in world space.
 *
 * <p>The conversion has four cases that are each easy to get exactly backwards: attaching, detaching,
 * a base that turns, and a base that stops existing — and a fifth since bases turn every way: a
 * deck that pitches or rolls. Each moves a body by a lot when wrong and by nothing at all in a test
 * that only ever uses a base at the origin facing north.
 */
class MoveStateLocationTest {

    private static final double EPS = 1e-9;

    /** A platform whose pose the test drives by hand. */
    static final class Platform implements MovementBase {

        private final int kind;
        private final long key;
        private final int part;
        double x;
        double y;
        double z;
        final Quaterniond rotation = new Quaterniond();
        boolean alive = true;

        Platform(long key, double x, double y, double z) {
            this(0, key, BaseRef.NO_PART, x, y, z);
        }

        Platform(int kind, long key, int part, double x, double y, double z) {
            this.kind = kind;
            this.key = key;
            this.part = part;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Platform yaw(float degrees) {
            MovementUtils.yawRotation(degrees, rotation);
            return this;
        }

        @Override
        public int kind() {
            return kind;
        }

        @Override
        public long key() {
            return key;
        }

        @Override
        public int part() {
            return part;
        }

        @Override
        public boolean isValidBase() {
            return alive;
        }

        @Override
        public void pose(Vector3d position, Quaterniond rotation) {
            position.set(x, y, z);
            rotation.set(this.rotation);
        }

        @Override
        public boolean velocityAt(double x, double y, double z, Vector3d out) {
            return false;
        }
    }

    private static MoveState at(double x, double y, double z) {
        MoveState state = new MoveState();
        state.setLocationWorld(x, y, z);
        return state;
    }

    /**
     * The state as a client would receive it in a correction — through the real schema, so a field
     * that never made it onto the wire shows up here rather than in a multi-client scenario.
     */
    private static MoveState overTheWire(MoveState state) {
        ESStateSchema<MoveState> schema = MoveState.schema(List.of());
        ESStateBytes out = new ESStateBytes(64);
        schema.write(state, schema.allMask(), out);
        MoveState decoded = new MoveState();
        schema.read(decoded, schema.allMask(), ESStateBytes.reading(out.toByteArray()));
        return decoded;
    }

    private static void assertAt(MoveState state, double x, double y, double z, double eps) {
        assertEquals(x, state.locationX(), eps, "x");
        assertEquals(y, state.locationY(), eps, "y");
        assertEquals(z, state.locationZ(), eps, "z");
    }

    @Test
    void withNoBaseTheLocationIsSimplyWorldSpace() {
        MoveState state = at(120.5, 64.0, -30.25);
        assertAt(state, 120.5, 64.0, -30.25, EPS);
        assertFalse(state.hasMovementBase());
        assertTrue(state.movementBase().isNone());
    }

    /**
     * ⚠️ <b>Standing on something is not a teleport.</b> Attaching to a base re-expresses where the
     * body is; it does not move it. Writing this the other way round — keeping the stored numbers
     * and changing what they mean — puts the body at the base's position plus wherever it happened
     * to be in the world, which on a platform out at x = 200 is off the map.
     */
    @Test
    void attachingToABaseKeepsTheBodyWhereItIs() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(3, 7L, 2, 8.0, 63.0, 5.0);

        assertTrue(state.setMovementBase(boat));

        assertAt(state, 10.0, 64.0, 5.0, EPS);
        assertEquals(new BaseRef(3, 7L, 2), state.movementBase());
        assertSame(boat, state.liveMovementBase());
    }

    /** And letting go of it does not either. */
    @Test
    void steppingOffABaseKeepsTheBodyWhereItIs() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        state.setMovementBase(boat);
        boat.x = 20.0;
        state.updateCurrentMovementBase();
        double carriedTo = state.locationX();

        assertFalse(state.setMovementBase(null));

        assertEquals(carriedTo, state.locationX(), EPS);
        assertFalse(state.hasMovementBase());
        assertNull(state.liveMovementBase());
    }

    /**
     * ⭐⭐⭐ <b>This is what being carried is.</b> The offset from the platform does not change; the
     * platform's transform does; so the world location answers somewhere else. There is no velocity
     * anywhere in it.
     */
    @Test
    void aBaseThatMovesCarriesTheBody() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        state.setMovementBase(boat);

        boat.x += 0.25;
        boat.z -= 0.5;
        assertTrue(state.updateCurrentMovementBase());

        assertAt(state, 10.25, 64.0, 4.5, EPS);
    }

    /**
     * ⭐⭐⭐ <b>And a base that turns swings the body around it.</b>
     *
     * <p>The half no carried velocity can express. A body two blocks along +X from the middle of a
     * platform that turns a quarter turn ends up two blocks along +Z — Minecraft's yaw, where 90°
     * takes +X to +Z (see {@link Orientation}).
     */
    @Test
    void aBaseThatTurnsSwingsTheBodyAroundIt() {
        MoveState state = at(2.0, 64.0, 0.0);
        Platform carousel = new Platform(7, 0.0, 63.0, 0.0);
        state.setMovementBase(carousel);

        carousel.yaw(90f);
        state.updateCurrentMovementBase();

        assertAt(state, 0.0, 64.0, 2.0, 1e-9);
    }

    /**
     * ⭐⭐⭐ <b>A deck that pitches lifts what stands on its far end</b> — the rotation a yaw-only base
     * could not hold. A ramp hinged at the origin raises its far end (+Z) a quarter turn, −90° about
     * +X; a body a block above it and two along ends two up and one back.
     */
    @Test
    void aBaseThatPitchesCarriesTheBodyRoundItsHinge() {
        MoveState state = at(0.0, 65.0, 2.0);
        Platform ramp = new Platform(7, 0.0, 64.0, 0.0);
        state.setMovementBase(ramp);

        ramp.rotation.set(BaseRotationTest.aboutX(-Math.PI / 2));
        state.updateCurrentMovementBase();

        assertAt(state, 0.0, 66.0, -1.0, 1e-9);
    }

    /** A roll, about the deck's length: what stood on its right side is lowered to its right. */
    @Test
    void aBaseThatRollsCarriesTheBodyRoundItsLength() {
        MoveState state = at(2.0, 65.0, 0.0);
        Platform deck = new Platform(7, 0.0, 65.0, 0.0);
        state.setMovementBase(deck);

        deck.rotation.rotationZ(-Math.PI / 6); // +X tips down by 30°
        state.updateCurrentMovementBase();

        assertAt(state, 2.0 * Math.cos(Math.PI / 6), 65.0 - 2.0 * Math.sin(Math.PI / 6), 0.0, 1e-9);
    }

    /**
     * ⚠️ <b>Any rotation at all keeps the body where it is when it attaches</b>, and putting the same
     * world location back after a round trip through the base's frame changes nothing: the
     * conversion is the transpose of the rotation, which a sign slip anywhere would break for all but
     * the rotations a hand-picked test happens to use.
     */
    @Test
    void attachingToABaseTurnedAnyWayKeepsTheBodyWhereItIs() {
        Quaterniond[] turns = {
            new Quaterniond().rotationXYZ(0.3, -1.1, 2.0),
            new Quaterniond().rotationAxis(2.5, 1, 1, -1),
            BaseRotationTest.aboutX(Math.PI),
            new Quaterniond(0.1, 0.2, 0.3, 0.4), // not unit: normalised on capture
        };
        for (Quaterniond turn : turns) {
            MoveState state = at(3.0, 64.5, -1.0);
            Platform boat = new Platform(7, 1.0, 63.0, 1.0);
            boat.rotation.set(turn);

            state.setMovementBase(boat);
            assertAt(state, 3.0, 64.5, -1.0, 1e-9);

            state.setLocationWorld(-4.25, 70.0, 9.5);
            assertAt(state, -4.25, 70.0, 9.5, 1e-9);
        }
    }

    /**
     * A base turning by a rotation the body had already been carried through answers the same place
     * as the rotation applied to its offset — the carry is the whole rotation, not its parts.
     */
    @Test
    void aBaseTurnedEveryWayCarriesTheBodyByTheWholeRotation() {
        MoveState state = at(1.0, 65.0, 2.0);
        Platform boat = new Platform(7, 0.5, 64.0, -0.5);
        state.setMovementBase(boat);

        Quaterniond turn = new Quaterniond().rotationXYZ(0.4, 0.9, -0.2);
        boat.rotation.set(turn);
        boat.x += 3.0;
        state.updateCurrentMovementBase();

        Vector3d expected =
                turn.transform(new Vector3d(1.0 - 0.5, 65.0 - 64.0, 2.0 + 0.5)).add(3.5, 64.0, -0.5);
        assertAt(state, expected.x, expected.y, expected.z, 1e-9);
    }

    /**
     * ⚠️⚠️⚠️ <b>A platform destroyed under a rider leaves the rider standing there</b>, not at the
     * world origin.
     *
     * <p>Unreal's {@code UpdateCurrentMovementBase} clears the base fields and leaves the location —
     * which is base-relative — meaning something else entirely. Here that is a body teleported to
     * within a few blocks of (0, 0, 0) the instant a boat is broken under it.
     */
    @Test
    void aBaseThatGoesAwayLeavesTheBodyWhereItWas() {
        MoveState state = at(300.0, 64.0, -120.0);
        Platform boat = new Platform(7, 299.0, 63.0, -120.0);
        boat.rotation.rotationXYZ(0.2, 1.0, 0.1);
        state.setMovementBase(boat);

        boat.alive = false;
        assertFalse(state.updateCurrentMovementBase());

        assertAt(state, 300.0, 64.0, -120.0, 1e-9);
        assertFalse(state.hasMovementBase());
    }

    /**
     * ⚠️ <b>Re-attaching a decoded state does not move the body.</b> A correction arrives with a
     * reference and a captured pose and no live object; finding the object again is recognising the
     * base the state was already measured against, not stepping onto a new one. Written as
     * {@code setMovementBase} — the obvious thing — it re-measures against the platform's
     * <i>present</i> pose, which discards exactly the travel the correction was about.
     */
    @Test
    void resolvingABaseDoesNotRemeasureAgainstIt() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(4, 7L, 1, 8.0, 63.0, 5.0);
        state.setMovementBase(boat);

        MoveState decoded = overTheWire(state);
        boat.x = 50.0; // the platform has moved on since the state was captured

        decoded.resolveMovementBase((kind, key, part) -> kind == 4 && key == 7L && part == 1 ? boat : null);

        assertEquals(10.0, decoded.locationX(), EPS, "still where it was when it was captured");
        assertSame(boat, decoded.liveMovementBase());

        decoded.updateCurrentMovementBase();
        assertEquals(52.0, decoded.locationX(), EPS, "and now it catches up with the platform");
    }

    /**
     * ⚠️⚠️⚠️ <b>A correction is decoded over a state that is already holding a platform</b>, and the
     * reference is what travels — the live object cannot. Keeping the one we happened to be holding
     * gives a corrected client a body carried by the boat it <i>used</i> to be standing on, with the
     * reference saying otherwise and nothing in between disagreeing loudly enough to notice.
     */
    @Test
    void decodingOverALiveStateForgetsThePlatformItWasHolding() {
        Platform leaving = new Platform(1, 0.0, 63.0, 0.0);
        Platform arriving = new Platform(2, 100.0, 63.0, 0.0);
        MoveState live = at(0.5, 64.0, 0.0);
        live.setMovementBase(leaving);

        MoveState sent = at(100.5, 64.0, 0.0);
        sent.setMovementBase(arriving);
        ESStateSchema<MoveState> schema = MoveState.schema(List.of());
        ESStateBytes out = new ESStateBytes(64);
        schema.write(sent, schema.allMask(), out);
        schema.read(live, schema.allMask(), ESStateBytes.reading(out.toByteArray()));

        assertEquals(2L, live.movementBaseKey());
        assertNull(live.liveMovementBase());
        leaving.x = 500.0; // the boat it used to be on sails away
        live.resolveMovementBase((kind, key, part) -> key == 1L ? leaving : arriving);
        live.updateCurrentMovementBase();

        assertEquals(100.5, live.locationX(), EPS, "carried by the boat it is on, not by the one it left");
    }

    /** A base that cannot be found is dropped, and the body stays where the capture said it was. */
    @Test
    void anUnresolvableBaseIsDroppedWithoutMovingTheBody() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        boat.rotation.rotationXYZ(0.5, -0.4, 0.3);
        state.setMovementBase(boat);

        MoveState decoded = overTheWire(state);
        decoded.resolveMovementBase((kind, key, part) -> null);

        assertAt(decoded, 10.0, 64.0, 5.0, 1e-9);
        assertFalse(decoded.hasMovementBase());
    }

    /**
     * ⚠️ A base is the kind, the key <b>and</b> the part: two bones of one giant are two bases, and
     * the same number in two kinds is two different things.
     */
    @Test
    void aBaseIsItsKindItsKeyAndItsPart() {
        MoveState state = at(0.0, 64.0, 0.0);
        state.setMovementBase(new Platform(1, 7L, 3, 0.0, 63.0, 0.0));

        assertTrue(state.isOnMovementBase(new Platform(1, 7L, 3, 5.0, 0.0, 0.0)));
        assertFalse(state.isOnMovementBase(new Platform(1, 7L, 4, 0.0, 63.0, 0.0)), "another part");
        assertFalse(state.isOnMovementBase(new Platform(2, 7L, 3, 0.0, 63.0, 0.0)), "another kind");
        assertFalse(state.isOnMovementBase(new Platform(1, 8L, 3, 0.0, 63.0, 0.0)), "another one");
        assertFalse(state.isOnMovementBase(null));
        assertTrue(at(0.0, 0.0, 0.0).isOnMovementBase(null), "on nothing, and asked about nothing");
    }

    /**
     * ⚠️ <b>A step is a world-space displacement even on a turned base.</b> Added to the stored
     * numbers directly it would be applied along the platform's axes, so a body walking north on a
     * boat that has turned 90° would walk west instead — smoothly, and only when the boat is
     * turned.
     */
    @Test
    void aStepIsTakenInWorldSpaceWhateverTheBaseIsDoing() {
        MoveState state = at(0.0, 64.0, 0.0);
        Platform boat = new Platform(7, 0.0, 63.0, 0.0);
        boat.rotation.rotationXYZ(0.3, 1.2, -0.7);
        state.setMovementBase(boat);

        state.moveByWorld(0.5f, 0f, 0f);

        assertAt(state, 0.5, 64.0, 0.0, 1e-6);
    }

    /**
     * ⚠️⚠️⚠️ <b>Out where a float cannot name a coordinate.</b>
     *
     * <p>A Minecraft coordinate runs to 30,000,000 and a float has 24 bits of mantissa: one float
     * step out there is two blocks. The plane constraint learned this by failing every game test by
     * half a block, because GameTest places its structures at coordinates like 10,875,603. A
     * location that a tick of walking cannot move is not a location.
     */
    @Test
    void theLocationSurvivesFarFromSpawn() {
        double far = 29_000_000.0;
        MoveState state = at(far, 64.0, 10_875_603.5);

        state.moveByWorld(0.216f, 0f, 0f); // one tick of walking

        assertEquals(far + 0.216, state.locationX(), 1e-6);
        assertNotEquals(far, state.locationX(), "a float would not have moved at all");
    }

    /** And on a turned base out there, carried by a sliver: the offset is small, the pose is a double. */
    @Test
    void aTurnedBaseFarFromSpawnStillCarriesBySmallAmounts() {
        MoveState state = at(29_000_000.5, 64.0, 10_875_603.25);
        Platform boat = new Platform(7, 29_000_000.0, 63.0, 10_875_603.0);
        boat.rotation.rotationXYZ(0.1, 0.7, 0.0);
        state.setMovementBase(boat);

        boat.x += 0.001;
        state.updateCurrentMovementBase();

        assertAt(state, 29_000_000.501, 64.0, 10_875_603.25, 1e-6);
    }

    /** A copy is a copy: the location, the base and the captured pose all come with it. */
    @Test
    void copyingAStateCopiesWhereItIsAndWhatItIsStandingOn() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(2, 7L, 5, 8.0, 63.0, 5.0);
        boat.rotation.rotationXYZ(0.2, 0.77, -0.3);
        state.setMovementBase(boat);

        MoveState copy = state.copy();

        assertAt(copy, state.locationX(), state.locationY(), state.locationZ(), EPS);
        assertEquals(new BaseRef(2, 7L, 5), copy.movementBase());
        assertSame(boat, copy.liveMovementBase());
        assertTrue(copy.capturedBaseRotation(new Quaterniond())
                .equals(state.capturedBaseRotation(new Quaterniond()), 0.0));
        assertTrue(state.matches(copy));
    }

    /** The same base found again as another object is held without re-measuring; another base is refused. */
    @Test
    void rebindingHoldsTheSameBaseAsAnotherObject() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(2, 7L, 1, 8.0, 63.0, 5.0);
        state.setMovementBase(boat);
        boat.x = 9.0;

        Platform again = new Platform(2, 7L, 1, 9.0, 63.0, 5.0);
        state.rebindMovementBase(again);
        assertSame(again, state.liveMovementBase());
        assertEquals(10.0, state.locationX(), EPS, "not re-measured: still against the old capture");
        state.updateCurrentMovementBase();
        assertEquals(11.0, state.locationX(), EPS, "carried from it by the new object");

        Assertions.assertThrows(
                IllegalArgumentException.class, () -> state.rebindMovementBase(new Platform(2, 8L, 1, 0, 0, 0)));
    }

    /**
     * ⭐⭐⭐ <b>All of it actually travels.</b> A correction is the only message where our number for
     * where a body is, is the authority — so a location that stayed in memory would be a correction
     * that told the client to go back to (0, 0, 0).
     */
    @Test
    void theWireCarriesWhereTheBodyIsAndWhatItIsStandingOn() {
        MoveState state = at(10.5, 64.25, -3.75);
        Platform boat = new Platform(5, 1L << 40, 9, 8.0, 63.0, 5.0);
        boat.rotation.rotationXYZ(-0.4, 0.77, 1.3);
        state.setMovementBase(boat);
        state.angularVelocityDegrees.set(1f, -90f, 0.5f);

        MoveState decoded = overTheWire(state);

        assertAt(decoded, 10.5, 64.25, -3.75, 1e-9);
        assertEquals(new BaseRef(5, 1L << 40, 9), decoded.movementBase());
        assertEquals(8.0, decoded.capturedBaseX(), EPS);
        assertEquals(63.0, decoded.capturedBaseY(), EPS);
        assertEquals(5.0, decoded.capturedBaseZ(), EPS);
        assertTrue(
                decoded.capturedBaseRotation(new Quaterniond())
                        .equals(state.capturedBaseRotation(new Quaterniond()), 0.0),
                "to the bit");
        assertEquals(-90f, decoded.angularVelocityDegrees.y, 1e-6f);
        assertTrue(state.matches(decoded), "and it is the same state on both sides");
    }

    /**
     * ⚠️⚠️ <b>A copy and the wire keep the captured rotation to the bit</b>, for any rotation: a replay compares states
     * exactly. Normalising a quaternion again is not a no-op in floating point — about a third of random rotations
     * move a bit — so the rotation is normalised once, when a kind hands it over, and never after.
     */
    @Test
    void aCopyAndTheWireKeepTheCapturedRotationToTheBit() {
        Random random = new Random(58);
        for (int i = 0; i < 2000; i++) {
            Platform boat = new Platform(7, random.nextDouble() * 100, 64.0, random.nextDouble() * 100);
            boat.rotation.set(
                    random.nextGaussian(), random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
            if (i == 0) {
                boat.rotation.rotationXYZ(-2.0, -1.8, 0.3); // one that moves when normalised twice
            }
            MoveState state = at(50.0, 65.0, 50.0);
            state.setMovementBase(boat);

            Quaterniond captured = state.capturedBaseRotation(new Quaterniond());
            assertTrue(state.copy().matches(state), "a copy, rotation " + i);
            MoveState decoded = overTheWire(state);
            assertTrue(decoded.matches(state), "the wire, rotation " + i);
            assertTrue(decoded.capturedBaseRotation(new Quaterniond()).equals(captured, 0.0), "bits, rotation " + i);
        }
    }

    /** A kind handing over no rotation at all — zero, NaN, infinite — is read as none, not as a NaN location. */
    @Test
    void aRotationThatIsNotOneIsTakenAsNone() {
        double[][] broken = {{0, 0, 0, 0}, {Double.NaN, 0, 0, 1}, {Double.POSITIVE_INFINITY, 0, 0, 1}};
        for (double[] q : broken) {
            MoveState state = at(3.0, 64.0, 4.0);
            Platform boat = new Platform(7, 1.0, 63.0, 1.0);
            boat.rotation.set(q[0], q[1], q[2], q[3]);
            state.setMovementBase(boat);
            assertAt(state, 3.0, 64.0, 4.0, 1e-12);
            assertTrue(state.capturedBaseRotation(new Quaterniond()).equals(new Quaterniond(), 0.0));
        }
    }

    /**
     * ⭐ <b>In the air off a base the body is measured against it and not carried</b>: re-captured, it keeps its place in
     * the world and its place on the base follows; caught up (a correction, a watched body), it keeps its place on the
     * base. Landing, it is carried again.
     */
    @Test
    void aBaseLeftIntoTheAirIsFollowedNotCarried() {
        MoveState state = at(10.0, 65.0, 5.0);
        Platform deck = new Platform(7, 8.0, 64.0, 5.0);
        state.setMovementBase(deck);
        assertTrue(state.isCarriedByBase());

        state.leaveMovementBase();
        assertTrue(state.hasMovementBase() && !state.isCarriedByBase());
        deck.x += 1.0;
        deck.yaw(30f);
        assertTrue(state.updateCurrentMovementBase());
        assertAt(state, 10.0, 65.0, 5.0, 1e-9);
        Vector3d onDeck = new Vector3d(state.relativeX(), state.relativeY(), state.relativeZ());
        assertEquals(
                new Vector3d(1.0, 1.0, 0.0).rotateY(Math.toRadians(30)).x,
                onDeck.x,
                1e-9,
                "its place on the deck went the other way: the deck turned under it");

        deck.x += 2.0;
        assertTrue(state.catchUpWithMovementBase());
        assertEquals(12.0, state.locationX(), 1e-9, "caught up: its place on the deck kept");

        state.setMovementBase(deck);
        assertTrue(state.isCarriedByBase(), "landed: carried again");
    }

    /** Whether the base carries the body travels with it, copies with it and decides whether two states match. */
    @Test
    void whetherTheBaseCarriesTravelsAndMatters() {
        MoveState state = at(10.0, 65.0, 5.0);
        state.setMovementBase(new Platform(7, 8.0, 64.0, 5.0));
        MoveState carried = state.copy();
        state.leaveMovementBase();

        assertFalse(overTheWire(state).isCarriedByBase());
        assertFalse(state.copy().isCarriedByBase());
        assertTrue(overTheWire(state).matches(state));
        assertFalse(carried.matches(state), "the same place, carried or not, is two states");
        state.setMovementBase(null);
        assertTrue(at(0, 0, 0).isCarriedByBase() == false && !state.hasMovementBase());
    }

    /**
     * ⭐ <b>A correction's place on a base, put where this end saw the base</b>: the server's place on the deck kept, its
     * capture of the deck replaced by this client's of the same moment — so the body lands on the deck this client
     * draws. A state on another base is left as it came.
     */
    @Test
    void aPlaceOnABaseIsPutWhereThisEndSawTheBase() {
        Platform serverDeck = new Platform(7, 100.0, 64.0, 0.0);
        MoveState server = at(101.0, 65.0, 0.0);
        server.setMovementBase(serverDeck);
        server.leaveMovementBase();

        Platform clientDeck = new Platform(7, 99.5, 64.0, 0.0).yaw(10f); // the same deck, seen half a block behind
        MoveState client = at(100.5, 65.0, 0.0);
        client.setMovementBase(clientDeck);

        MoveState correction = overTheWire(server);
        correction.yaw = 30f;
        correction.measureAgainstCaptureOf(client);
        Vector3d expected =
                clientDeck.rotation.transform(new Vector3d(1.0, 1.0, 0.0)).add(99.5, 64.0, 0.0);
        assertAt(correction, expected.x, expected.y, expected.z, 1e-9);
        assertFalse(correction.isCarriedByBase(), "and still in the air off it");
        assertEquals(40f, correction.yaw, 1e-4f, "facing turned by how much further this end has the deck turned");

        MoveState elsewhere = at(0, 65, 0);
        elsewhere.setMovementBase(new Platform(8, 0.0, 64.0, 0.0));
        MoveState untouched = overTheWire(server);
        untouched.measureAgainstCaptureOf(elsewhere);
        assertAt(untouched, 101.0, 65.0, 0.0, 1e-9);
    }

    /** One byte says "on nothing", the way nearly every body in the world is. */
    @Test
    void noBaseCostsOneByteOnTheWire() {
        ESStateBytes none = new ESStateBytes(8);
        BaseRef.write(none, BaseRef.NO_KIND, 0L, BaseRef.NO_PART);
        assertEquals(1, none.toByteArray().length);
        assertSame(BaseRef.NONE, BaseRef.read(ESStateBytes.reading(none.toByteArray())));

        ESStateBytes some = new ESStateBytes(8);
        BaseRef.write(some, 0, -5L, BaseRef.NO_PART);
        assertEquals(new BaseRef(0, -5L, BaseRef.NO_PART), BaseRef.read(ESStateBytes.reading(some.toByteArray())));
    }

    /**
     * ⚠️ <b>Far from spawn as well</b>, which is the case a {@code vec3f} would have passed the test
     * above and failed here. GameTest places its structures at coordinates like 10,875,603.
     */
    @Test
    void theWireCarriesACoordinateAFloatCouldNotHold() {
        MoveState state = at(29_000_000.5, 64.0, 10_875_603.25);

        MoveState decoded = overTheWire(state);

        assertEquals(29_000_000.5, decoded.locationX(), EPS);
        assertEquals(10_875_603.25, decoded.locationZ(), EPS);
    }

    /**
     * ⭐ <b>A replay that ended up somewhere else is a replay that failed</b>, and now says so.
     * Before the state had a location, two states could compare identical while the two bodies
     * stood a block apart.
     */
    @Test
    void twoStatesInDifferentPlacesDoNotMatch() {
        MoveState here = at(10.0, 64.0, 5.0);
        MoveState there = at(10.0, 64.0, 5.5);
        assertFalse(here.matches(there));
    }

    /**
     * ⚠️ And two states at the same world position measured against <b>different moments of the same
     * platform's travel</b> do not match either: they say different things about where on the
     * platform the body is, which is what a correction is about. A turn alone is a different moment.
     */
    @Test
    void twoStatesMeasuredAgainstDifferentMomentsDoNotMatch() {
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        MoveState early = at(10.0, 64.0, 5.0);
        early.setMovementBase(boat);

        boat.x = 9.0;
        MoveState late = at(10.0, 64.0, 5.0);
        late.setMovementBase(boat);

        assertEquals(early.locationX(), late.locationX(), EPS, "the same place in the world");
        assertFalse(early.matches(late), "and not the same place on the boat");

        boat.x = 8.0;
        boat.rotation.set(BaseRotationTest.aboutX(0.01));
        MoveState tipped = at(10.0, 64.0, 5.0);
        tipped.setMovementBase(boat);
        assertFalse(early.matches(tipped), "nor on a boat that has tipped since");
    }
}
