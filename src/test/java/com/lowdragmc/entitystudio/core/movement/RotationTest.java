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
 * rather than a convenience: facing is simulation state now, so a rollback replays it, and a rule
 * that could only be checked against a running server could not be checked against a replay at all.
 *
 * <p><b>A sign error here is invisible.</b> A body facing the wrong way still walks at the right
 * speed to the right place, and the only symptom is an animation that looks wrong to a person
 * watching — which is why the direction is checked against the same relation the input conversion
 * uses rather than against a number somebody typed.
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

    private static MoveSettings settings(RotationMode mode, float rate) {
        MoveSettings settings = MoveSettings.defaults();
        settings.rotationMode = mode;
        settings.turnRate = rate;
        return settings;
    }

    private static void run(MoveState state, MoveInput input, MoveSettings settings, int ticks) {
        MoveEnv env = new MoveEnv();

        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, input, env, settings, humanoid(), world, scratch);
        }
    }

    /**
     * <b>The facing means what the direction conversion says it means.</b>
     *
     * <p>Asserted as a relation rather than against a number, because the number is exactly what a
     * sign error gets wrong and a test that hard-codes it is a test that agrees with the bug. Yaw
     * and direction are tied together in one place — {@code PossessionIntent.worldPush} turns a yaw
     * into a push — and this is the inverse of that relation: a body asked to walk somewhere ends up
     * facing the way that would send it there.
     */
    @Test
    void aBodyEndsUpFacingTheWayThatWouldSendItWhereItWasAsked() {
        float[][] directions = {{1f, 0f}, {-1f, 0f}, {0f, 1f}, {0f, -1f}, {0.6f, 0.8f}, {-0.3f, -0.9f}};
        for (float[] direction : directions) {
            MoveState state = grounded(0f);
            // negative rate snaps, so this is the steady state rather than an approach to it
            run(state, intent(direction[0], direction[1]), settings(RotationMode.TO_MOVEMENT, -1f), 1);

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
        run(state, intent(1f, 0f), settings(RotationMode.TO_MOVEMENT, -1f), 1);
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
        run(state, intent(1f, 0f), settings(RotationMode.TO_MOVEMENT, 90f), 1);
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
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, 90f);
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
        input.controlYaw = -170f;
        run(state, input, settings(RotationMode.TO_CONTROL, 90f), 1);

        // 90 deg/s for a twentieth of a second, upward: 170 + 4.5
        assertEquals(174.5f, state.yaw, 1e-3f, "it must go up through 180, not back through zero");
    }

    /** With nothing asked for, the facing is left where it was. */
    @Test
    void standingStillLeavesTheFacingAlone() {
        MoveState state = grounded(37f);
        run(state, intent(0f, 0f), settings(RotationMode.TO_MOVEMENT, -1f), 5);
        assertEquals(37f, state.yaw, 1e-4f);
    }

    /** Facing the camera rather than the movement — the strafing case. */
    @Test
    void facingTheControllerFollowsWhereItLooks() {
        MoveState state = grounded(0f);
        MoveInput input = intent(1f, 0f);   // walking east
        input.controlYaw = 45f;             // looking somewhere else entirely
        run(state, input, settings(RotationMode.TO_CONTROL, -1f), 1);
        assertEquals(45f, state.yaw, 1e-4f, "the body must follow the look, not the walk");
    }

    /** And a mover whose facing something else owns is not touched. */
    @Test
    void noneNeverTurns() {
        MoveState state = grounded(12f);
        MoveInput input = intent(1f, 0f);
        input.controlYaw = 90f;
        run(state, input, settings(RotationMode.NONE, 500f), 10);
        assertEquals(12f, state.yaw, 1e-4f);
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
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, 90f);

        run(whole, input, settings, 1);

        MoveEnv env = new MoveEnv();

        ModeTable table = new ModeTable()
                .put(new HalfATickThenWalk())
                .put(new WalkingMode())
                .starting("test:half");
        half.modeId = "test:half";
        MoveSolver.step(half, input, env, settings, table, new FlatWorld(), new MoveSolver.Scratch());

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

    /**
     * The same inputs from the same state produce the same facing, exactly.
     *
     * <p>The property the whole of prediction rests on, applied to the field that just joined the
     * state. Exact rather than approximate: a facing that replays to within a degree is a facing
     * that will be corrected every tick forever, and the correction is what the player feels.
     */
    @Test
    void replayingTheSameInputsReproducesTheSameFacing() {
        MoveState first = grounded(23f);
        MoveState second = grounded(23f);
        MoveSettings settings = settings(RotationMode.TO_MOVEMENT, 137f);

        float[][] script = {{1f, 0f}, {0.5f, 0.5f}, {0f, -1f}, {0f, 0f}, {-1f, 0.2f}};
        for (float[] step : script) {
            run(first, intent(step[0], step[1]), settings, 1);
        }
        for (float[] step : script) {
            run(second, intent(step[0], step[1]), settings, 1);
        }

        assertEquals(Float.floatToIntBits(first.yaw), Float.floatToIntBits(second.yaw),
                "a replay must reproduce the facing bit for bit, not nearly");
        assertTrue(first.matches(second), "and the states must agree in full");
    }

    /** {@code matches} has to notice a facing that differs, or a replay check is blind to it. */
    @Test
    void twoStatesFacingDifferentWaysDoNotMatch() {
        MoveState a = grounded(0f);
        MoveState b = grounded(0f);
        assertTrue(a.matches(b));
        b.yaw = 0.001f;
        assertTrue(!a.matches(b), "a difference in facing is a difference");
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
