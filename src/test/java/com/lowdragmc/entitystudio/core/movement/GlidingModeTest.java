package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverride;
import com.lowdragmc.entitystudio.core.movement.turn.TurnOverrideIntentBlock;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The elytra: the four terms of vanilla's flight model, each shown doing its own job.
 *
 * <p>None of these assert an absolute number, deliberately. The transcription is checked by relations — a dive is
 * faster than level flight, pulling up costs speed and buys height — because those are what a player has muscle
 * memory for, and because a single wrong constant shows up in the relations while a whole reasonable-looking model
 * can hit any one number.
 */
class GlidingModeTest {

    private static MoveEnv gliding() {
        MoveEnv env = new MoveEnv();
        env.mayGlide = true;
        return env;
    }

    /** Looking along +Z at {@code pitch} degrees, positive nose-down — Minecraft's xRot. */
    private static MoveInput looking(float pitch) {
        MoveInput input = new MoveInput().set(MoveFlags.LOOK, true);
        input.controlYaw = 0f;
        input.controlPitch = pitch;
        return input;
    }

    /** A level glide sinks, and far more slowly than the same body would fall. */
    @Test
    void aLevelGlideSinksFarMoreSlowlyThanAFall() {
        MoveState glider = Worlds.in(MovementModes.GLIDING);
        Vector3f glided = Worlds.run(glider, looking(0f), gliding(), Worlds.characterTable(), Worlds.NOWHERE, 40);

        MoveState faller = Worlds.in(MovementModes.FALLING);
        Vector3f fell = Worlds.run(faller, new MoveInput(), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 40);

        assertTrue(glided.y < 0f, "a glide still descends, got " + glided.y);
        assertTrue(glided.y > fell.y * 0.4f, "gliding " + glided.y + " should be far shallower than falling " + fell.y);
    }

    /** And the sink turns into forward speed — the term that makes a glide go anywhere at all. */
    @Test
    void sinkingBuysForwardSpeed() {
        MoveState state = Worlds.in(MovementModes.GLIDING);

        Worlds.run(state, looking(0f), gliding(), Worlds.characterTable(), Worlds.NOWHERE, 60);

        assertTrue(
                state.velocity.z > 1f,
                "three seconds of level glide should be moving forward, got " + state.velocity.z);
    }

    /** Nose down goes faster than level. The whole reason anybody dives. */
    @Test
    void aDiveIsFasterThanALevelGlide() {
        MoveState level = Worlds.in(MovementModes.GLIDING);
        Worlds.run(level, looking(0f), gliding(), Worlds.characterTable(), Worlds.NOWHERE, 60);

        MoveState diving = Worlds.in(MovementModes.GLIDING);
        Worlds.run(diving, looking(60f), gliding(), Worlds.characterTable(), Worlds.NOWHERE, 60);

        assertTrue(
                diving.velocity.length() > level.velocity.length() * 1.5f,
                "diving " + diving.velocity.length() + " vs level " + level.velocity.length());
    }

    /**
     * Pulling up out of a dive trades speed for height.
     *
     * <p>The term with the 3.2 in it, and the one a glide is played for. Fed a body that is already
     * fast, because the trade is proportional to the speed there is to spend — from rest there is
     * nothing to convert and the test would be measuring gravity.
     */
    @Test
    void pullingUpTradesSpeedForHeight() {
        MoveState state = Worlds.in(MovementModes.GLIDING);
        state.velocity.set(0f, -20f, 20f);
        float before = state.horizontalSpeed();

        Worlds.run(state, looking(-45f), gliding(), Worlds.characterTable(), Worlds.NOWHERE, 20);

        assertTrue(state.velocity.y > -20f, "should have pulled out, got " + state.velocity.y);
        assertTrue(state.horizontalSpeed() < before, "and paid for it: " + state.horizontalSpeed() + " from " + before);
    }

