package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A prediction is the real simulation on a copy</b> — not a second one somebody keeps in step.
 *
 * <p>⭐ The central test is {@link #aPredictionIsWhatActuallyHappens}: step a state for real against
 * an executor that reports the whole step, step a <i>copy</i> through the predictor, and demand the
 * same numbers. A predictor that had reimplemented anything would drift, and the drift would grow
 * with the number of steps — which is why it is asserted at every sample and not only at the end.
 */
class MovePredictorTest {

    private static final float DT = 1f / 20f;

    /** The same table a character mover builds, so the modes under test are the shipped ones. */
    private static ModeTable modes() {
        ModeTable table = new ModeTable();
        table.put(new WalkingMode());
        table.put(new FallingMode());
        table.starting(MovementModes.FALLING);
        return table;
    }

    private static MoveState falling() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        state.velocity.set(2f, 0f, 0f);
        return state;
    }

    /** What the real run uses when nothing is in the way — every step taken in full. */
    private static MoveExecutor open(Vector3f total) {
        return (delta, out) -> {
            out.reset();
            out.moved.set(delta);
            total.add(delta);
        };
    }

    /**
     * ⭐⭐⭐ <b>What the predictor says is what the simulation does.</b>
     *
     * <p>Not "close to": the same function, on the same numbers, so the same floats.
     */
    @Test
    void aPredictionIsWhatActuallyHappens() {
        MoveState real = falling();
        MoveInput input = new MoveInput();
        input.dt = DT;
        MoveEnv env = new MoveEnv();
        SharedSettings settings = SharedSettings.defaults();
        ModeTable table = modes();

        MoveTrajectory predicted = new MoveTrajectory(8);
        MovePredictor.predict(falling(), input, env, settings, modes(), DT, 8, new MovePredictor.Scratch(), predicted);
        assertEquals(8, predicted.count());

        Vector3f travelled = new Vector3f();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        for (int i = 0; i < 8; i++) {
            MoveSolver.step(real, input, env, settings, table, open(travelled), scratch);
            assertEquals(travelled.x, predicted.offsetAt(i).x, 1e-5f, "x at sample " + i);
            assertEquals(travelled.y, predicted.offsetAt(i).y, 1e-5f, "y at sample " + i);
            assertEquals(real.velocity.y, predicted.velocityAt(i).y, 1e-5f, "velocity at " + i);
            assertEquals(real.modeId, predicted.modeAt(i), "mode at sample " + i);
        }
    }

    /**
     * ⚠️⚠️⚠️ <b>The body being asked about is not moved.</b>
     *
     * <p>The predictor runs the real solver, and the real solver mutates the state it is given —
     * so the one thing standing between "predict where I am going" and "teleport me there" is the
     * copy. A failure here is not a wrong number, it is a body that moves because something asked
     * it a question.
     */
    @Test
    void predictingDoesNotMoveTheBody() {
        MoveState state = falling();
        MoveState before = new MoveState();
        before.copyFrom(state);

        MovePredictor.predict(
                state,
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                DT,
                8,
                new MovePredictor.Scratch(),
                new MoveTrajectory(8));

        assertTrue(state.matches(before), "the state asked about is exactly as it was");
    }

    /** And asking twice with the same scratch gives the same answer — nothing accumulates in it. */
    @Test
    void theScratchIsNotCarriedBetweenCalls() {
        MovePredictor.Scratch scratch = new MovePredictor.Scratch();
        MoveTrajectory first = new MoveTrajectory(4);
        MoveTrajectory second = new MoveTrajectory(4);

        MovePredictor.predict(
                falling(), new MoveInput(), new MoveEnv(), SharedSettings.defaults(), modes(), DT, 4, scratch, first);
        MovePredictor.predict(
                falling(), new MoveInput(), new MoveEnv(), SharedSettings.defaults(), modes(), DT, 4, scratch, second);

        for (int i = 0; i < 4; i++) {
            assertEquals(first.offsetAt(i).y, second.offsetAt(i).y, 1e-6f, "sample " + i);
        }
    }

    /**
     * ⭐ <b>The modifiers running now are part of the answer.</b>
     *
     * <p>A body under a slow is heading somewhere slower. Predicting it at the author's speed would
     * be a trajectory for a body that is not this one — and would be the natural mistake, because
     * the authored settings are the ones in hand.
     */
    @Test
    void aPredictionRunsUnderThisBodysModifiers() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        input.intent.set(0f, 0f, 1f);
        MoveEnv env = new MoveEnv();
        SharedSettings settings = SharedSettings.defaults();

        MoveState free = new MoveState();
        free.modeId = MovementModes.WALKING;
        MoveTrajectory freeWay = new MoveTrajectory(8);
        MovePredictor.predict(free, input, env, settings, modes(), DT, 8, new MovePredictor.Scratch(), freeWay);

        MoveState slowed = new MoveState();
        slowed.modeId = MovementModes.WALKING;
        slowed.modifiers.queue(ScaledSpeedModifier.of(0.25f, -1f).tagged(GameplayTag.of("mud")));
        slowed.modifiers.flush(DT, () -> slowed);
        MoveTrajectory slowWay = new MoveTrajectory(8);
        MovePredictor.predict(slowed, input, env, settings, modes(), DT, 8, new MovePredictor.Scratch(), slowWay);

        assertTrue(
                slowWay.offsetAt(7).z < freeWay.offsetAt(7).z * 0.5f,
                "the slowed body is predicted to get less far: " + slowWay.offsetAt(7).z + " against "
                        + freeWay.offsetAt(7).z);
    }

    /**
     * Asking for more samples than the trajectory holds fills it and stops, rather than throwing.
     *
     * <p>⚠️ And what it holds is the <b>first</b> steps, not the last ones or a mixture. A version
     * that kept writing over its final slot reported the same count with the fiftieth step in third
     * place — right length, wrong path, and nothing that only counted would notice.
     */
    @Test
    void aFullTrajectoryKeepsTheStepsItHadRoomFor() {
        MoveTrajectory small = new MoveTrajectory(3);
        MovePredictor.predict(
                falling(),
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                DT,
                50,
                new MovePredictor.Scratch(),
                small);
        assertEquals(3, small.count());

        MoveTrajectory roomy = new MoveTrajectory(8);
        MovePredictor.predict(
                falling(),
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                DT,
                8,
                new MovePredictor.Scratch(),
                roomy);
        for (int i = 0; i < 3; i++) {
            assertEquals(roomy.offsetAt(i).y, small.offsetAt(i).y, 1e-6f, "sample " + i);
            assertEquals(roomy.timeAt(i), small.timeAt(i), 1e-6f, "time at " + i);
        }
    }

    /** A step of nothing, or no samples, is an empty answer rather than an exception. */
    @Test
    void nothingToPredictIsEmpty() {
        MoveTrajectory out = new MoveTrajectory(4);
        MovePredictor.predict(
                falling(),
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                0f,
                4,
                new MovePredictor.Scratch(),
                out);
        assertEquals(0, out.count());

        MovePredictor.predict(
                falling(),
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                DT,
                0,
                new MovePredictor.Scratch(),
                out);
        assertEquals(0, out.count());
    }

    // ---- reading a trajectory ----

    @Test
    void aTimeBetweenSamplesIsInterpolated() {
        MoveTrajectory out = new MoveTrajectory(8);
        MovePredictor.predict(
                falling(),
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                DT,
                8,
                new MovePredictor.Scratch(),
                out);

        Vector3f mid = out.offsetAt(DT * 1.5f, new Vector3f());
        assertTrue(mid.x > out.offsetAt(0).x && mid.x < out.offsetAt(1).x, "half way between the first two samples");
    }

    /**
     * ⚠️ Clamped at both ends, never extrapolated. A caller that asked for a tenth of a second and
     * read a second would get a confidently wrong number instead of the nearest one it paid for.
     */
    @Test
    void pastTheEndIsTheLastSampleRatherThanAGuess() {
        MoveTrajectory out = new MoveTrajectory(4);
        MovePredictor.predict(
                falling(),
                new MoveInput(),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes(),
                DT,
                4,
                new MovePredictor.Scratch(),
                out);

        Vector3f far = out.offsetAt(100f, new Vector3f());
        assertEquals(out.offsetAt(3).x, far.x, 1e-6f);
        assertEquals(out.offsetAt(3).y, far.y, 1e-6f);

        Vector3f before = out.offsetAt(-5f, new Vector3f());
        assertEquals(out.offsetAt(0).x, before.x, 1e-6f);
        assertNotEquals(0f, out.offsetAt(0).x, "and the first sample is a step, not the origin");
    }

    /** An unfilled trajectory answers zero rather than reading a sample nobody wrote. */
    @Test
    void anEmptyTrajectoryReadsZero() {
        assertEquals(new Vector3f(), new MoveTrajectory(4).offsetAt(1f, new Vector3f()));
    }

    /**
     * ⚠️ A platform carries a body by so much per <b>tick</b>, and a prediction stepped at another
     * length is carried by as much of that as each step lasts. Every step used to take a whole tick's
     * worth, so a rider predicted in steps of two ticks was placed half as far along the deck as it
     * would be — and in steps of half a tick, twice.
     */
    @Test
    void aStepOfAnotherLengthIsCarriedByAsMuchAsItLasts() {
        MoveState rider = new MoveState();
        rider.modeId = MovementModes.FALLING;
        MoveInput input = new MoveInput();
        input.dt = DT;
        MoveEnv env = new MoveEnv();
        env.baseCarry.set(0.3f, 0f, 0f); // six blocks a second, one tick's worth
        env.baseCarryYaw = 9f; // and 180° a second

        MoveTrajectory out = new MoveTrajectory(2);
        MovePredictor.predict(
                rider, input, env, SharedSettings.defaults(), modes(), DT * 2, 2, new MovePredictor.Scratch(), out);

        assertEquals(1.2f, out.offsetAt(1).x, 1e-4f, "two steps of two ticks, carried six a second");
        assertEquals(36f, out.yawAt(1), 1e-3f, "and turned 180° a second");
    }
}
