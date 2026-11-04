package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.curve.RichCurveInterpMode;
import com.lowdragmc.entitystudio.core.curve.VectorCurve;
import com.lowdragmc.entitystudio.core.movement.EntityLocator;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementMixer;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unreal's four remaining shipped layered moves, with no world — {@link MoveToMove},
 * {@link MoveToDynamicMove}, {@link RadialImpulseMove} and {@link LaunchMove}
 * ({@code BasicLayeredMoves.cpp}, {@code LaunchMove.cpp}).
 *
 * <p>The move-to cases walk the body along what the move proposes, tick by tick, because the move
 * reads where the body is: a per-tick assertion on the velocity alone is green for a move that aims at
 * the wrong point and never arrives.
 */
class UeBasicLayeredMovesTest {

    private static final float DT = 0.05f;

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    /** One tick of {@code group}: the mix mode it proposed with, or null when nothing contributed. */
    private MoveMixMode generate(LayeredMoveGroup group) {
        input.dt = DT;
        out.reset();
        return group.generate(state, input, env, settings, new MovementMixer(), out) ? out.mixMode : null;
    }

    /** One tick, and the body goes where it was sent — the part a sweep would do. */
    private MoveMixMode step(LayeredMoveGroup group) {
        MoveMixMode mode = generate(group);
        if (mode != null) {
            state.moveByWorld(out.velocity.x * DT, out.velocity.y * DT, out.velocity.z * DT);
        }
        return mode;
    }

    private static LayeredMoveGroup groupOf(LayeredMove move) {
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        return group;
    }

    private static <T extends LayeredMove> T roundTrip(T move) {
        ESStateBytes bytes = new ESStateBytes(64);
        move.write(bytes);
        @SuppressWarnings("unchecked")
        T back = (T) move.type().create();
        back.read(ESStateBytes.reading(bytes.toByteArray()));
        return back;
    }

    // ---- MoveTo ----

    /**
     * ⭐⭐⭐ <b>It arrives, on its last tick, having kept an even pace.</b> Unreal's aims at the start
     * of each step and so ends a step short — see {@link MoveToMove}'s class note; this is the test
     * that goes red if that line is "restored".
     */
    @Test
    void aMoveToArrivesAtItsTargetOnItsLastTick() {
        state.setLocationWorld(0, 64, 0);
        LayeredMoveGroup group = groupOf(MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(4, 65, -2), 1f));