    /**
     * The body really is tilted, and it levels out afterwards: a writer of {@link MoveState#pitch} that forgets to
     * clean up leaves a character that glided once walking around nose-down for the rest of its life.
     */
    @Test
    void theBodyPitchesToTheLookAndLevelsOnTheWayOut() {
        MoveState state = Worlds.in(MovementModes.GLIDING);

        Worlds.run(state, looking(40f), gliding(), Worlds.characterTable(), Worlds.NOWHERE, 10);
        assertEquals(40f, state.pitch, 1f, "the body should be nose-down, got " + state.pitch);

        Worlds.run(state, looking(40f), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertEquals(MovementModes.FALLING, state.modeId);
        assertEquals(0f, state.pitch, 1e-4f, "and level again once the wing closes");
    }

    /**
     * A Turn Window holds a glider as it holds a walker: the turn the solver worked out for the window stands. The
     * wing's own turn toward the look was written over it, so a Locked window steered nothing while gliding.
     */
    @Test
    void aTurnWindowTurnsAGliderAtItsOwnRate() {
        MoveState locked = Worlds.in(MovementModes.GLIDING);
        MoveInput looking = looking(40f);
        looking.controlYaw = 90f;
        MoveIntent window = new MoveIntent(0);
        TurnOverride.of(TurnMode.LOCKED, 0f).writeHow(window.block(TurnOverrideIntentBlock.TYPE));
        looking.copyIntentBlocksFrom(window);
        Worlds.run(locked, looking, gliding(), Worlds.characterTable(), Worlds.NOWHERE, 10);
        assertEquals(0f, locked.yaw, 1e-4f, "a Locked window keeps the heading, got " + locked.yaw);
        assertEquals(0f, locked.pitch, 1e-4f, "and the pitch, got " + locked.pitch);

        MoveState slow = Worlds.in(MovementModes.GLIDING);
        MoveInput steered = looking(0f);
        steered.controlYaw = 90f;
        steered.orientationIntent.set(-1f, 0f, 0f); // the window's facing, west: yaw 90
        MoveIntent slowWindow = new MoveIntent(0);
        TurnOverride.of(TurnMode.CONTROL_ROTATION, 30f).writeHow(slowWindow.block(TurnOverrideIntentBlock.TYPE));
        steered.copyIntentBlocksFrom(slowWindow);
        Worlds.run(slow, steered, gliding(), Worlds.characterTable(), Worlds.NOWHERE, 10);
        assertEquals(15f, slow.yaw, 0.5f, "half a second at the window's 30 a second, got " + slow.yaw);
    }

    /** Closing the wing hands back to a fall in the air and to a walk on the ground. */
    @Test
    void closingTheWingHandsBackToTheRightMode() {
        MoveState airborne = Worlds.in(MovementModes.GLIDING);
        Worlds.run(airborne, looking(0f), new MoveEnv(), Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertEquals(MovementModes.FALLING, airborne.modeId);

        MoveState landed = Worlds.in(MovementModes.GLIDING);
        Worlds.run(landed, looking(0f), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 1);
        assertEquals(MovementModes.WALKING, landed.modeId);
    }

    /**
     * A gentle glide is a safe landing and a steep one is not.
     *
     * <p>Vanilla's {@code checkSlowFallDistance} pins the accumulated fall to one block while the
     * sink rate is under half a block per tick, and leaves it alone above — which is why flying an
     * elytra into a hillside hurts and flying it onto a runway does not. Clearing to zero rather
     * than to one is the same outcome: both are under the three blocks that do damage.
     */
    @Test
    void aGentleGlideLandsSafelyAndADiveDoesNot() {
        MovementMode glide = Worlds.characterTable().get(MovementModes.GLIDING);

        MoveState gentle = new MoveState();
        gentle.velocity.set(20f, -5f, 0f);
        MoveState steep = new MoveState();
        steep.velocity.set(0f, -30f, 0f);

        assertTrue(glide.clearsFallDistance(gentle));
        assertFalse(glide.clearsFallDistance(steep), "a dive into the ground is supposed to hurt");
    }

    /**
     * With nothing steering, a glide does not point the body anywhere in particular.
     *
     * <p>The look angles fall back to the body's own facing when {@link MoveFlags#LOOK} is clear, so
     * a mode that turned toward them unconditionally would be turning toward where it already is —
     * harmless — but it would also be overwriting the solver's own default, which is the one thing
     * an unsteered glider (a mob, an editor preview) has to steer by.
     */
    @Test
    void anUnsteeredGliderKeepsTheSolversOwnTurn() {
        MoveState state = Worlds.in(MovementModes.GLIDING);
        state.yaw = 90f;
        MoveInput drifting = new MoveInput();
        drifting.intent.set(0f, 0f, 1f); // asking to travel along +Z, which is yaw 0
        drifting.orientationIntent.set(0f, 0f, 1f); // and to face it — nothing turns unasked

        Worlds.run(state, drifting, gliding(), Worlds.characterTable(), Worlds.NOWHERE, 20);

        assertEquals(
                0f, state.yaw, 1f, "should have turned toward the direction it was asked to face, got " + state.yaw);
    }
}
