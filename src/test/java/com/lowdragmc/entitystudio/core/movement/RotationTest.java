package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Which way a body faces while it moves.
 *
 * <p>The whole of it lives in {@code core} and is provable without a world, which is the requirement
 * rather than a convenience: facing is simulation state, so a rollback replays it, and a rule that
 * could only be checked against a running server could not be checked against a replay at all.
 *
 * <p><b>A sign error here is invisible.</b> A body facing the wrong way still walks at the right
 * speed to the right place, and the only symptom is an animation that looks wrong to a person
 * watching — which is why the direction is checked against the same relation the input conversion
 * uses rather than against a number somebody typed.
 *
 * <h2>What the model is</h2>
 *
 * <p>Unreal's: the input carries an <b>orientation intent</b> — a direction, zero for "no intent to
 * change facing" — which a producer decides; the solver turns toward it, or toward the current
 * facing when there is none, levelled when the body stays upright, no faster than the turn rate
 * ({@code WalkingMode.cpp:63-74}, {@code UMovementUtils::ComputeAngularVelocityDegrees}). Whether
 * that direction is the travel or the camera is the producer's business and is tested in
 * {@code OrientationPolicyTest}; here the input says it outright.
 */
class RotationTest {

    /** A floor at y=0. Enough for walking; the facing does not care what is underfoot. */
    private static final class FlatWorld implements MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta.x, 0f, delta.z);
            out.onGround = true;
            out.verticalCollision = true;
        }
    }

    private static ModeTable humanoid() {
        return new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
    }

    private static MoveState grounded(float yaw) {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.yaw = yaw;
        state.block(CharacterMoveBlock.TYPE).grounded = true;
        return state;
    }

    /**
     * Pushed that way <b>and asked to face it</b> — what a producer that orients to movement sends.
     * Both, because the push alone turns nothing ({@link #aPushWithNoFacingAskedForTurnsNothing}).
     */
    private static MoveInput intent(float x, float z) {
        MoveInput input = pushOnly(x, z);
        if (x != 0f || z != 0f) {
            input.orientationIntent.set(x, 0f, z).normalize();
        }
        return input;
    }

    /** Pushed that way, and nothing said about facing. */
    private static MoveInput pushOnly(float x, float z) {
        MoveInput input = new MoveInput();
        input.intent.set(x, 0f, z);
        return input;
    }

    /** Asked to face {@code yaw} — level — whatever else the input says. */
    private static MoveInput facing(MoveInput input, float yaw) {
        Orientation.forward(yaw, 0f, input.orientationIntent);
        return input;
    }

    /** Somebody is looking that way — see {@link MoveFlags#LOOK}. */
    private static MoveInput looking(MoveInput input, float yaw) {
        input.controlYaw = yaw;
        input.set(MoveFlags.LOOK, true);
        return input;
    }

    /** Turning at {@code rate}, negative snapping. */
    private static SharedSettings free(float rate) {
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turningRate = rate;
        return settings;
    }

    private static void run(MoveState state, MoveInput input, SharedSettings settings, int ticks) {
        run(state, input, settings, humanoid(), ticks);
    }

    private static void run(MoveState state, MoveInput input, SharedSettings settings, ModeTable modes, int ticks) {
        MoveEnv env = new MoveEnv();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, input, env, settings, modes, world, scratch);
        }
    }

    // ---- the direction the body aims at ----

    /**
     * <b>The facing means what the direction conversion says it means.</b>
     *
     * <p>Asserted as a relation rather than against a number, because the number is exactly what a
     * sign error gets wrong and a test that hard-codes it is a test that agrees with the bug. Yaw
     * and direction are tied together in one place — {@code MoveIntent.worldPush} turns a yaw
     * into a push — and this is the inverse of that relation: a body asked to walk somewhere ends up
     * facing the way that would send it there.
     */
    @Test
    void aBodyEndsUpFacingTheWayThatWouldSendItWhereItWasAsked() {
        float[][] directions = {{1f, 0f}, {-1f, 0f}, {0f, 1f}, {0f, -1f}, {0.6f, 0.8f}, {-0.3f, -0.9f}};
        for (float[] direction : directions) {
            MoveState state = grounded(0f);
            // negative rate snaps, so this is the steady state rather than an approach to it
            run(state, intent(direction[0], direction[1]), free(-1f), 1);

            double radians = Math.toRadians(state.yaw);
            double facingX = -Math.sin(radians);
            double facingZ = Math.cos(radians);
            double length = Math.hypot(direction[0], direction[1]);
            assertEquals(
                    direction[0] / length,
                    facingX,
                    1e-4,
                    "asked for (" + direction[0] + ", " + direction[1] + "), faced yaw " + state.yaw);
            assertEquals(
                    direction[1] / length,
                    facingZ,
                    1e-4,
                    "asked for (" + direction[0] + ", " + direction[1] + "), faced yaw " + state.yaw);
        }
    }

    /** And the concrete axis, spelled out, so the convention is readable without doing trigonometry. */
    @Test
    void walkingEastFacesTheMinecraftYawForEast() {
        MoveState state = grounded(0f);
        run(state, intent(1f, 0f), free(-1f), 1);
        assertEquals(-90f, state.yaw, 1e-3f, "yaw 0 is +Z and −90 is +X");
    }

    /**
     * The rate is a bound, not a suggestion.
     *
     * <p>What makes a heavy thing feel heavy. Without it every mover snaps, and a dragon turns like
     * a cursor.
     */
    @Test
    void theTurnRateBoundsHowFastItGetsThere() {
        MoveState state = grounded(0f);
        run(state, intent(1f, 0f), free(90f), 1);
        // 90 degrees a second, a twentieth of a second, and the short way round is negative
        assertEquals(-4.5f, state.yaw, 1e-3f);
    }

    /**
     * <b>It lands on the target rather than oscillating around it.</b>
     *
     * <p>The failure this rules out has no error and no exception: a turn that always applies the
     * full rate steps past the direction it wants, comes back the next tick, and sits there
     * shivering by up to one tick of turn — 25 degrees at the default rate. Every test that asks
     * "did it turn toward the target" passes throughout.
     */
    @Test
    void aTurnLandsExactlyRatherThanOscillating() {
        MoveState state = grounded(0f);
        MoveInput input = intent(1f, 0f);
        SharedSettings settings = free(90f);
        run(state, input, settings, 200);
        assertEquals(-90f, state.yaw, 1e-3f, "it must settle on the direction, not around it");

        run(state, input, settings, 1);
        assertEquals(-90f, state.yaw, 1e-3f, "and stay there");
    }

    /** The short way round, across the wrap. */
    @Test
    void aTurnTakesTheShortWayAcrossTheSeam() {
        MoveState state = grounded(170f);
        // −170 is 20 degrees away going up through 180, and 340 going the other way
        MoveInput input = facing(new MoveInput(), -170f);
        run(state, input, free(90f), 1);

        // 90 deg/s for a twentieth of a second, upward: 170 + 4.5
        assertEquals(174.5f, state.yaw, 1e-3f, "it must go up through 180, not back through zero");
    }

    /** With nothing asked for, the facing is left where it was. */
    @Test
    void standingStillLeavesTheFacingAlone() {
        MoveState state = grounded(37f);
        run(state, intent(0f, 0f), free(-1f), 5);
        assertEquals(37f, state.yaw, 1e-4f);
    }

    // ---- facing something other than the travel ----
    //
    // ⚠️⚠️⚠️ There used to be a "the leash: the one knob" section here, five tests deep: leash 0
    // welds the body to the camera, leash 50 is vanilla's tickHeadTurn arithmetic, the clamp is
    // applied to the RESULT so a spun mouse cannot outrun it, it crosses the seam the short way,
    // and it is inert with nothing looking. All five tested a mechanism this mover no longer has —
    // see LeashedTurnGenerator for why it went and what replaced it.
    //
    // ⭐ What survives is the property they were ultimately protecting, which is the one a 2D
    // locomotion blend space needs: THE BODY CAN FACE SOMEWHERE THE TRAVEL IS NOT. Only its cause
    // moved. It used to be a constraint the solver applied afterwards; it is now an orientation
    // intent the producer writes, which is Unreal's arrangement and is why the test below says what
    // it wants rather than setting a dial and hoping.

    /**
     * <b>The body faces where it was told, while travelling somewhere else entirely.</b>
     *
     * <p>The angle between those two is the strafe axis. Without it, a character walking east faces
     * east and every 2D blend space in the project can only ever sample its forward row.
     *
     * <p>⚠️ The orientation intent is set <b>here</b>, rather than falling out of a setting, because
     * that is now where the decision lives: {@code OrientationPolicy} turns "face the camera" into
     * this on the input side, and the solver only ever honours what it is handed —
     * {@code WalkingMode.cpp:64-71} does the same and has no opinion of its own.
     */
    @Test
    void theBodyFacesWhatItWasAskedToWhileTravellingElsewhere() {
        MoveState state = grounded(0f);
        MoveInput input = facing(looking(pushOnly(1f, 0f), 45f), 45f);
        run(state, input, free(-1f), 1);

        assertEquals(45f, state.yaw, 1e-4f, "the body must be on the direction it was asked for");
        assertTrue(state.velocity.x > 0.1f, "and still travelling east, or this proves nothing");
    }

    /**
     * <b>No orientation intent means no turn at all</b> — Unreal's zero {@code OrientationIntent},
     * which {@code WalkingMode} answers by keeping the current orientation.
     */
    @Test
    void withNothingAskedForAndNothingPushingTheFacingIsLeftAlone() {
        MoveState state = grounded(12f);
        MoveInput input = looking(intent(0f, 0f), 100f);
        run(state, input, free(-1f), 1);
        assertEquals(12f, state.yaw, 1e-4f, "a camera turning is not a reason for the body to");
    }

    /**
     * ⚠️⚠️ <b>A push with no facing asked for turns nothing</b>, however hard and however long.
     *
     * <p>There used to be a fallback that faced the push when nothing had said where to face —
     * "the answer for every mover nobody is producing input for". It was ours: in Unreal facing the
     * way you walk is {@code bOrientRotationToMovement}, a producer's decision, and a mover handed
     * a move input with a zero {@code OrientationIntent} walks without turning. This is also what
     * "something else owns the facing" is now — it used to be a settings flag.
     */
    @Test
    void aPushWithNoFacingAskedForTurnsNothing() {
        MoveState state = grounded(12f);
        run(state, looking(pushOnly(1f, 0f), 90f), free(500f), 10);
        assertEquals(12f, state.yaw, 1e-4f);
        assertTrue(state.velocity.x > 0.1f, "while it does walk east, or this proves nothing");
    }

    // ---- staying upright ----

    /**
     * <b>A facing asked for with a pitch in it is levelled first</b> — Unreal's
     * {@code bShouldRemainVertical}, on by default: {@code ApplyGravityToOrientationIntent} zeroes
     * the pitch and roll before the turn is worked out.
     */
    @Test
    void anUprightBodyTurnsOnlyAboutTheUpAxis() {
        MoveState state = grounded(0f);
        MoveInput input = new MoveInput();
        Orientation.forward(90f, -40f, input.orientationIntent); // west, and up
        run(state, input, free(-1f), 1);
        assertEquals(90f, state.yaw, 1e-3f, "it faces west");
        assertEquals(0f, state.pitch, 1e-6f, "and does not tip its nose up to do it");
    }

    /** Off, it turns its nose to wherever it is asked — a flier following the camera. */
    @Test
    void aBodyThatNeedNotStayUprightPitchesToTheFacing() {
        MoveState state = grounded(0f);
        MoveInput input = new MoveInput();
        Orientation.forward(90f, -40f, input.orientationIntent);
        SharedSettings settings = free(-1f);
        settings.characterMovement().shouldRemainVertical = false;
        run(state, input, settings, 1);
        assertEquals(90f, state.yaw, 1e-3f);
        assertEquals(-40f, state.pitch, 1e-3f, "the nose went up with the facing");
    }

    /**
     * <b>A tipped body with nothing asked of it is turned back upright</b>, at the turn rate — which
     * is what makes the flag mean "remains" vertical rather than "is only ever asked to be".
     * Whatever tipped it (a glide that forgot to level it on the way out, a replicated state from
     * a mode this copy does not have) is corrected by the ordinary turn, not by a special case.
     */
    @Test
    void aTippedBodyIsTurnedBackUpright() {
        MoveState state = grounded(30f);
        state.pitch = 20f;
        state.roll = -10f;
        run(state, new MoveInput(), free(-1f), 1);
        assertEquals(30f, state.yaw, 1e-4f, "its heading is left alone");
        assertEquals(0f, state.pitch, 1e-4f);
        assertEquals(0f, state.roll, 1e-4f);
    }

    /**
     * ⚠️ A facing that is not a number is no facing. A request's is sanitised on arrival; one set by
     * hand on the server is not, and the reader is what has to hold: a NaN body angle fails every
     * comparison that would correct it, so it is for ever rather than for a tick.
     */
    @Test
    void aFacingThatIsNotANumberTurnsNothing() {
        MoveState state = grounded(12f);
        MoveInput input = new MoveInput();
        input.orientationIntent.set(0f, Float.POSITIVE_INFINITY, 1f);
        SharedSettings settings = free(-1f);
        settings.characterMovement().shouldRemainVertical = false; // or the pitch is zeroed anyway
        run(state, input, settings, 1);
        assertEquals(12f, state.yaw, 0f);
        assertEquals(0f, state.pitch, 0f, "and above all not NaN");
    }

    /** A hand-set facing of any length means its direction — the pitch is the one that cares. */
    @Test
    void aFacingOfAnyLengthMeansItsDirection() {
        MoveState state = grounded(0f);
        MoveInput input = new MoveInput();
        input.orientationIntent.set(0f, 5f, 5f); // up and forward, forty-five degrees, length 7
        SharedSettings settings = free(-1f);
        settings.characterMovement().shouldRemainVertical = false;
        run(state, input, settings, 1);
        assertEquals(-45f, state.pitch, 1e-3f);
    }

    /**
     * ⭐ <b>The rate bounds the whole turn, not each axis</b> — {@code ComputeAngularVelocityDegrees}
     * clamps the vector ({@code GetClampedToMaxSize}). A turn that is part heading and part pitch
     * shares one budget; per-axis it would turn a diagonal faster than the rate the author typed.
     */
    @Test
    void theRateBoundsTheWholeTurnNotEachAxis() {
        MoveState state = grounded(0f);
        MoveInput input = new MoveInput();
        Orientation.forward(90f, -60f, input.orientationIntent);
        SharedSettings settings = free(100f);
        settings.characterMovement().shouldRemainVertical = false;
        run(state, input, settings, 1);

        float turned = (float) Math.hypot(state.yaw, state.pitch);
        assertEquals(5f, turned, 1e-3f, "100 degrees a second for a twentieth of a second, in all");
        assertEquals(
                90f / 60f,
                state.yaw / -state.pitch,
                1e-3f,
                "shared in proportion, so it heads straight for the facing");
    }

    /**
     * A mode that hands half the tick to its successor has turned the body for half a tick.
     *
     * <p>The sub-stepping rule applied to rotation. Getting it wrong is a body that turns a whole
     * tick's worth for every mode change — which, on ground marginal enough to flip between walking
     * and falling, is a spin.
     */
    @Test
    void aModeThatGivesUpHalfTheTickTurnsForHalfOfIt() {
        MoveState whole = grounded(0f);
        MoveState half = grounded(0f);
        MoveInput input = intent(1f, 0f);
        SharedSettings settings = free(90f);

        run(whole, input, settings, 1);

        ModeTable table = new ModeTable()
                .put(new HalfATickThenWalk())
                .put(new WalkingMode())
                .starting("test:half");
        half.modeId = "test:half";
        run(half, input, settings, table, 1);

        assertEquals(MovementModes.WALKING, half.modeId, "it must have handed over");
        assertEquals(
                whole.yaw,
                half.yaw,
                1e-4f,
                "half a tick under one mode and half under the next is still one tick of turning");
        assertTrue(whole.yaw < 0f, "and it must actually have turned, or this compares two zeroes");
    }

    /** A mode that simulates half its slice and gives the rest to walking. */
    private static final class HalfATickThenWalk implements MovementMode {
        @Override
        public String id() {
            return "test:half";
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove proposed) {
            proposed.requestMode(MovementModes.WALKING, input.dt / 2f);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {}
    }

    // ---- the third axis ----

    /**
     * <b>Roll is simulated like the other two, by a mode that proposes one.</b>
     *
     * <p>Nothing in this repository banks yet, and the pipe is complete anyway: a rate goes in a
     * {@link ProposedMove}, the solver integrates it over whatever part of the tick was actually
     * simulated, and the result lands in {@link MoveState} where a correction carries it and a
     * watching client decodes it. That is the whole of what a glide mode would need, and it is
     * checked now rather than discovered later — {@code MoveState.schema()} is the shape a
     * correction is encoded against, and adding a field to it after something depends on it is a
     * protocol break.
     */
    @Test
    void aModeThatBanksRollsTheBodyAtTheRateItAskedFor() {
        MoveState state = grounded(0f);
        ModeTable table = new ModeTable().put(new Banking(120f)).starting("test:bank");
        state.modeId = "test:bank";

        run(state, intent(0f, 0f), free(-1f), table, 1);
        assertEquals(6f, state.roll, 1e-3f, "120 degrees a second for a twentieth of a second");

        run(state, intent(0f, 0f), free(-1f), table, 5);
        assertEquals(36f, state.roll, 1e-3f, "and it accumulates");
    }

    /** And it wraps into the same half-open range as the other two, rather than growing without bound. */
    @Test
    void rollWrapsLikeEveryOtherAngle() {
        MoveState state = grounded(0f);
        ModeTable table = new ModeTable().put(new Banking(3600f)).starting("test:bank");
        state.modeId = "test:bank";

        run(state, intent(0f, 0f), free(-1f), table, 4); // 720 degrees of roll
        assertEquals(0f, state.roll, 1e-3f, "two full turns is level, not 720");
        assertTrue(state.roll >= -180f && state.roll < 180f);
    }

    /** A mode that does nothing but bank. */
    private record Banking(float rate) implements MovementMode {
        @Override
        public String id() {
            return "test:bank";
        }

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove proposed) {
            proposed.angularRoll = rate;
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {}
    }

    // ---- replay ----

    /**
     * The same inputs from the same state produce the same facing, exactly.
     *
     * <p>The property the whole of prediction rests on, applied to the fields that make up the
     * orientation. Exact rather than approximate: a facing that replays to within a degree is a
     * facing that will be corrected every tick forever, and the correction is what the player feels.
     *
     * <p>Run at a <b>bounded</b> turn rate, because that is the part a replay could most plausibly
     * get wrong: every step's facing depends on the one before it, so a version that read any of it
     * off the live component instead of the recorded input would reproduce each field perfectly on
     * its own and drift the moment the two runs were interleaved.
     */
    @Test
    void replayingTheSameInputsReproducesTheSameFacing() {
        MoveState first = grounded(23f);
        MoveState second = grounded(23f);
        SharedSettings settings = free(137f);

        float[][] script = {{1f, 0f, 10f}, {0.5f, 0.5f, 80f}, {0f, -1f, -140f}, {0f, 0f, -140f}, {-1f, 0.2f, 20f}};
        // ⚠️ Four ticks a step, not one. At one tick each this script's net turn came out at
        // exactly the angle it started from — the rate and the five targets happened to cancel —
        // and the "something must actually have turned" guard below caught it, which is the only
        // reason this test was not silently comparing two bodies that had never moved.
        for (float[] step : script) {
            run(first, looking(intent(step[0], step[1]), step[2]), settings, 4);
        }
        for (float[] step : script) {
            run(second, looking(intent(step[0], step[1]), step[2]), settings, 4);
        }

        assertEquals(
                Float.floatToIntBits(first.yaw),
                Float.floatToIntBits(second.yaw),
                "a replay must reproduce the facing bit for bit, not nearly");
        assertTrue(first.matches(second), "and the states must agree in full");
        assertTrue(Math.abs(first.yaw - 23f) > 1f, "and something must actually have turned");
    }

    /** {@code matches} has to notice an orientation that differs, or a replay check is blind to it. */
    @Test
    void twoStatesFacingDifferentWaysDoNotMatch() {
        MoveState a = grounded(0f);
        MoveState b = grounded(0f);
        assertTrue(a.matches(b));
        b.yaw = 0.001f;
        assertTrue(!a.matches(b), "a difference in facing is a difference");

        b.yaw = 0f;
        b.pitch = 0.001f;
        assertTrue(!a.matches(b), "and so is a difference in pitch");

        b.pitch = 0f;
        b.roll = 0.001f;
        assertTrue(!a.matches(b), "and in roll — the axis nothing else in the game carries");
    }

    /** A copy is a copy of the whole orientation, or a rollback restores two thirds of one. */
    @Test
    void copyingAStateCarriesAllThreeAngles() {
        MoveState source = grounded(11f);
        source.pitch = 22f;
        source.roll = 33f;

        MoveState copy = source.copy();
        assertEquals(11f, copy.yaw, 0f);
        assertEquals(22f, copy.pitch, 0f);
        assertEquals(33f, copy.roll, 0f);
        assertTrue(source.matches(copy));
    }

    /**
     * The wrap is <b>[−180, 180)</b>, and it is that because {@code Mth.wrapDegrees} is.
     *
     * <p>Written out here rather than taken from Minecraft so this layer stays free of it, which
     * makes it a copy — and a copy that rounded a boundary differently would put the two ends of a
     * prediction half a turn apart at exactly one angle, reachable and impossible to reproduce on
     * purpose. Both edges are pinned for that reason.
     */
    @Test
    void degreesWrapIntoTheHalfOpenRange() {
        assertEquals(0f, MovementUtils.wrapDegrees(360f), 1e-4f);
        assertEquals(-179f, MovementUtils.wrapDegrees(181f), 1e-4f);
        assertEquals(-180f, MovementUtils.wrapDegrees(-180f), 1e-4f);
        assertEquals(-180f, MovementUtils.wrapDegrees(180f), 1e-4f);
        assertEquals(-90f, MovementUtils.wrapDegrees(270f), 1e-4f);
        assertEquals(1f, MovementUtils.wrapDegrees(721f), 1e-4f);
    }
}
