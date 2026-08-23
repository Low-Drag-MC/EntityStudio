package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * <p>There is one rule and one knob. The body always aims at the direction it is moving, and
 * {@link MoveSettings#bodyLookLeash} says how far it may get from where the controller is looking.
 * Zero welds it to the camera (strafing), 180 frees it entirely (orient to movement), and vanilla's
 * 50 is in between — which is not a compromise but a transcription: {@code LivingEntity.tickHeadTurn}
 * eases {@code yBodyRot} toward the travel direction and then clamps it to within
 * {@code getMaxHeadRotationRelativeToBody()} of {@code getYRot()}.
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
        return new ModeTable()
                .put(new WalkingMode())
                .put(new FallingMode())
                .starting(MovementModes.WALKING);
    }

    private static MoveState grounded(float yaw) {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.yaw = yaw;
        state.block(CharacterMoveBlock.TYPE).grounded = true;
        return state;
    }

    private static MoveInput intent(float x, float z) {
        MoveInput input = new MoveInput();
        input.intent.set(x, 0f, z);
        return input;
    }

    /** Somebody is looking that way — see {@link MoveFlags#LOOK}. */
    private static MoveInput looking(MoveInput input, float yaw) {
        input.controlYaw = yaw;
        input.set(MoveFlags.LOOK, true);
        return input;
    }

    /** The body free to face wherever it is going: the leash wide open. */
    private static MoveSettings free(float rate) {
        MoveSettings settings = MoveSettings.defaults();
        settings.bodyLookLeash = 180f;
        settings.turnRate = rate;
        return settings;
    }

    private static MoveSettings leashed(float leash, float rate) {
        MoveSettings settings = MoveSettings.defaults();
        settings.bodyLookLeash = leash;
        settings.turnRate = rate;
        return settings;
    }

    private static void run(MoveState state, MoveInput input, MoveSettings settings, int ticks) {
        run(state, input, settings, humanoid(), ticks);
    }

    private static void run(MoveState state, MoveInput input, MoveSettings settings, ModeTable modes,
                            int ticks) {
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
            assertEquals(direction[0] / length, facingX, 1e-4,
                    "asked for (" + direction[0] + ", " + direction[1] + "), faced yaw " + state.yaw);
            assertEquals(direction[1] / length, facingZ, 1e-4,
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
        MoveSettings settings = free(90f);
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
        MoveInput input = new MoveInput();
        input.orientationYaw = -170f;
        input.set(MoveFlags.ORIENT, true);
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

    /** And a mover whose facing something else owns is not touched. */
    @Test
    void aBodyThatDoesNotTurnNeverTurns() {
        MoveSettings settings = leashed(0f, 500f);
        settings.turnBody = false;

        MoveState state = grounded(12f);
        run(state, looking(intent(1f, 0f), 90f), settings, 10);
        assertEquals(12f, state.yaw, 1e-4f);
    }

    // ---- the leash: the one knob ----

    /**
     * <b>Leash 0 welds the body to the camera</b> — Unreal's {@code bUseControllerRotationYaw}, and
     * what a strafe blend space is driven by.
     *
     * <p>The body faces the look direction while travelling somewhere else entirely; the angle
     * between the two is the strafe axis, and it is only non-zero because of this setting. With the
     * leash open, a character walking east faces east and every 2D locomotion blend space in the
     * project can only ever sample its forward row.
     */
    @Test
    void aClosedLeashFacesTheCameraWhileTravellingElsewhere() {
        MoveState state = grounded(0f);
        run(state, looking(intent(1f, 0f), 45f), leashed(0f, -1f), 1);

        assertEquals(45f, state.yaw, 1e-4f, "the body must be on the look direction");
        assertTrue(state.velocity.x > 0.1f, "and still travelling east, or this proves nothing");
    }

    /**
     * <b>Leash 50 is vanilla, arithmetic for arithmetic.</b>
     *
     * <p>{@code LivingEntity.tickHeadTurn}: the body is pulled to exactly {@code max} degrees behind
     * the look direction when it would otherwise be further. Standing still with the camera turned
     * to 100° leaves a body facing 50°, which is the "your character shuffles round when you look
     * far enough sideways" that every Minecraft player has in their hands.
     */
    @Test
    void theDefaultLeashReproducesVanillasFiftyDegrees() {
        MoveState state = grounded(0f);
        run(state, looking(intent(0f, 0f), 100f), leashed(50f, -1f), 1);
        assertEquals(50f, state.yaw, 1e-3f, "exactly the leash behind the look, not on it");

        // and inside the window nothing happens at all
        MoveState inside = grounded(0f);
        run(inside, looking(intent(0f, 0f), 30f), leashed(50f, -1f), 1);
        assertEquals(0f, inside.yaw, 1e-4f, "within the leash the body is left alone");
    }

    /**
     * <b>The leash is a constraint on the result, not a hint about the target.</b>
     *
     * <p>A turn rate governs how fast a body approaches something; a player spinning the mouse can
     * put the camera outside the window faster than any rate could follow. So the clamp is applied
     * after the rate has had its say — which is what vanilla does, and what makes a leash of zero
     * mean "welded to the camera" rather than "eventually catches up with the camera".
     *
     * <p>Pinned with a turn rate of <b>zero</b>: nothing about the approach can contribute, so the
     * only thing that can move the body is the constraint. An implementation that only clamped the
     * target leaves this at 0 and passes every other test in this file.
     */
    @Test
    void theLeashMovesTheBodyEvenWhenItCannotTurnAtAll() {
        MoveState state = grounded(0f);
        run(state, looking(intent(0f, 0f), 100f), leashed(50f, 0f), 1);
        assertEquals(50f, state.yaw, 1e-3f);
    }

    /** And it takes the short way round the seam, like every other angle here. */
    @Test
    void theLeashCrossesTheSeamTheShortWay() {
        MoveState state = grounded(170f);
        run(state, looking(intent(0f, 0f), -170f), leashed(5f, 0f), 1);
        assertEquals(-175f, state.yaw, 1e-3f,
                "20 degrees apart across 180, pulled to within 5 — not 340 degrees the other way");
    }

    /**
     * <b>Nothing looking, nothing to be leashed to.</b> The reason one prefab works both ways.
     *
     * <p>An AI walker has no camera. Its request still carries a yaw — it is the frame
     * forward/strafe were measured in and the push cannot be rebuilt without it — but
     * {@link MoveFlags#LOOK} is clear, and with it clear the leash is inert whatever it is set to.
     * So the character prefab a player wears at vanilla's 50 degrees, spawned as a mob, faces where
     * it walks, with nobody re-authoring anything.
     *
     * <p>Without this the degradation is silent and backwards: {@code controlYaw} falls back to the
     * body's own facing, so a leash of zero would read as "you may never be anywhere but where you
     * already are" and the mob would be pinned to its spawn angle for ever.
     */
    @Test
    void withNothingLookingTheLeashDoesNotApply() {
        MoveState state = grounded(0f);
        MoveInput input = intent(1f, 0f);
        input.controlYaw = 45f;   // set, but no LOOK flag: this is the body's own facing standing in
        run(state, input, leashed(0f, -1f), 1);

        assertEquals(-90f, state.yaw, 1e-3f, "it faces where it walks, as if unleashed");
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
        MoveSettings settings = free(90f);

        run(whole, input, settings, 1);

        ModeTable table = new ModeTable()
                .put(new HalfATickThenWalk())
                .put(new WalkingMode())
                .starting("test:half");
        half.modeId = "test:half";
        run(half, input, settings, table, 1);

        assertEquals(MovementModes.WALKING, half.modeId, "it must have handed over");
        assertEquals(whole.yaw, half.yaw, 1e-4f,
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
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove proposed) {
            proposed.requestMode(MovementModes.WALKING, input.dt / 2f);
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
        }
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

        run(state, intent(0f, 0f), free(-1f), table, 4);   // 720 degrees of roll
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
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove proposed) {
            proposed.angularRoll = rate;
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
        }
    }

    // ---- replay ----

    /**
     * The same inputs from the same state produce the same facing, exactly.
     *
     * <p>The property the whole of prediction rests on, applied to the fields that make up the
     * orientation. Exact rather than approximate: a facing that replays to within a degree is a
     * facing that will be corrected every tick forever, and the correction is what the player feels.
     *
     * <p>Run with the leash <b>engaged</b>, because that is the part a replay could most plausibly
     * get wrong: the constraint reads {@code controlYaw} out of the recorded input, so a version
     * that read it off the component instead would reproduce every other field perfectly and this
     * one only while nothing had moved since.
     */
    @Test
    void replayingTheSameInputsReproducesTheSameFacing() {
        MoveState first = grounded(23f);
        MoveState second = grounded(23f);
        MoveSettings settings = leashed(50f, 137f);

        float[][] script = {{1f, 0f, 10f}, {0.5f, 0.5f, 80f}, {0f, -1f, -140f}, {0f, 0f, -140f},
                {-1f, 0.2f, 20f}};
        for (float[] step : script) {
            run(first, looking(intent(step[0], step[1]), step[2]), settings, 1);
        }
        for (float[] step : script) {
            run(second, looking(intent(step[0], step[1]), step[2]), settings, 1);
        }

        assertEquals(Float.floatToIntBits(first.yaw), Float.floatToIntBits(second.yaw),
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
