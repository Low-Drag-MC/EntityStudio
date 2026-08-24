package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The vanilla behaviours that are <b>not</b> modes: slow falling, levitation, the speed attribute
 * and dolphin's grace.
 *
 * <p>Each of them is one number on {@link MoveEnv} and one line in a mode that has existed all
 * along, and that is the whole point — a body wearing a mover was missing them not because they are
 * hard but because nothing sampled them. The sampling is Minecraft's business and is checked by a
 * GameTest; what is checked here is that a mode does the right thing with the number.
 */
class MoveEffectsTest {

    /**
     * Slow falling is a cap on the way <b>down</b> only.
     *
     * <p>Vanilla evaluates {@code getDeltaMovement().y <= 0} once, at the top of {@code travel}, and
     * only then clamps gravity — so a body under the effect still jumps to its full height and only
     * the descent is gentle. Applied as a plain gravity multiplier instead, the same potion would
     * turn every jump into a moon jump, which is a different (and much sillier) game.
     */
    @Test
    void slowFallingSlowsTheDescentAndLeavesTheClimbAlone() {
        MoveEnv slow = new MoveEnv();
        slow.descentGravity = 0.01f * 20f * 20f;

        MoveState rising = Worlds.in(MovementModes.FALLING);
        rising.velocity.y = 8.4f;
        Worlds.run(rising, new MoveInput(), slow, Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertEquals(8.4f - MoveEnv.VANILLA_GRAVITY / 20f, rising.velocity.y, 1e-3f,
                "on the way up it is ordinary gravity");

        MoveState sinking = Worlds.in(MovementModes.FALLING);
        sinking.velocity.y = -1f;
        Worlds.run(sinking, new MoveInput(), slow, Worlds.characterTable(), Worlds.NOWHERE, 1);
        assertEquals(-1f - 0.2f, sinking.velocity.y, 1e-3f, "and a twentieth of it on the way down");
    }

    /** And after a few seconds the difference is the whole reason people drink it. */
    @Test
    void slowFallingIsSurvivable() {
        MoveEnv slow = new MoveEnv();
        slow.descentGravity = 0.01f * 20f * 20f;

        MoveState gentle = Worlds.in(MovementModes.FALLING);
        Vector3f drifted = Worlds.run(gentle, new MoveInput(), slow, Worlds.characterTable(),
                Worlds.NOWHERE, 60);

        MoveState plain = Worlds.in(MovementModes.FALLING);
        Vector3f fell = Worlds.run(plain, new MoveInput(), new MoveEnv(), Worlds.characterTable(),
                Worlds.NOWHERE, 60);

        assertTrue(drifted.y > fell.y * 0.2f,
                "three seconds: drifting " + drifted.y + " against falling " + fell.y);
    }

    /**
     * Levitation <b>replaces</b> gravity rather than fighting it.
     *
     * <p>Vanilla's is an {@code else if} on the same chain, which is why a levitating body rises at
     * exactly the effect's speed instead of at the difference between two accelerations. One block
     * per second per level.
     */
    @Test
    void levitationLiftsAtItsOwnSpeedRatherThanFightingGravity() {
        MoveEnv env = new MoveEnv();
        env.levitating = true;
        env.levitationSpeed = 2f;   // amplifier 1

        MoveState state = Worlds.in(MovementModes.FALLING);
        Worlds.run(state, new MoveInput(), env, Worlds.characterTable(), Worlds.NOWHERE, 60);

        assertEquals(2f, state.velocity.y, 0.05f);
    }

    /** Including from terminal velocity, which is what stepping into a shulker's shot looks like. */
    @Test
    void levitationCatchesABodyThatWasAlreadyFalling() {
        MoveEnv env = new MoveEnv();
        env.levitating = true;
        env.levitationSpeed = 1f;

        MoveState state = Worlds.in(MovementModes.FALLING);
        state.velocity.y = -50f;
        Worlds.run(state, new MoveInput(), env, Worlds.characterTable(), Worlds.NOWHERE, 60);

        assertEquals(1f, state.velocity.y, 0.05f);
    }

    /**
     * <b>A potion of Swiftness makes a driven body walk faster.</b>
     *
     * <p>Before this, {@code MoveEnv} carried the movement-speed attribute in a field called
     * {@code maxSpeed} that <b>nothing read</b> — sampled from the entity every tick, converted to
     * blocks per second, and dropped. Every speed and slowness effect in the game did nothing at all
     * to anything wearing a mover, silently, and the field being present is exactly what made it
     * look handled.
     */
    @Test
    void theSpeedAttributeScalesTheWalk() {
        MoveEnv hasted = new MoveEnv();
        hasted.speedFactor = 1.2f;

        MoveState quick = Worlds.in(MovementModes.WALKING);
        Worlds.run(quick, forward(), hasted, Worlds.characterTable(), Worlds.FLOOR, 40);

        MoveState ordinary = Worlds.in(MovementModes.WALKING);
        Worlds.run(ordinary, forward(), new MoveEnv(), Worlds.characterTable(), Worlds.FLOOR, 40);

        assertEquals(ordinary.horizontalSpeed() * 1.2f, quick.horizontalSpeed(), 0.02f);
    }

    /** And the air keeps the same ceiling, so a hasted jump does not brake at the top of its arc. */
    @Test
    void theSpeedAttributeScalesTheAirToo() {
        MoveEnv hasted = new MoveEnv();
        hasted.speedFactor = 1.2f;

        MoveState state = Worlds.in(MovementModes.FALLING);
        state.velocity.set(0f, 0f, 4.317f * 1.2f);
        Worlds.run(state, forward(), hasted, Worlds.characterTable(), Worlds.NOWHERE, 20);

        assertEquals(4.317f * 1.2f, state.velocity.z, 0.05f,
                "air control should be steering toward the same ceiling, not braking to 4.317");
    }

    /**
     * Dolphin's grace is five times the swim speed, which is the number it is famous for.
     *
     * <p>It reaches the mode as a factor rather than as a drag because {@code SwimmingMode} models
     * water as an approach to a target speed. The 5 is not invented: it is the ratio of the two
     * terminal speeds vanilla's own drag chain settles at, {@code (1 − 0.8) / (1 − 0.96)}.
     */
    @Test
    void dolphinsGraceIsFiveTimesTheSwim() {
        MoveEnv blessed = Worlds.deepWater();
        blessed.swimSpeedFactor = 5f;

        MoveState fast = Worlds.in(MovementModes.SWIMMING);
        Worlds.run(fast, forward(), blessed, Worlds.characterTable(), Worlds.NOWHERE, 200);

        MoveState plain = Worlds.in(MovementModes.SWIMMING);
        Worlds.run(plain, forward(), Worlds.deepWater(), Worlds.characterTable(), Worlds.NOWHERE, 200);

        assertEquals(plain.horizontalSpeed() * 5f, fast.horizontalSpeed(), 0.1f);
    }

    private static MoveInput forward() {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        return input;
    }
}
