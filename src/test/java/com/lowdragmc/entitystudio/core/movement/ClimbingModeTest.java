package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A ladder, a vine and a scaffold, against vanilla's own numbers.
 *
 * <p>The gap this closes was the loudest one in the movement layer: {@code MoveEnv.climbable} was
 * sampled every tick — the sampler even special-cased scaffolding — and <b>no mode read it</b>. A
 * body wearing a mover walked into a ladder and fell down it, because everything vanilla knows about
 * ladders lives in {@code LivingEntity.travel}, which this project cancels.
 */
class ClimbingModeTest {

    private static final float TICK = 1f / 20f;

    private static MoveInput pressingForward() {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        return input;
    }

    /**
     * Walking into a ladder hauls the body up, at <b>vanilla's speed</b>.
     *
     * <p>2.35 blocks per second, not the 4 that {@code climbUpSpeed} says, and the difference is the
     * whole subtlety of vanilla's rule: the {@code +0.2} is assigned <i>after</i> the displacement it
     * would have caused, so the tick that finally travels it has already had a tick of gravity taken
     * off. A mode that assigned it in {@code generateMove} instead would climb 70% too fast and look
     * perfectly reasonable doing it.
     */
    @Test
    void pressingIntoALadderClimbsItAtVanillasSpeed() {
        MoveState state = Worlds.in(MovementModes.CLIMBING);
        // twenty ticks in, past the first tick's dip, so what is measured is the sustained rate
        Worlds.run(state, pressingForward(), Worlds.onALadder(), Worlds.characterTable(), Worlds.WALL, 20);
        Vector3f second =
                Worlds.run(state, pressingForward(), Worlds.onALadder(), Worlds.characterTable(), Worlds.WALL, 20);

        assertEquals(
                2.35f,
                second.y,
                0.15f,
                "vanilla climbs a ladder at 0.1176 blocks per tick; got " + second.y + " per second");
    }

    /**
     * <b>A climb starts from the floor.</b>
     *
     * <p>The regression test for the one bug a hand-written world could not show. Standing on
     * something is a <i>vertical</i> collision — the body tried to sink and was refused — so a
     * "do not haul into a ceiling" guard on the lift is also a guard against ever leaving the
     * ground. Found by a GameTest on a real ladder, where the body reported the right mode, took
     * the right input, and stayed at exactly its starting height for two seconds.
     */
    @Test
    void aClimbBeginsAtTheFootOfTheLadderWhereTheBodyIsStandingOnSomething() {
        MoveState state = Worlds.in(MovementModes.CLIMBING);

        Vector3f moved = Worlds.run(
                state, pressingForward(), Worlds.onALadder(), Worlds.characterTable(), Worlds.LADDER_FOOT, 20);

        assertTrue(moved.y > 1f, "a second of hauling off the floor should lift it, got " + moved.y);
    }

    /**
     * Letting go slides down at the ladder's own limit rather than falling.
     *
     * <p>Vanilla's {@code Math.max(deltaMovement.y, -0.15)} — three blocks a second, which is what
     * makes a ladder survivable from any height. Without the clamp the body accelerates to the
     * falling mode's terminal velocity and the only difference from open air is the animation.
     */
    @Test
    void lettingGoSlidesRatherThanFalls() {
        MoveState state = Worlds.in(MovementModes.CLIMBING);

        Vector3f moved =
                Worlds.run(state, new MoveInput(), Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 60);

        assertEquals(-3f, state.velocity.y, 0.01f, "should be pinned at the slide limit");
        assertTrue(moved.y > -10f, "three seconds of sliding is nine blocks, got " + moved.y);
    }

    /**
     * <b>Crouching holds on to a ladder and lets go of a scaffold.</b>
     *
     * <p>The one place {@link MoveEnv#scaffolding} matters, and the reason it is sampled at all:
     * {@code handleOnClimbable}'s {@code !getInBlockState().isScaffolding(this)} is what makes
     * scaffolding the block people build towers out of. Two runs of the identical input against two
     * worlds that differ by one boolean.
     */
    @Test
    void crouchingHoldsALadderAndLowersAScaffold() {
        MoveInput crouching = new MoveInput().set(MoveFlags.SNEAK, true);

        MoveState onLadder = Worlds.in(MovementModes.CLIMBING);
        Vector3f ladder =
                Worlds.run(onLadder, crouching, Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 40);

        MoveState onScaffold = Worlds.in(MovementModes.CLIMBING);
        Vector3f scaffold =
                Worlds.run(onScaffold, crouching, Worlds.onAScaffold(), Worlds.characterTable(), Worlds.NOWHERE, 40);

        assertEquals(0f, ladder.y, 0.01f, "shift on a ladder holds still, got " + ladder.y);
        assertTrue(scaffold.y < -4f, "shift on scaffolding descends, got " + scaffold.y);
    }

    /** Holding jump on a ladder climbs it — vanilla's {@code (horizontalCollision || jumping)}. */
    @Test
    void holdingJumpClimbsWithoutTouchingTheLadder() {
        MoveState state = Worlds.in(MovementModes.CLIMBING);
        MoveInput jump = new MoveInput().set(MoveFlags.JUMP, true);

        Vector3f moved = Worlds.run(state, jump, Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 40);

        assertTrue(moved.y > 3f, "two seconds of climbing should cover several blocks, got " + moved.y);
    }

