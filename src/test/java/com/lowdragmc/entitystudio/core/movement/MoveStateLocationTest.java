package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Where a body is, and what it is standing on</b> — {@link MoveState}'s transform, which is
 * stored relative to the movement base and read in world space.
 *
 * <p>The conversion looks like two lines of trigonometry and has four cases that are each easy to
 * get exactly backwards: attaching, detaching, a base that turns, and a base that stops existing.
 * Three of them move a body by a lot when they are wrong and by nothing at all in a test that only
 * ever uses a base at the origin facing north.
 */
class MoveStateLocationTest {

    private static final double EPS = 1e-9;

    /** A platform whose transform the test drives by hand. */
    private static final class Platform implements MovementBase {

        private final int id;
        double x;
        double y;
        double z;
        float yaw;
        boolean alive = true;

        Platform(int id, double x, double y, double z) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public int id() {
            return id;
        }

        @Override
        public boolean isValidBase() {
            return alive;
        }

        @Override
        public double baseX() {
            return x;
        }

        @Override
        public double baseY() {
            return y;
        }

        @Override
        public double baseZ() {
            return z;
        }

        @Override
        public float baseYaw() {
            return yaw;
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

    @Test
    void withNoBaseTheLocationIsSimplyWorldSpace() {
        MoveState state = at(120.5, 64.0, -30.25);
        assertEquals(120.5, state.locationX(), EPS);
        assertEquals(64.0, state.locationY(), EPS);
        assertEquals(-30.25, state.locationZ(), EPS);
        assertEquals(MoveState.NO_BASE, state.movementBaseId());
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
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);

        assertTrue(state.setMovementBase(boat));

        assertEquals(10.0, state.locationX(), EPS);
        assertEquals(64.0, state.locationY(), EPS);
        assertEquals(5.0, state.locationZ(), EPS);
        assertEquals(7, state.movementBaseId());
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
        assertEquals(MoveState.NO_BASE, state.movementBaseId());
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

        assertEquals(10.25, state.locationX(), EPS);
        assertEquals(4.5, state.locationZ(), EPS);
        assertEquals(64.0, state.locationY(), EPS, "and nothing happened vertically");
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

        carousel.yaw = 90f;
        state.updateCurrentMovementBase();

        assertEquals(0.0, state.locationX(), 1e-6);
        assertEquals(2.0, state.locationZ(), 1e-6);
    }

    /** Attaching to a base that is already turned still keeps the body where it is. */
    @Test
    void attachingToATurnedBaseKeepsTheBodyWhereItIs() {
        MoveState state = at(3.0, 64.0, -1.0);
        Platform boat = new Platform(7, 1.0, 63.0, 1.0);
        boat.yaw = 37f;

        state.setMovementBase(boat);

        assertEquals(3.0, state.locationX(), 1e-6);
        assertEquals(-1.0, state.locationZ(), 1e-6);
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
        state.setMovementBase(boat);

        boat.alive = false;
        assertFalse(state.updateCurrentMovementBase());

        assertEquals(300.0, state.locationX(), EPS);
        assertEquals(64.0, state.locationY(), EPS);
        assertEquals(-120.0, state.locationZ(), EPS);
        assertEquals(MoveState.NO_BASE, state.movementBaseId());
    }

    /**
     * ⚠️ <b>Re-attaching a decoded state does not move the body.</b> A correction arrives with an id
     * and a captured transform and no live object; finding the object again is recognising the base
     * the state was already measured against, not stepping onto a new one. Written as
     * {@code setMovementBase} — the obvious thing — it re-measures against the platform's
     * <i>present</i> position, which discards exactly the travel the correction was about.
     */
    @Test
    void resolvingABaseDoesNotRemeasureAgainstIt() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        state.setMovementBase(boat);

        MoveState decoded = overTheWire(state);
        boat.x = 50.0;   // the platform has moved on since the state was captured

        decoded.resolveMovementBase(id -> id == 7 ? boat : null);

