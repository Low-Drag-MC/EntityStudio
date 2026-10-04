package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.instant.SetSprintingEffect;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Vanilla's sprint, rule by rule</b> — {@code LocalPlayer.aiStep}, 21.1 lines 724-795, through
 * the real solver.
 *
 * <p>It used to be "the sprint key held while moving", so letting go of Ctrl stopped the run and a
 * double tap of W did nothing — asked for as "按原版规则做".
 */
class SprintRulesTest {

    /** Flat ground at y = 0, and — when {@link #wallZ} is set — a wall there nothing passes. */
    private static final class Ground implements MoveExecutor {
        float y;
        float x;
        float z;
        Float wallZ;

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            if (y + delta.y <= 0f) {
                out.moved.y = -y;
                out.onGround = true;
                out.verticalCollision = true;
            }
            if (wallZ != null && z + delta.z > wallZ) {
                out.moved.z = wallZ - z;
                out.horizontalCollision = true;
            }
            x += out.moved.x;
            y += out.moved.y;
            z += out.moved.z;
        }
    }

    private final MoveState state = new MoveState();
    private final MoveEnv env = new MoveEnv();
    private final Ground ground = new Ground();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ModeTable modes = new ModeTable()
            .put(new WalkingMode())
            .put(new FallingMode())
            .starting(MovementModes.WALKING);
    private final MoveSolver.Scratch scratch = new MoveSolver.Scratch();
    private int tick;

    SprintRulesTest() {
        state.modeId = MovementModes.WALKING;
        legs().grounded = true;
    }

    private CharacterMoveBlock legs() {
        return state.block(CharacterMoveBlock.TYPE);
    }

    /** One tick, looking along +z: {@code forward} is W minus S, {@code strafe} is along +x. */
    private void step(float forward, float strafe, int flags) {
        step(forward, strafe, flags, 0f);
    }

    private void step(float forward, float strafe, int flags, float lookYaw) {
        MoveInput input = new MoveInput();
        input.tick = tick++;
        input.controlYaw = lookYaw;
        float radians = (float) Math.toRadians(lookYaw);
        float sin = (float) Math.sin(radians);
        float cos = (float) Math.cos(radians);
        // CharacterIntentBlock.worldPush, clamped to the unit disc as a request is
        float length = (float) Math.sqrt(forward * forward + strafe * strafe);
        float scale = length > 1f ? 1f / length : 1f;
        input.intent.set((strafe * cos - forward * sin) * scale, 0f, (forward * cos + strafe * sin) * scale);
        // keys a person presses — what PlayerInputComponent says of every request (MoveFlags.TAPPED)
        input.flags = flags | MoveFlags.TAPPED;
        MoveSolver.step(state, input, env, settings, modes, ground, scratch);
    }

    private void steps(int count, float forward, int flags) {
        for (int i = 0; i < count; i++) {
            step(forward, 0f, flags);
        }
    }

    // ---- starting ----

    @Test
    void theKeyStartsItAndLettingGoDoesNotStopIt() {
        step(1f, 0f, MoveFlags.SPRINT);
        assertTrue(legs().sprinting, "Ctrl and W");
        steps(20, 1f, MoveFlags.NONE);
        assertTrue(legs().sprinting, "a second later, Ctrl long up and W still down");
    }

    /** W and A together are a full forward push in vanilla ({@code KeyboardInput}), and sprint. */
    @Test
    void aDiagonalIsAFullForwardPush() {
        step(1f, 1f, MoveFlags.SPRINT);
        assertTrue(legs().sprinting);
    }

    @Test
    void twoPressesOfWithinSixTicksSprint() {
        step(1f, 0f, MoveFlags.NONE);
        steps(5, 0f, MoveFlags.NONE);
        step(1f, 0f, MoveFlags.NONE);   // six ticks after the first
        assertTrue(legs().sprinting, "the second press, six ticks on");
    }

    @Test
    void aSecondPressSevenTicksOnIsAFirst() {
        step(1f, 0f, MoveFlags.NONE);
        steps(6, 0f, MoveFlags.NONE);
        step(1f, 0f, MoveFlags.NONE);
        assertFalse(legs().sprinting, "seven ticks on: vanilla's jumpTriggerTime ran out");
        steps(1, 0f, MoveFlags.NONE);
        step(1f, 0f, MoveFlags.NONE);
        assertTrue(legs().sprinting, "and it was the first press of the next double tap");
    }

    @Test
    void holdingWIsNotPressingItTwice() {
        steps(20, 1f, MoveFlags.NONE);
        assertFalse(legs().sprinting);
    }

    /** {@code if (flag1) sprintTriggerTime = 0}: sneak in the gap and the first press is forgotten. */
    @Test
    void sneakingBetweenThePressesForgetsTheFirst() {
        step(1f, 0f, MoveFlags.NONE);
        step(0f, 0f, MoveFlags.SNEAK);
        step(0f, 0f, MoveFlags.NONE);
        step(1f, 0f, MoveFlags.NONE);
        assertFalse(legs().sprinting);
    }

    /** The double tap wants the ground ({@code flag5}); the key does not. */
    @Test
    void theDoubleTapWantsTheGround() {
        state.modeId = MovementModes.FALLING;
        legs().grounded = false;
        ground.y = 30f;
        step(1f, 0f, MoveFlags.NONE);
        step(0f, 0f, MoveFlags.NONE);
        step(1f, 0f, MoveFlags.NONE);
        assertFalse(legs().sprinting, "tapped in the air");
        step(1f, 0f, MoveFlags.SPRINT);
        assertTrue(legs().sprinting, "but the key starts it anywhere out of the water");
    }

    @Test
    void notFedCrouchedUsingAnItemOrBlindItDoesNotStart() {
        env.fedEnoughToSprint = false;
        step(1f, 0f, MoveFlags.SPRINT);
        assertFalse(legs().sprinting, "three drumsticks or fewer");
        env.fedEnoughToSprint = true;

        step(1f, 0f, MoveFlags.SPRINT | MoveFlags.SNEAK);
        assertFalse(legs().sprinting, "crouched: a third of the push");

        env.usingItem = true;
        step(1f, 0f, MoveFlags.SPRINT);
        assertFalse(legs().sprinting, "using an item");
        env.usingItem = false;

        env.blind = true;
        step(1f, 0f, MoveFlags.SPRINT);
        assertFalse(legs().sprinting, "blind");
    }

    // ---- stopping ----

    @Test
    void itEndsWhenThePushForwardDoes() {
        step(1f, 0f, MoveFlags.SPRINT);
        step(0f, 1f, MoveFlags.SPRINT);
        assertFalse(legs().sprinting, "strafing is no forward push, key or not");

        step(1f, 0f, MoveFlags.SPRINT);
        step(-1f, 0f, MoveFlags.NONE);
        assertFalse(legs().sprinting, "nor is backing off");
    }

    @Test
    void goingHungryEndsIt() {
        step(1f, 0f, MoveFlags.SPRINT);
        env.fedEnoughToSprint = false;
        step(1f, 0f, MoveFlags.NONE);
        assertFalse(legs().sprinting);
    }

    /**
     * ⚠️ <b>Crouching does not end it</b> — vanilla scales the push by a third and asks only whether
     * any is left — and the two speeds multiply, as the attribute and the push do.
     */
    @Test
    void crouchingDoesNotEndItAndTheSpeedsMultiply() {
        step(1f, 0f, MoveFlags.SPRINT);
        step(1f, 0f, MoveFlags.SNEAK);
        assertTrue(legs().crouching);
        assertTrue(legs().sprinting);
        float walk = settings.characterMovement().maxSpeed;
        assertEquals(walk * 0.3f * 1.3f, new WalkingMode().maxSpeed(state, settings), 1e-4f);
    }

    /**
     * {@code horizontalCollision && !minorHorizontalCollision}: into a wall head-on ends it; along
     * one, pushed 4° into it, does not — {@code isHorizontalCollisionMinor}'s 8°.
     */
    @Test
    void aWallMetHeadOnEndsItAndOneBrushedAlongDoesNot() {
        ground.wallZ = 0f;
        // yaw −86°: forward is nearly +x, with 4° of it into the wall at z = 0
        step(1f, 0f, MoveFlags.SPRINT, -86f);
        assertTrue(ground.z <= 0f && legs().sprinting, "brushing along the wall");
        for (int i = 0; i < 10; i++) {
            step(1f, 0f, MoveFlags.NONE, -86f);
        }
        assertTrue(legs().sprinting, "still brushing along it");

        step(1f, 0f, MoveFlags.NONE, 0f);
        assertFalse(legs().sprinting, "and turned into it");
    }

    /** It starts under water and ends where the body surfaces ({@code isInWater() && !isUnderWater()}). */
    @Test
    void underWaterItStartsAndAtTheSurfaceItEnds() {
        env.fluidHeight = 2f;
        step(1f, 0f, MoveFlags.SPRINT);
        assertFalse(legs().sprinting, "in the water with the head out, it does not start");
        env.underWater = true;
        step(1f, 0f, MoveFlags.SPRINT);
        assertTrue(legs().sprinting, "under it, it does");
        env.underWater = false;
        step(1f, 0f, MoveFlags.NONE);
        assertFalse(legs().sprinting, "and surfacing ends it");
    }

    /** A sprinting hit — {@code Player.attack}'s {@code setSprinting(false)} — as the effect it arrives as. */
    @Test
    void theEffectStopsItPastTheRules() {
        step(1f, 0f, MoveFlags.SPRINT);
        assertTrue(SetSprintingEffect.of(false).apply(state, null));
        assertFalse(legs().sprinting);
        assertFalse(SetSprintingEffect.of(false).apply(state, null), "nothing to stop twice");
        assertFalse(SetSprintingEffect.of(true).apply(new MoveState(), null), "a body with no legs");
    }

    /**
     * ⚠️ The double tap is state a replay has to restore: a copy taken between the presses sprints on
     * the second press as the original does.
     */
    @Test
    void aDoubleTapSurvivesARollback() {
        step(1f, 0f, MoveFlags.NONE);
        step(0f, 0f, MoveFlags.NONE);
        MoveState restored = new MoveState();
        restored.copyFrom(state);
        step(1f, 0f, MoveFlags.NONE);
        assertTrue(legs().sprinting);

        state.copyFrom(restored);
        tick--;
        step(1f, 0f, MoveFlags.NONE);
        assertTrue(legs().sprinting, "replayed from the copy");
    }
}
