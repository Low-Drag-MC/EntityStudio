package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.instant.InstantMoveEffect;
import com.lowdragmc.entitystudio.core.movement.instant.SetGravityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.SetUpDirectionEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Gravity and up (doc 43) — Unreal's rules for resolving them ({@code UMoverComponent::GetGravityAcceleration},
 * {@code SetUpDirectionOverride}, {@code GetUpDirection}), kept in the state so they are replayed, saved and sent,
 * and changed by an instant effect.
 */
class GravityTest {

    private static final float G = MoveEnv.VANILLA_GRAVITY;

    private static void assertVec(float x, float y, float z, Vector3f actual, String message) {
        assertEquals(x, actual.x, 1e-6f, message + " x: " + actual);
        assertEquals(y, actual.y, 1e-6f, message + " y: " + actual);
        assertEquals(z, actual.z, 1e-6f, message + " z: " + actual);
    }

    // ---- Unreal's rules ----

    /** Nothing overridden: the world's pull, straight down, and the world's up. */
    @Test
    void byDefaultItIsTheWorlds() {
        GravityOverrides overrides = new GravityOverrides();
        assertVec(0f, -G, 0f, overrides.gravityAcceleration(G, new Vector3f()), "gravity");
        assertVec(0f, 1f, 0f, overrides.upDirection(new Vector3f()), "up");
    }

    /**
     * A world that pulls upward — vanilla's {@code GRAVITY} attribute may be negative — lifts the body; it does not
     * turn it over. Up was once worked out from the signed pull, so such a body stood on its head, and its pull
     * along its new down had the same sign: it fell.
     */
    @Test
    void aWorldPullingUpwardLiftsTheBodyTheRightWayUp() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        MoveEnv env = new MoveEnv();
        env.gravity = -G;
        env.descentGravity = -G;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;

        MoveSolver.step(
                state,
                input,
                env,
                SharedSettings.defaults(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                new MoveSolver.Scratch());

        assertVec(0f, 1f, 0f, env.up, "the right way up");
        assertTrue(state.velocity.y > 0f, "and lifted: " + state.velocity);
    }

    /** A gravity too large to square still has a direction: up is not the zero vector. */
    @Test
    void aHugeGravityStillHasAnUp() {
        assertVec(0f, 1f, 0f, MovementUtils.upFromGravity(new Vector3f(0f, -3e20f, 0f), new Vector3f()), "up");
        assertVec(
                -1f,
                0f,
                0f,
                MovementUtils.upFromGravity(new Vector3f(Float.MAX_VALUE, 0f, 0f), new Vector3f()),
                "sideways too");
    }

    /** Gravity alone turns up with it: up is away from gravity. */
    @Test
    void upIsAwayFromGravity() {
        GravityOverrides overrides = new GravityOverrides();
        overrides.setGravity(true, new Vector3f(5f, 0f, 0f));
        assertVec(5f, 0f, 0f, overrides.gravityAcceleration(G, new Vector3f()), "gravity");
        assertVec(-1f, 0f, 0f, overrides.upDirection(new Vector3f()), "up");
    }

    /** An up override wins over the up gravity implies, and is normalised. */
    @Test
    void anUpOverrideWins() {
        GravityOverrides overrides = new GravityOverrides();
        overrides.setGravity(true, new Vector3f(5f, 0f, 0f));
        overrides.setUp(true, new Vector3f(0f, 0f, 2f));
        assertVec(0f, 0f, 1f, overrides.upDirection(new Vector3f()), "up");
        assertVec(5f, 0f, 0f, overrides.gravityAcceleration(G, new Vector3f()), "and gravity is left alone");
    }

    /** Zero gravity is a real override — no gravity — and up falls back to the world's, never zero. */
    @Test
    void zeroGravityIsAnOverrideAndUpIsNeverZero() {
        GravityOverrides overrides = new GravityOverrides();
        overrides.setGravity(true, new Vector3f());
        assertVec(0f, 0f, 0f, overrides.gravityAcceleration(G, new Vector3f()), "gravity");
        assertVec(0f, 1f, 0f, overrides.upDirection(new Vector3f()), "up");
    }

    /** A zero up has no direction and turns the override off — Unreal logs and does the same. */
    @Test
    void aZeroUpTurnsTheOverrideOff() {
        GravityOverrides overrides = new GravityOverrides();
        overrides.setUp(true, new Vector3f(0f, 0f, 1f));
        overrides.setUp(true, new Vector3f());
        assertFalse(overrides.hasUp());
        assertVec(0f, 1f, 0f, overrides.upDirection(new Vector3f()), "up");
    }

    /** Off, and back to the world. */
    @Test
    void clearingGoesBackToTheWorld() {
        GravityOverrides overrides = new GravityOverrides();
        overrides.setGravity(true, new Vector3f(0f, 9f, 0f));
        assertTrue(overrides.setGravity(false, new Vector3f()));
        assertVec(0f, -G, 0f, overrides.gravityAcceleration(G, new Vector3f()), "gravity");
        assertFalse(overrides.setGravity(false, new Vector3f()), "and clearing twice changes nothing");
    }