        assertEquals(10.0, decoded.locationX(), EPS, "still where it was when it was captured");
        assertEquals(7, decoded.movementBaseId());

        decoded.updateCurrentMovementBase();
        assertEquals(52.0, decoded.locationX(), EPS, "and now it catches up with the platform");
    }

    /**
     * ⚠️⚠️⚠️ <b>A correction is decoded over a state that is already holding a platform</b>, and the
     * id is what travels — the live object cannot. Keeping the one we happened to be holding gives
     * a corrected client a body carried by the boat it <i>used</i> to be standing on, with the id
     * saying otherwise and nothing in between disagreeing loudly enough to notice.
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

        assertEquals(2, live.movementBaseId());
        leaving.x = 500.0;   // the boat it used to be on sails away
        live.resolveMovementBase(id -> id == 1 ? leaving : arriving);
        live.updateCurrentMovementBase();

        assertEquals(100.5, live.locationX(), EPS,
                "carried by the boat it is on, not by the one it left");
    }

    /** A base that cannot be found is dropped, and the body stays where the capture said it was. */
    @Test
    void anUnresolvableBaseIsDroppedWithoutMovingTheBody() {
        MoveState state = at(10.0, 64.0, 5.0);
        state.setMovementBase(new Platform(7, 8.0, 63.0, 5.0));

        MoveState decoded = overTheWire(state);
        decoded.resolveMovementBase(id -> null);

        assertEquals(10.0, decoded.locationX(), EPS);
        assertEquals(MoveState.NO_BASE, decoded.movementBaseId());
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
        boat.yaw = 90f;
        state.setMovementBase(boat);

        state.moveByWorld(0.5f, 0f, 0f);

        assertEquals(0.5, state.locationX(), 1e-6);
        assertEquals(0.0, state.locationZ(), 1e-6);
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

        state.moveByWorld(0.216f, 0f, 0f);   // one tick of walking

        assertEquals(far + 0.216, state.locationX(), 1e-6);
        assertNotEquals(far, state.locationX(), "a float would not have moved at all");
    }

    /** A copy is a copy: the location, the base and the captured transform all come with it. */
    @Test
    void copyingAStateCopiesWhereItIsAndWhatItIsStandingOn() {
        MoveState state = at(10.0, 64.0, 5.0);
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        boat.yaw = 44f;
        state.setMovementBase(boat);

        MoveState copy = state.copy();

        assertEquals(state.locationX(), copy.locationX(), EPS);
        assertEquals(state.locationZ(), copy.locationZ(), EPS);
        assertEquals(7, copy.movementBaseId());
        assertEquals(44f, copy.capturedBaseYaw(), 1e-6f);
        assertTrue(state.matches(copy));
    }

    /**
     * ⭐⭐⭐ <b>All of it actually travels.</b> A correction is the only message where our number for
     * where a body is, is the authority — so a location that stayed in memory would be a correction
     * that told the client to go back to (0, 0, 0).
     */
    @Test
    void theWireCarriesWhereTheBodyIsAndWhatItIsStandingOn() {
        MoveState state = at(10.5, 64.25, -3.75);
        Platform boat = new Platform(7, 8.0, 63.0, 5.0);
        boat.yaw = 44f;
        state.setMovementBase(boat);
        state.angularVelocityDegrees.set(1f, -90f, 0.5f);

        MoveState decoded = overTheWire(state);

        assertEquals(10.5, decoded.locationX(), EPS);
        assertEquals(64.25, decoded.locationY(), EPS);
        assertEquals(-3.75, decoded.locationZ(), EPS);
        assertEquals(7, decoded.movementBaseId());
        assertEquals(8.0, decoded.capturedBaseX(), EPS);
        assertEquals(44f, decoded.capturedBaseYaw(), 1e-6f);
        assertEquals(-90f, decoded.angularVelocityDegrees.y, 1e-6f);
        assertTrue(state.matches(decoded), "and it is the same state on both sides");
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
     * platform the body is, which is what a correction is about.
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
    }
}