    /**
     * Sideways speed on a ladder is the ladder's, not the walk's.
     *
     * <p>Vanilla clamps horizontal travel to 0.15 per tick while on a climbable, which is a third of
     * a sprint. A body that kept its walk speed would shoot off the side of a ladder.
     */
    @Test
    void aLadderSlowsSidewaysMovement() {
        MoveState state = Worlds.in(MovementModes.CLIMBING);
        MoveInput sideways = new MoveInput();
        sideways.intent.set(1f, 0f, 0f);

        Worlds.run(state, sideways, Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 20);

        assertEquals(3f, state.velocity.x, 0.05f, "should be at the ladder's own limit, got " + state.velocity.x);
    }

    /**
     * A slow reaches the ladder: the climb speeds are settings, so a Scaled Speed modifier scales the speed across it
     * exactly, as vanilla's slowness does. Not the climb up, which a slow leaves alone, also as vanilla's does: the
     * climb is the lift less a tick of gravity, so scaling the lift would cut it by more than the scale.
     */
    @Test
    void aSlowSlowsTheClimbSidewaysButNotUp() {
        MoveInput sideways = new MoveInput();
        sideways.intent.set(1f, 0f, 0f);
        MoveState across = Worlds.in(MovementModes.CLIMBING);
        across.modifiers.queue(ScaledSpeedModifier.of(0.5f, -1f));

        Worlds.run(across, sideways, Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 20);

        assertEquals(1.5f, across.velocity.x, 0.05f, "half the ladder's 3, got " + across.velocity.x);

        MoveState plain = Worlds.in(MovementModes.CLIMBING);
        MoveState slowed = Worlds.in(MovementModes.CLIMBING);
        slowed.modifiers.queue(ScaledSpeedModifier.of(0.75f, -1f));

        Vector3f full =
                Worlds.run(plain, pressingForward(), Worlds.onALadder(), Worlds.characterTable(), Worlds.WALL, 20);
        Vector3f slow =
                Worlds.run(slowed, pressingForward(), Worlds.onALadder(), Worlds.characterTable(), Worlds.WALL, 20);

        assertEquals(full.y, slow.y, 1e-4f, "the climb up is not slowed: " + slow.y + " against " + full.y);
    }

    /** Stepping out of the ladder's block hands the tick to falling — the mode notices, not a rule. */
    @Test
    void leavingTheClimbableHandsBackToFalling() {
        MoveState state = Worlds.in(MovementModes.CLIMBING);

        Worlds.run(state, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertEquals(MovementModes.FALLING, state.modeId);
    }

    /** A ladder ends the time in the air, the way water does. */
    @Test
    void grabbingALadderEndsTheTimeInTheAir() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.block(CharacterMoveBlock.TYPE).airTicks = 30;

        Worlds.run(state, new MoveInput(), Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertEquals(MovementModes.CLIMBING, state.modeId);
        assertEquals(0, state.block(CharacterMoveBlock.TYPE).airTicks);
    }

    /**
     * Climbing tells the world to forget the fall — otherwise a long ladder is a long fall.
     *
     * <p>Only the property is checked here; what the runtime does with it is
     * {@code MovementComponent.clearFallDistanceIfTheModeSaysSo}, and that a real entity survives
     * sliding down thirty blocks of ladder is a GameTest.
     */
    @Test
    void climbingClearsTheFallAccumulator() {
        MovementMode climbing = Worlds.characterTable().get(MovementModes.CLIMBING);
        MovementMode walking = Worlds.characterTable().get(MovementModes.WALKING);

        assertTrue(climbing.clearsFallDistance(new MoveState()));
        assertTrue(
                !walking.clearsFallDistance(new MoveState()),
                "walking must not, or nothing would ever take fall damage");
    }

    /**
     * Displacement scales with the slice, or a mode change mid-tick double-counts.
     *
     * <p>Measured on a body <b>already sliding at the ladder's limit</b>, where the clamp makes the
     * velocity constant and the travel exactly {@code v × dt}. Starting from rest instead would
     * measure one Euler step of gravity, whose travel is {@code g × dt²} — quadratic, so a half tick
     * covers a quarter of the distance and the test would be asserting that the integrator is
     * something it is not.
     */
    @Test
    void aHalfTickSlidesHalfAsFar() {
        MoveState whole = Worlds.in(MovementModes.CLIMBING);
        whole.velocity.y = -3f;
        Vector3f wholeMoved =
                Worlds.run(whole, new MoveInput(), Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        MoveState half = Worlds.in(MovementModes.CLIMBING);
        half.velocity.y = -3f;
        MoveInput sliced = new MoveInput();
        sliced.dt = TICK / 2f;
        Vector3f halfMoved = Worlds.run(half, sliced, Worlds.onALadder(), Worlds.characterTable(), Worlds.NOWHERE, 1);

        assertEquals(-0.15f, wholeMoved.y, 1e-4f, "three blocks a second is 0.15 in a tick");
        assertEquals(wholeMoved.y / 2f, halfMoved.y, 1e-4f);
    }
}