    /** It can arrive on a packet: a NaN here would be a NaN in every position after it. */
    @Test
    void nothingNonFiniteIsTaken() {
        GravityOverrides overrides = new GravityOverrides();
        assertFalse(overrides.setGravity(true, new Vector3f(Float.NaN, 0f, 0f)));
        assertFalse(overrides.setUp(true, new Vector3f(0f, Float.POSITIVE_INFINITY, 0f)));
        assertFalse(overrides.hasGravity());
        assertFalse(overrides.hasUp());
    }

    // ---- the rotation between the two ----

    /** World to gravity takes the world's up onto the body's, for any up — straight down included. */
    @Test
    void worldToGravityTakesUpOntoUp() {
        float[][] ups = {{0, 1, 0}, {1, 0, 0}, {0, 0, -1}, {0, -1, 0}, {0.001f, -1f, 0f}, {1, 1, 1}};
        for (float[] u : ups) {
            Vector3f up = new Vector3f(u[0], u[1], u[2]).normalize();
            Quaternionf w2g = MovementUtils.worldToGravity(up, new Quaternionf());
            Vector3f mapped = w2g.transform(new Vector3f(0f, 1f, 0f));
            assertVec(up.x, up.y, up.z, mapped, "up " + up);
        }
    }

    // ---- in the state ----

    /** Replayed, saved and sent: through the real schema and back, and a difference is a difference. */
    @Test
    void itTravelsWithTheState() {
        MoveState state = new MoveState();
        state.gravity.setGravity(true, new Vector3f(0f, 0f, -20f));
        state.gravity.setUp(true, new Vector3f(1f, 1f, 0f));

        ESStateSchema<MoveState> schema = MoveState.schema(List.of());
        ESStateBytes out = new ESStateBytes(64);
        schema.write(state, schema.allMask(), out);
        MoveState decoded = new MoveState();
        schema.read(decoded, schema.allMask(), ESStateBytes.reading(out.toByteArray()));

        assertTrue(decoded.matches(state));
        assertVec(0f, 0f, -20f, decoded.gravity.gravityAcceleration(G, new Vector3f()), "gravity");
        assertFalse(new MoveState().matches(state), "and a state without it is not the same state");

        MoveState copy = new MoveState();
        copy.copyFrom(state);
        assertTrue(copy.matches(state), "a snapshot keeps it");

        // both overriding, to different things: a replay that flipped gravity the other way is
        // not the same replay
        copy.gravity.setGravity(true, new Vector3f(0f, 0f, 20f));
        assertFalse(copy.matches(state), "a different gravity");
        copy.copyFrom(state);
        copy.gravity.setUp(true, new Vector3f(0f, 0f, 1f));
        assertFalse(copy.matches(state), "a different up");
    }

    // ---- changed by an effect ----

    /** The two effects write it, and say whether anything changed. */
    @Test
    void theEffectsWriteIt() {
        MoveState state = new MoveState();
        assertTrue(SetGravityEffect.of(3f, 0f, 0f).apply(state, null));
        assertFalse(SetGravityEffect.of(3f, 0f, 0f).apply(state, null), "the same again changes nothing");
        assertTrue(SetUpDirectionEffect.of(0f, 0f, 5f).apply(state, null));
        assertVec(0f, 0f, 1f, state.gravity.upDirection(new Vector3f()), "up");

        assertTrue(SetGravityEffect.cleared().apply(state, null));
        assertTrue(SetUpDirectionEffect.cleared().apply(state, null));
        assertTrue(state.gravity.matches(new GravityOverrides()));
    }

    /** They cross the wire — a predicting client's request carries them — and copy deeply. */
    @Test
    void theEffectsCrossTheWire() {
        SetGravityEffect sent = SetGravityEffect.of(1f, -2f, 3f);
        ESStateBytes out = new ESStateBytes(32);
        sent.write(out);
        SetGravityEffect received = new SetGravityEffect();
        received.read(ESStateBytes.reading(out.toByteArray()));
        assertTrue(received.override);
        assertVec(1f, -2f, 3f, received.gravity, "gravity");

        InstantMoveEffect copy = sent.copy();
        sent.gravity.set(9f, 9f, 9f);
        assertVec(1f, -2f, 3f, ((SetGravityEffect) copy).gravity, "a copy is its own");
    }

    // ---- resolved for the step ----

    /**
     * The solver resolves up from the state before anything asks, and the mixer takes it: a move that overrides
     * everything but the vertical keeps the mode's velocity along this up.
     */
    @Test
    void theStepResolvesUpAndTheMixerKeepsVerticalAlongIt() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.velocity.set(0f, -4f, 0f);
        state.gravity.setUp(true, new Vector3f(1f, 0f, 0f));
        state.layered.add(
                LinearVelocityMove.push(new Vector3f(0f, 0f, 5f), 1f, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY));
        MoveEnv env = new MoveEnv();
        MoveInput input = new MoveInput();
        input.dt = 0.05f;

        MoveSolver.step(
                state,
                input,
                env,
                SharedSettings.defaults(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                new MoveSolver.Scratch());

        assertVec(1f, 0f, 0f, env.up, "resolved");
        // "vertical" is x now: the falling mode's pull along world y is not kept, the move's y is
        assertEquals(0f, state.velocity.y, 1e-4f, "y came from the move, not the fall: " + state.velocity);
        assertEquals(5f, state.velocity.z, 1e-4f);
    }
}
