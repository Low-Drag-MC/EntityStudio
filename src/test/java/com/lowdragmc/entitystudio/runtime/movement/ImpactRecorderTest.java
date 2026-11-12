package com.lowdragmc.entitystudio.runtime.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>What counts as an impact, and which way it came from.</b>
 *
 * <p>The geometry is the whole of this class: vanilla reports a position rather than a normal, so
 * the direction an obstruction pushed back is <i>derived</i> from which axes lost travel. Getting
 * that wrong produces an event that fires at the right moment carrying a plausible vector pointing
 * the wrong way, which is not something a game test would notice.
 */
class ImpactRecorderTest {

    private static final float DT = 1f / 20f;

    /** A world that allows exactly what it is told to allow. */
    private static MoveExecutor allowing(Vector3f allowed, boolean horizontal, boolean vertical) {
        return (delta, out) -> {
            out.reset();
            out.moved.set(allowed);
            out.horizontalCollision = horizontal;
            out.verticalCollision = vertical;
        };
    }

    private static MoveState state() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        return state;
    }

    private static MovementImpact sweep(
            ImpactRecorder recorder, MoveExecutor world, MoveState state, boolean grounded, Vector3f asked) {
        MoveExecutor wrapped = recorder.begin(world, state, DT, grounded);
        wrapped.sweep(asked, new MoveExecutor.SweepResult());
        return recorder.hasImpact() ? recorder.impact() : null;
    }

    /** Walking east into a wall: the normal points back west, and the speed lost is what was asked. */
    @Test
    void aWallReportsTheFaceThatStoppedIt() {
        ImpactRecorder recorder = new ImpactRecorder();
        MovementImpact impact = sweep(
                recorder, allowing(new Vector3f(0f, 0f, 0f), true, false), state(), true, new Vector3f(0.2f, 0f, 0f));

        assertTrue(impact != null, "running into a wall is an impact");
        assertEquals(-1f, impact.normal().x, 1e-4f, "the face points back at the body");
        assertEquals(0f, impact.normal().y, 1e-4f);
        assertEquals(0f, impact.normal().z, 1e-4f);
        assertEquals(0.2f / DT, impact.lostSpeed(), 1e-3f, "and all of the speed was taken");
        assertEquals(MovementModes.WALKING, impact.modeId(), "with the mode that was running");
        assertFalse(impact.landing(), "a wall is not a landing");
    }

    /** ⭐ A corner clipping two axes gives the diagonal, which is the true normal of that corner. */
    @Test
    void aCornerGivesTheDiagonal() {
        ImpactRecorder recorder = new ImpactRecorder();
        MovementImpact impact =
                sweep(recorder, allowing(new Vector3f(), true, false), state(), true, new Vector3f(0.2f, 0f, -0.2f));

        assertTrue(impact != null);
        assertEquals(-0.7071f, impact.normal().x, 1e-3f);
        assertEquals(0.7071f, impact.normal().z, 1e-3f);
        assertEquals(1f, impact.normal().length(), 1e-3f, "and it is a unit vector");
    }

    /**
     * ⚠️⚠️⚠️ <b>A body standing on the floor is not hitting anything.</b>
     *
     * <p>Gravity pulls it in and the floor stops it, on every single tick. Without this the event
     * would fire twenty times a second for every body in the world that is not falling, which is
     * not a noisy feature — it is an unusable one.
     */
    @Test
    void standingOnTheGroundIsNotAnImpact() {
        ImpactRecorder recorder = new ImpactRecorder();
        MovementImpact impact =
                sweep(recorder, allowing(new Vector3f(), false, true), state(), true, new Vector3f(0f, -0.08f, 0f));

        assertTrue(impact == null, "the floor a body is already standing on is not news");
    }

    /**
     * ⚠️ And the same body walking into a wall still reports the wall, floor or no floor.
     *
     * <p>⚠️⚠️ The floor stops the downward component <b>too</b> — that is what standing on it means
     * — so this is the case where leaving the vertical axis in would tilt the wall's normal 45°
     * upwards and inflate what the wall cost. An earlier version of this test let the body fall
     * freely through its own tick, so the vertical axis was never clipped and the whole rule was
     * untested.
     */
    @Test
    void aGroundedBodyStillReportsAWall() {
        ImpactRecorder recorder = new ImpactRecorder();
        MovementImpact impact =
                sweep(recorder, allowing(new Vector3f(), true, true), state(), true, new Vector3f(0.2f, -0.08f, 0f));

        assertTrue(impact != null);
        assertEquals(-1f, impact.normal().x, 1e-4f);
        assertEquals(
                0f,
                impact.normal().y,
                1e-4f,
                "and the floor it is standing on does not tilt the wall's normal upwards");
        assertEquals(0.2f / DT, impact.lostSpeed(), 1e-3f, "nor inflate what the wall cost");
    }

    /** The tick a fall ends on is not grounded yet, so it is reported — and flagged as a landing. */
    @Test
    void landingIsReportedAndSaysSo() {
        ImpactRecorder recorder = new ImpactRecorder();
        MovementImpact impact = sweep(
                recorder,
                allowing(new Vector3f(0f, -0.1f, 0f), false, true),
                state(),
                false,
                new Vector3f(0f, -1.2f, 0f));

        assertTrue(impact != null, "hitting the ground after a fall is an impact");
        assertTrue(impact.landing());
        assertEquals(1f, impact.normal().y, 1e-4f, "the ground pushes up");
        assertEquals(1.1f / DT, impact.lostSpeed(), 1e-2f);
    }

    /** Brushing something costs almost nothing, and almost nothing is not worth an event. */
    @Test
    void aBrushIsBelowTheThreshold() {
        ImpactRecorder recorder = new ImpactRecorder();
        float brush = ImpactRecorder.MIN_LOST_SPEED * DT * 0.5f;
        MovementImpact impact = sweep(
                recorder,
                allowing(new Vector3f(0.2f - brush, 0f, 0f), true, false),
                state(),
                true,
                new Vector3f(0.2f, 0f, 0f));

        assertTrue(impact == null, "a hair of travel lost to a corner is not a collision");
    }

    /** A sweep the world allowed in full is not an impact even when something flagged a touch. */
    @Test
    void aFlagWithNothingTakenIsNotAnImpact() {
        ImpactRecorder recorder = new ImpactRecorder();
        MovementImpact impact = sweep(
                recorder, allowing(new Vector3f(0.2f, 0f, 0f), true, false), state(), true, new Vector3f(0.2f, 0f, 0f));

        assertTrue(impact == null, "vanilla flags a touch that cost nothing; an author wants the cost");
    }

    /**
     * ⭐ A tick can sweep more than once — a mode change hands the rest of the tick to another mode
     * — and what an author wants to hear about is the <b>worst</b> of them, not the last.
     */
    @Test
    void theWorstBumpOfTheTickIsTheOneReported() {
        ImpactRecorder recorder = new ImpactRecorder();
        MoveExecutor.SweepResult out = new MoveExecutor.SweepResult();
        // one world that refuses everything, armed once: the two sweeps differ in what they ASK
        MoveExecutor wrapped = recorder.begin(allowing(new Vector3f(), true, false), state(), DT, true);

        wrapped.sweep(new Vector3f(0.4f, 0f, 0f), out); // ran into a wall
        wrapped.sweep(new Vector3f(0.05f, 0f, 0f), out); // and then leaned on it

        assertTrue(recorder.hasImpact());
        assertEquals(
                0.4f / DT,
                recorder.impact().lostSpeed(),
                1e-3f,
                "the lesser bump does not overwrite the one that mattered");
    }

    /**
     * ⭐ A body standing on the +x wall (doc 43): its floor is along its up, so what the wall it stands
     * on stops is the along-up part — not news, as a floor is not — and what stops it across its up
     * is reported with the normal as the world sees it.
     */
    @Test
    void aBodyOnAWallMeasuresItsFloorAlongItsUp() {
        Vector3f up = new Vector3f(1f, 0f, 0f);
        ImpactRecorder recorder = new ImpactRecorder();
        // pressed into its floor (along -x) and walking along +z into something: both stopped
        MoveExecutor stopped = recorder.begin(allowing(new Vector3f(), true, true), state(), DT, true);
        stopped.sweep(new Vector3f(-0.08f, 0f, 0.2f), up, new MoveExecutor.SweepResult());

        assertTrue(recorder.hasImpact());
        MovementImpact impact = recorder.impact();
        assertEquals(-1f, impact.normal().z, 1e-4f, "the face that stopped it points back along -z");
        assertEquals(0f, impact.normal().x, 1e-4f, "and its floor does not tilt it off the wall");
        assertEquals(0.2f / DT, impact.lostSpeed(), 1e-3f, "nor count toward what it cost");
        assertEquals(0.2f, impact.attempted().z, 1e-6f, "what was asked, in the world");

        // and standing on it, only pressed in, is nothing
        recorder.begin(allowing(new Vector3f(), false, true), state(), DT, true)
                .sweep(new Vector3f(-0.08f, 0f, 0f), up, new MoveExecutor.SweepResult());
        assertFalse(recorder.hasImpact(), "the wall it stands on is not news");
    }

    /** Re-arming forgets the last tick, or a body would go on reporting a wall it has left. */
    @Test
    void beginForgetsTheTickBefore() {
        ImpactRecorder recorder = new ImpactRecorder();
        MoveState state = state();
        sweep(recorder, allowing(new Vector3f(), true, false), state, true, new Vector3f(0.4f, 0f, 0f));
        assertTrue(recorder.hasImpact());

        recorder.begin(allowing(new Vector3f(0.4f, 0f, 0f), false, false), state, DT, true)
                .sweep(new Vector3f(0.4f, 0f, 0f), new MoveExecutor.SweepResult());
        assertFalse(recorder.hasImpact(), "a clear tick reports nothing");
    }
}