        for (int tick = 0; tick < 10; tick++) {
            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, step(group), "tick " + tick);
        }
        assertEquals(2.0, state.locationX(), 1e-5, "half the time, half the way");
        for (int tick = 10; tick < 20; tick++) {
            step(group);
        }
        assertEquals(4.0, state.locationX(), 1e-5);
        assertEquals(65.0, state.locationY(), 1e-5);
        assertEquals(-2.0, state.locationZ(), 1e-5);
        assertNull(generate(group), "and then it is over");
    }

    /** A move whose length is not a whole number of ticks stops at the target rather than past it. */
    @Test
    void aMoveToOfAnOddLengthStopsAtTheTarget() {
        state.setLocationWorld(0, 64, 0);
        LayeredMoveGroup group = groupOf(MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(3, 64, 0), 0.12f));
        for (int tick = 0; tick < 10 && step(group) != null; tick++) {
            assertTrue(state.locationX() <= 3.0 + 1e-6, "never past it: " + state.locationX());
        }
        assertEquals(3.0, state.locationX(), 1e-5);
    }

    /** Knocked off the line, the body is brought straight back to where the line says it should be. */
    @Test
    void aMoveToBringsABodyBackToTheLine() {
        state.setLocationWorld(0, 64, 0);
        LayeredMoveGroup group = groupOf(MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(2, 64, 0), 1f));
        for (int tick = 0; tick < 5; tick++) {
            step(group);
        }
        state.setLocationWorld(state.locationX(), 64, 1.5);   // shoved sideways
        step(group);
        assertEquals(0.0, state.locationZ(), 1e-5, "back on the line in one tick");
        assertEquals(0.6, state.locationX(), 1e-5, "and where the line has got to");
    }

    /**
     * ⭐ <b>Capped at the line's own pace</b>, a body held back does not rush to catch up — Unreal's
     * {@code bRestrictSpeedToExpected}. Uncapped, the same body closes the whole gap in a tick.
     */
    @Test
    void aRestrictedMoveToDoesNotRushToCatchUp() {
        float pace = 2f;   // two blocks over a second
        for (boolean restricted : new boolean[]{false, true}) {
            state.setLocationWorld(0, 64, 0);
            MoveToMove move = MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(2, 64, 0), 1f);
            move.restrictSpeedToExpected = restricted;
            LayeredMoveGroup group = groupOf(move);
            for (int tick = 0; tick < 10; tick++) {
                generate(group);   // held in place: proposes, never moves
            }
            generate(group);
            float speed = out.velocity.length();
            if (restricted) {
                assertEquals(pace, speed, (float) MoveToMove.ERROR_ALLOWANCE + 1e-4f, "the line's pace");
            } else {
                assertTrue(speed > 5f * pace, "the whole gap at once: " + speed);
            }
        }
    }

    /** The pace along the line is the time-mapping curve's: held at the start, the body stays put. */
    @Test
    void aTimeMappingCurveSetsThePace() {
        state.setLocationWorld(0, 64, 0);
        MoveToMove move = MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(2, 64, 0), 1f);
        move.timeMapping = JumpMovesTest.linear(new float[]{0f, 0.5f, 1f}, new float[]{0f, 0f, 1f});
        LayeredMoveGroup group = groupOf(move);
        for (int tick = 0; tick < 10; tick++) {
            step(group);
        }
        assertEquals(0.0, state.locationX(), 1e-5, "the first half is held");
        for (int tick = 10; tick < 20; tick++) {
            step(group);
        }
        assertEquals(2.0, state.locationX(), 1e-5);
    }

    /**
     * ⭐ <b>The path offset is in the line's own frame</b> — +Z along it, +X to its left, +Y up. A line
     * heading west has its left to the south.
     */
    @Test
    void aPathOffsetBendsTheLineInItsOwnFrame() {
        state.setLocationWorld(0, 64, 0);
        MoveToMove move = MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(-4, 64, 0), 1f);
        // a bump to the left and up, most at the middle, none at the ends
        move.pathOffset = vector(new float[]{0f, 0.5f, 1f}, new float[]{0f, 1f, 0f}, new float[]{0f, 2f, 0f},
                new float[]{0f, 0f, 0f});
        LayeredMoveGroup group = groupOf(move);
        for (int tick = 0; tick < 10; tick++) {
            step(group);
        }
        assertEquals(-2.0, state.locationX(), 1e-4, "halfway along");
        assertEquals(66.0, state.locationY(), 1e-4, "two up");
        assertEquals(1.0, state.locationZ(), 1e-4, "one to the left of heading west is south");
        for (int tick = 10; tick < 20; tick++) {
            step(group);
        }
        assertEquals(-4.0, state.locationX(), 1e-4);
        assertEquals(0.0, state.locationZ(), 1e-4, "and back on the line at the end");
    }

    /** Proposed in the body's frame (doc 43): a body whose up is +X is asked for its "up" when sent up the world's x. */
    @Test
    void aMoveToIsProposedInTheBodysFrame() {
        env.up.set(1f, 0f, 0f);
        state.setLocationWorld(0, 64, 0);
        groupOf(MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(1, 64, 0), 1f)).generate(
                state, withDt(), env, settings, new MovementMixer(), out);
        assertEquals(1f, out.velocity.y, 1e-5f, "along its up");
        assertEquals(0f, out.velocity.x, 1e-5f);
    }

    private MoveInput withDt() {
        input.dt = DT;
        out.reset();
        return input;
    }

    /** Everything it carries survives a trip, progress included — a correction restores it mid-move. */
    @Test
    void aMoveToRoundTrips() {
        MoveToMove move = MoveToMove.between(new Vector3d(1.25, 64, -3), new Vector3d(9, 70.5, 2), 1.5f);
        move.restrictSpeedToExpected = true;
        move.elapsed = 0.35f;
        move.timeMapping = JumpMovesTest.linear(new float[]{0f, 1f}, new float[]{0f, 1f});
        move.pathOffset = vector(new float[]{0f, 1f}, new float[]{1f, 4f}, new float[]{2f, 5f}, new float[]{3f, 6f});
        for (RichCurve component : new RichCurve[]{move.pathOffset.x, move.pathOffset.y, move.pathOffset.z}) {
            component.setKeyInterpMode(component.key(0), RichCurveInterpMode.CONSTANT);
        }

        MoveToMove back = roundTrip(move);
        assertEquals(new Vector3d(1.25, 64, -3), back.start);
        assertEquals(new Vector3d(9, 70.5, 2), back.target);
        assertTrue(back.restrictSpeedToExpected);
        assertEquals(0.35f, back.elapsed, 1e-6f);
        assertEquals(1.5f, back.duration, 1e-6f);
        assertEquals(move.timeMapping, back.timeMapping);
        assertEquals(move.pathOffset, back.pathOffset, "constant keys and all");
        assertEquals(new Vector3f(1f, 2f, 3f), MoveCurves.across(back.pathOffset, 0.9f, new Vector3f()),
                "held until the last key");
    }

    /** A copy is its own: a replay advancing one must not move the other's target. */
    @Test
    void aMoveToCopyIsItsOwn() {
        MoveToMove move = MoveToMove.between(new Vector3d(4, 5, 6), new Vector3d(1, 2, 3), 1f);
        move.restrictSpeedToExpected = true;
        MoveToMove copy = assertInstanceOf(MoveToMove.class, move.copy());
        assertEquals(move.start, copy.start);
        assertEquals(move.target, copy.target);
        assertTrue(copy.restrictSpeedToExpected);
        copy.target.set(9, 9, 9);
        assertEquals(new Vector3d(1, 2, 3), move.target);
    }

    // ---- MoveToDynamic ----

    /** ⭐ It follows the entity it was given, re-reading where it is every tick. */
    @Test
    void aMoveToDynamicFollowsItsEntity() {
        Vector3d where = new Vector3d(4, 64, 0);
        env.entities = (id, dest) -> {
            if (id != 7) {
                return false;
            }
            dest.set(where);
            return true;
        };
        state.setLocationWorld(0, 64, 0);
        MoveToDynamicMove move = new MoveToDynamicMove();
        move.start.set(0, 64, 0);
        move.duration = 1f;
        move.locationEntity = 7;
        LayeredMoveGroup group = groupOf(move);
        for (int tick = 0; tick < 10; tick++) {
            step(group);
        }
        where.set(4, 64, 4);   // it moved
        for (int tick = 10; tick < 20; tick++) {
            step(group);
        }
        assertEquals(4.0, state.locationX(), 1e-5);
        assertEquals(4.0, state.locationZ(), 1e-5, "and the body ended where it went");
    }

    /** One it cannot find leaves the target where it last was — Unreal's null actor. */
    @Test
    void aMoveToDynamicWhoseEntityIsGoneKeepsItsTarget() {
        env.entities = (id, dest) -> false;
        MoveToDynamicMove move = new MoveToDynamicMove();
        move.target.set(3, 64, 0);
        move.locationEntity = 99;
        state.setLocationWorld(0, 64, 0);
        groupOf(move).generate(state, withDt(), env, settings, new MovementMixer(), out);
        assertEquals(new Vector3d(3, 64, 0), move.target);
    }

    @Test
    void aMoveToDynamicRoundTrips() {
        MoveToDynamicMove move = new MoveToDynamicMove();
        move.locationEntity = 1234;
        move.target.set(5, 6, 7);
        MoveToDynamicMove back = roundTrip(move);
        assertEquals(1234, back.locationEntity);
        assertEquals(new Vector3d(5, 6, 7), back.target);
        assertEquals(1234, ((MoveToDynamicMove) move.copy()).locationEntity);
    }

    // ---- RadialImpulse ----

    /** ⭐ Inside the radius, pushed straight away from the centre at its magnitude. */
    @Test
    void aRadialImpulsePushesAwayFromItsCentre() {
        state.setLocationWorld(10, 64, 10);
        LayeredMoveGroup group = groupOf(RadialImpulseMove.pushFrom(8, 64, 10, 3f, 6f));
        assertEquals(MoveMixMode.ADDITIVE_VELOCITY, generate(group));
        assertEquals(6f, out.velocity.x, 1e-5f);
        assertEquals(0f, out.velocity.y, 1e-5f);
        assertEquals(0f, out.velocity.z, 1e-5f);
        assertNull(generate(group), "one tick, by default");
    }

    /**
     * ⚠️ Outside it the move contributes <b>nothing</b> — not a stop, which the mixer would weigh
     * against whatever else is moving the body.
     */
    @Test
    void aRadialImpulseOutsideItsRadiusContributesNothing() {
        state.setLocationWorld(10, 64, 10);
        assertNull(generate(groupOf(RadialImpulseMove.pushFrom(6, 64, 10, 3f, 6f))));
    }

    /** Off, it pulls toward the centre instead. */
    @Test
    void aRadialImpulseCanPull() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(8, 64, 10, 3f, 6f);
        move.push = false;
        generate(groupOf(move));
        assertEquals(-6f, out.velocity.x, 1e-5f);
    }

    /** The falloff is read at {@code distance / radius} and takes off {@code 1 − value}. */
    @Test
    void aRadialImpulseFallsOffWithDistance() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 64, 10, 4f, 8f);   // a quarter of the way out
        move.distanceFalloff = JumpMovesTest.linear(new float[]{0f, 1f}, new float[]{1f, 0f});
        generate(groupOf(move));
        assertEquals(6f, out.velocity.x, 1e-4f, "three quarters of the strength a quarter of the way out");
    }

    /** Curves of no keys are no curves: full strength, at every distance and all the way through. */
    @Test
    void aRadialImpulseWithEmptyCurvesIsAtFullStrength() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 64, 10, 4f, 8f);
        move.duration = 1f;
        move.distanceFalloff = new RichCurve();
        move.magnitudeOverTime = new RichCurve();
        LayeredMoveGroup group = groupOf(move);
        for (int tick = 0; tick < 5; tick++) {
            generate(group);
            assertEquals(8f, out.velocity.x, 1e-5f, "tick " + tick);
        }
    }

    /** The time curve is read at {@code elapsed / duration}, for a push that lasts. */
    @Test
    void aRadialImpulseFadesOverItsDuration() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 64, 10, 4f, 8f);
        move.duration = 1f;
        move.magnitudeOverTime = JumpMovesTest.linear(new float[]{0f, 1f}, new float[]{1f, 0f});
        LayeredMoveGroup group = groupOf(move);
        for (int tick = 0; tick < 10; tick++) {
            generate(group);
        }
        generate(group);
        assertEquals(4f, out.velocity.x, 1e-4f, "half the strength half way through");
    }

    /**
     * ⚠️ Two curves that between them take off more than all of it leave nothing — never a pull. What
     * is left is clamped to {@code [0, 1]}, as Unreal's is.
     */
    @Test
    void aRadialImpulseNeverTurnsIntoItsOpposite() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 64, 10, 4f, 8f);
        move.duration = 1f;
        RichCurve weak = JumpMovesTest.linear(new float[]{0f, 1f}, new float[]{0.25f, 0.25f});
        move.distanceFalloff = weak;
        move.magnitudeOverTime = weak;
        generate(groupOf(move));
        assertEquals(0f, out.velocity.x, 1e-6f);
    }

    /** The body's up is its own (doc 43): on a wall, "nothing vertical" is nothing out from the wall. */
    @Test
    void aRadialImpulseKeepsATurnedBodyToItsOwnGround() {
        env.up.set(1f, 0f, 0f);
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 64, 10, 4f, 8f);
        move.noVerticalVelocity = true;
        generate(groupOf(move));
        assertEquals(0f, out.velocity.length(), 1e-5f, "a push straight out of its own ground is nothing");
    }

    /** Nothing along the body's up — a push that keeps feet on the ground. */
    @Test
    void aRadialImpulseCanKeepToTheGround() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 63, 10, 4f, 8f);
        move.noVerticalVelocity = true;
        generate(groupOf(move));
        assertEquals(0f, out.velocity.y, 1e-6f);
        assertTrue(out.velocity.x > 5f, "the rest of it stays: " + out.velocity.x);
    }

    /** A fixed direction ignores where the centre is. */
    @Test
    void aRadialImpulseCanPushOneWay() {
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(9, 64, 10, 4f, 5f);
        move.useFixedWorldDirection = true;
        move.fixedWorldYaw = 90f;   // west
        generate(groupOf(move));
        assertEquals(-5f, out.velocity.x, 1e-5f);
        assertEquals(0f, out.velocity.z, 1e-5f);
    }

    /** Its centre can be an entity, re-read every tick. */
    @Test
    void aRadialImpulseCanCentreOnAnEntity() {
        env.entities = (id, dest) -> {
            dest.set(10, 64, 12);
            return id == 3;
        };
        state.setLocationWorld(10, 64, 10);
        RadialImpulseMove move = RadialImpulseMove.pushFrom(100, 64, 100, 4f, 5f);
        move.locationEntity = 3;
        generate(groupOf(move));
        assertEquals(-5f, out.velocity.z, 1e-5f, "pushed away from the entity, not the far-off location");
    }

    @Test
    void aRadialImpulseRoundTrips() {
        RadialImpulseMove move = RadialImpulseMove.pushFrom(1.5, 2, -3, 7f, 9f);
        move.locationEntity = 42;
        move.push = false;
        move.noVerticalVelocity = true;
        move.useFixedWorldDirection = true;
        move.fixedWorldYaw = 33f;
        move.fixedWorldPitch = -12f;
        move.distanceFalloff = JumpMovesTest.linear(new float[]{0f, 1f}, new float[]{1f, 0f});
        RadialImpulseMove back = roundTrip(move);
        assertEquals(new Vector3d(1.5, 2, -3), back.location);
        assertEquals(42, back.locationEntity);
        assertEquals(7f, back.radius, 0f);
        assertEquals(9f, back.magnitude, 0f);
        assertTrue(!back.push && back.noVerticalVelocity && back.useFixedWorldDirection);
        assertEquals(33f, back.fixedWorldYaw, 0f);
        assertEquals(-12f, back.fixedWorldPitch, 0f);
        assertNotNull(back.distanceFalloff);
        assertNull(back.magnitudeOverTime);
    }

    // ---- Launch ----

    /** ⭐ The velocity, overriding, after asking for its mode — for one tick. */
    @Test
    void aLaunchSetsTheVelocityAndAsksForItsMode() {
        LayeredMoveGroup group = groupOf(LaunchMove.of(1f, 9f, -2f, MovementModes.FALLING));
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group));
        assertEquals(new Vector3f(1f, 9f, -2f), out.velocity);
        assertEquals(MovementModes.FALLING, out.requestedMode);
        assertNull(generate(group), "one tick");

        generate(groupOf(LaunchMove.of(0f, 5f, 0f, "")));
        assertNull(out.requestedMode, "a blank mode asks for none");
    }

    /** Proposed in the body's frame: a body standing on a +X wall launched along +X is launched up. */
    @Test
    void aLaunchIsProposedInTheBodysFrame() {
        env.up.set(1f, 0f, 0f);
        generate(groupOf(LaunchMove.of(9f, 0f, 0f, "")));
        assertEquals(9f, out.velocity.y, 1e-5f);
        assertEquals(0f, out.velocity.x, 1e-5f);
    }

    @Test
    void aLaunchRoundTrips() {
        LaunchMove back = roundTrip(LaunchMove.of(1f, 2f, 3f, MovementModes.FLYING));
        assertEquals(new Vector3f(1f, 2f, 3f), back.launchVelocity);
        assertEquals(MovementModes.FLYING, back.forceMovementMode);
        assertEquals("", roundTrip(LaunchMove.of(0f, 0f, 0f, "")).forceMovementMode);
    }

    // ---- the curves ----

    /** A vector curve is read across its own keys, and holds its ends beyond them. */
    @Test
    void aVectorCurveIsReadAcrossItsKeys() {
        VectorCurve curve = vector(new float[]{2f, 4f}, new float[]{0f, 2f}, new float[]{0f, 4f}, new float[]{0f, 6f});
        assertEquals(new Vector3f(1f, 2f, 3f), MoveCurves.across(curve, 0.5f, new Vector3f()));
        assertEquals(new Vector3f(2f, 4f, 6f), MoveCurves.across(curve, 3f, new Vector3f()));
        assertEquals(new Vector3f(0f, 0f, 0f), MoveCurves.across(curve, -1f, new Vector3f()));
    }

    /**
     * ⚠️ Across all three components' keys, a component with none counting as (0, 0) — Unreal's {@code UCurveBase::GetTimeRange}:
     * keys from 2 to 4 on one component and none on the others read halfway at 2, not 3.
     */
    @Test
    void aVectorCurveSpansAllItsComponents() {
        VectorCurve curve = new VectorCurve();
        curve.x.addKey(2f, 0f);
        curve.x.addKey(4f, 2f);
        assertEquals(new RichCurve.Range(0f, 4f), curve.timeRange());
        assertEquals(0f, MoveCurves.across(curve, 0.5f, new Vector3f()).x, 1e-6f);
    }

    /**
     * One more key than a curve may have is refused — off a wire, where the count is a number a
     * sender chose — before anything is allocated for it.
     */
    @Test
    void aCurveRefusesAnImpossibleSize() {
        ESStateBytes bytes = new ESStateBytes(16);
        bytes.varInt(RichCurveCodec.MAX_KEYS + 1);
        assertNull(RichCurveCodec.read(ESStateBytes.reading(bytes.toByteArray())));
        assertNull(VectorCurve.read(ESStateBytes.reading(bytes.toByteArray())));
    }

    /**
     * Three components each with a time range of one key, together too wide for theirs to be a number: refused, as a component
     * of NaN is — and a move whose path offset is refused keeps the curve after it.
     */
    @Test
    void aVectorCurveTooWideOrOfNoNumbersIsRefused() {
        VectorCurve wide = new VectorCurve();
        wide.x.addKey(-3e38f, 0f);
        wide.y.addKey(3e38f, 0f);
        ESStateBytes bytes = new ESStateBytes(64);
        wide.write(bytes);
        assertNull(VectorCurve.read(ESStateBytes.reading(bytes.toByteArray())));

        state.setLocationWorld(0, 64, 0);
        MoveToMove move = MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(2, 64, 0), 1f);
        move.pathOffset = new VectorCurve();
        move.pathOffset.x.addKey(0f, Float.NaN);
        move.timeMapping = JumpMovesTest.linear(new float[]{0f, 1f}, new float[]{0f, 1f});
        MoveToMove back = roundTrip(move);
        assertNull(back.pathOffset);
        assertEquals(move.timeMapping, back.timeMapping);
    }

    /** ⚠️ A move reads a curve as drawn — past one and below zero. */
    @Test
    void aMoveReadsACurveUnclamped() {
        RichCurve curve = JumpMovesTest.linear(new float[]{0f, 1f, 2f}, new float[]{0f, 3f, -1f});
        assertEquals(3f, MoveCurves.across(curve, 0.5f), 1e-6f);
        assertEquals(-1f, curve.eval(2f), 1e-6f);
    }

    /** A curve of no keys is no curve: the move goes as it would with none, and sends none. */
    @Test
    void anEmptyCurveIsNoCurve() {
        state.setLocationWorld(0, 64, 0);
        MoveToMove move = MoveToMove.between(new Vector3d(0, 64, 0), new Vector3d(2, 64, 0), 1f);
        move.timeMapping = new RichCurve();
        move.pathOffset = new VectorCurve();
        LayeredMoveGroup group = groupOf(move);
        for (int tick = 0; tick < 10; tick++) {
            step(group);
        }
        assertEquals(1.0, state.locationX(), 1e-5, "even pace, straight line");
        MoveToMove back = roundTrip(move);
        assertNull(back.timeMapping);
        assertNull(back.pathOffset);
    }

    private static VectorCurve vector(float[] times, float[] xs, float[] ys, float[] zs) {
        VectorCurve curve = new VectorCurve();
        curve.x.set(JumpMovesTest.linear(times, xs));
        curve.y.set(JumpMovesTest.linear(times, ys));
        curve.z.set(JumpMovesTest.linear(times, zs));
        return curve;
    }

    /** The locator's "nobody" is an id no entity has. */
    @Test
    void nobodyIsNotAnEntity() {
        assertTrue(EntityLocator.NONE < 0);
    }
}
