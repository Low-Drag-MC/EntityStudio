package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>The modes run in the body's frame</b> (doc 43, R9.3): the solver turns the velocity and the
 * stick so that the body's up is +y, every mode does its arithmetic as it always has, and what it
 * proposes is swept back in the world — so a body pulled sideways falls sideways, with no mode
 * knowing gravity can turn.
 */
class GravityModesTest {

    private static final float DT = 0.05f;

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        return input;
    }

    private static void step(MoveState state, MoveInput input, MoveEnv env, MoveExecutor world) {
        MoveSolver.step(
                state, input, env, SharedSettings.defaults(), Worlds.characterTable(), world, new MoveSolver.Scratch());
    }

    /** ⭐ Pulled toward +x, a falling body falls toward +x — by exactly what it falls down by otherwise. */
    @Test
    void aBodyPulledSidewaysFallsSideways() {
        MoveState down = Worlds.in(MovementModes.FALLING);
        step(down, tick(), new MoveEnv(), Worlds.NOWHERE);
        float fell = -down.velocity.y;
        assertTrue(fell > 1f, "falls at all: " + down.velocity);

        MoveState sideways = Worlds.in(MovementModes.FALLING);
        sideways.gravity.setGravity(true, new Vector3f(MoveEnv.VANILLA_GRAVITY, 0f, 0f));
        step(sideways, tick(), new MoveEnv(), Worlds.NOWHERE);

        assertEquals(fell, sideways.velocity.x, fell * 1e-5f, "toward +x: " + sideways.velocity);
        assertEquals(0f, sideways.velocity.y, 1e-5f);
        assertEquals(0f, sideways.velocity.z, 1e-5f);
    }

    /** What it proposes is swept in the world: the executor is asked to move along the pull. */
    @Test
    void whatIsProposedIsSweptInTheWorld() {
        List<Vector3f> asked = new ArrayList<>();
        MoveExecutor recording = (delta, out) -> {
            asked.add(new Vector3f(delta));
            out.reset();
            out.moved.set(delta);
        };
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setGravity(true, new Vector3f(0f, 0f, -MoveEnv.VANILLA_GRAVITY));
        state.velocity.set(0f, 0f, -2f); // already falling toward -z, in the world

        step(state, tick(), new MoveEnv(), recording);

        Vector3f delta = asked.get(0);
        assertTrue(delta.z < -0.09f, "moved toward -z: " + delta);
        assertEquals(0f, delta.x, 1e-5f);
        assertEquals(0f, delta.y, 1e-5f);
    }

    /** Steering in the air is in the body's ground plane: on the +z wall, pushing world +y steers +y. */
    @Test
    void steeringIsInTheBodysGround() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setGravity(true, new Vector3f(0f, 0f, -MoveEnv.VANILLA_GRAVITY));
        MoveInput input = tick();
        input.intent.set(0f, 1f, 0f);

        step(state, input, new MoveEnv(), Worlds.NOWHERE);

        assertTrue(state.velocity.y > 0f, "steered along the wall: " + state.velocity);
        assertTrue(state.velocity.z < 0f, "and fell into it: " + state.velocity);
        assertEquals(0f, state.velocity.x, 1e-5f);
    }

    /** A jump goes along the body's up — Unreal's formula — and keeps the rest of the velocity. */
    @Test
    void aJumpGoesUpTheBodysUp() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setUp(true, new Vector3f(1f, 0f, 0f));
        state.velocity.set(-3f, 2f, 5f);

        JumpImpulseEffect.of(7f).apply(state, null);

        assertEquals(7f, state.velocity.x, 1e-5f, "along up");
        assertEquals(2f, state.velocity.y, 1e-5f, "the rest kept");
        assertEquals(5f, state.velocity.z, 1e-5f);
    }

    /**
     * A world-space push stays a world-space push through the body's frame — pushed along world y
     * on the +z wall, where the body's frame has y and z swapped round.
     */
    @Test
    void aWorldPushIsAWorldPush() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setUp(true, new Vector3f(0f, 0f, 1f));
        state.layered.add(LinearVelocityMove.push(new Vector3f(0f, 4f, 0f), 1f, MoveMixMode.OVERRIDE_VELOCITY));

        step(state, tick(), new MoveEnv(), Worlds.NOWHERE);

        assertEquals(0f, state.velocity.x, 1e-5f, "as pushed: " + state.velocity);
        assertEquals(4f, state.velocity.y, 1e-5f);
        assertEquals(0f, state.velocity.z, 1e-5f);
    }

    /**
     * A dash that commits to the facing on its first tick commits to the body's facing: on the +z
     * wall, yaw 0 is down the wall, and so is the dash — in the world, from then on.
     */
    @Test
    void aDashOnAWallGoesTheBodysWay() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setUp(true, new Vector3f(0f, 0f, 1f));
        LinearVelocityMove dash = LinearVelocityMove.push(new Vector3f(0f, 0f, 6f), 1f, MoveMixMode.OVERRIDE_VELOCITY);
        dash.space = LinearVelocityMove.Space.START_RELATIVE;
        state.layered.add(dash);

        step(state, tick(), new MoveEnv(), Worlds.NOWHERE);

        assertEquals(-6f, state.velocity.y, 1e-4f, "down the wall: " + state.velocity);
        assertEquals(0f, state.velocity.z, 1e-4f);
    }

    /** A platform's carry is a world displacement, and is swept as one. */
    @Test
    void aCarryIsSweptInTheWorld() {
        List<Vector3f> asked = new ArrayList<>();
        MoveExecutor recording = (delta, out) -> {
            asked.add(new Vector3f(delta));
            out.reset();
            out.moved.set(delta);
        };
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setUp(true, new Vector3f(0f, 0f, 1f));
        MoveEnv env = new MoveEnv();
        env.baseCarry.set(0f, 1f, 0f);

        step(state, tick(), env, recording);

        assertTrue(asked.get(0).y > 0.99f, "carried along world y: " + asked.get(0));
    }

    /** The last word on a proposal is had in the world, as Unreal hands it over. */
    @Test
    void theLastWordIsHadInTheWorld() {
        List<Vector3f> seen = new ArrayList<>();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        scratch.processGeneratedMovement = (state, input, proposed) -> seen.add(new Vector3f(proposed.velocity));
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setGravity(true, new Vector3f(MoveEnv.VANILLA_GRAVITY, 0f, 0f));

        MoveSolver.step(
                state,
                tick(),
                new MoveEnv(),
                SharedSettings.defaults(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                scratch);

        assertTrue(seen.get(0).x > 1f, "falling toward +x, as the world sees it: " + seen.get(0));
        assertEquals(0f, seen.get(0).y, 1e-5f);
    }

    /**
     * What the sweep achieved is turned into the body's frame too: a body steering along a wall
     * that is only let halfway takes the half it got, along the wall.
     */
    @Test
    void whatMovedIsTheBodys() {
        MoveExecutor halfway = (delta, out) -> {
            out.reset();
            out.moved.set(delta).mul(0.5f);
            out.horizontalCollision = true;
        };
        MoveState free = Worlds.in(MovementModes.FALLING);
        free.gravity.setGravity(true, new Vector3f(0f, 0f, -MoveEnv.VANILLA_GRAVITY));
        free.velocity.set(0f, 4f, 0f); // along the +z wall, in the world
        MoveState state = free.copy();

        step(free, tick(), new MoveEnv(), Worlds.NOWHERE);
        step(state, tick(), new MoveEnv(), halfway);

        assertEquals(
                free.velocity.y / 2f,
                state.velocity.y,
                1e-4f,
                "kept the half it got, along the wall: " + state.velocity + " against " + free.velocity);
    }

    /** Slow falling caps the descent along the body's up, whatever pulls it. */
    @Test
    void slowFallingCapsTheDescentAlongUp() {
        MoveEnv env = new MoveEnv();
        env.descentGravity = 4f; // slow falling
        GravityOverrides overrides = new GravityOverrides();
        overrides.setGravity(true, new Vector3f(50f, 0f, 0f));
        env.resolveGravity(overrides);

        assertEquals(4f, env.gravityFor(-1f), 1e-6f, "descending: capped");
        assertEquals(50f, env.gravityFor(1f), 1e-6f, "rising: the whole pull");

        env.descentGravity = env.gravity; // no slow falling
        env.resolveGravity(overrides);
        assertEquals(50f, env.gravityFor(-1f), 1e-6f);
    }

    /**
     * An up that is not the gravity's keeps only the part of the gravity along it — Unreal's
     * {@code VelocityWithGravity.Dot(UpDirection)} ({@code FallingMode.cpp:119-141}), which sets the
     * vertical from that dot product and drops the rest.
     */
    @Test
    void anUpAcrossTheGravityKeepsOnlyItsPartAlongUp() {
        MoveEnv env = new MoveEnv();
        GravityOverrides overrides = new GravityOverrides();
        overrides.setUp(true, new Vector3f(1f, 1f, 0f)); // leaning 45° off the world's pull
        env.resolveGravity(overrides);

        float along = MoveEnv.VANILLA_GRAVITY / (float) Math.sqrt(2.0);
        assertEquals(along, env.gravityFor(1f), 1e-5f);
        assertEquals(along, env.gravityFor(-1f), 1e-5f);
    }

    /** ⭐ Stood on the +x wall with the world's gravity, nothing pulls along the body's up: it floats. */
    @Test
    void aBodyWhoseUpIsAcrossTheGravityFloats() {
        MoveState state = Worlds.in(MovementModes.FALLING);
        state.gravity.setUp(true, new Vector3f(1f, 0f, 0f));

        step(state, tick(), new MoveEnv(), Worlds.NOWHERE);

        assertEquals(0f, state.velocity.x, 1e-5f, "not along its own down: " + state.velocity);
        assertEquals(0f, state.velocity.y, 1e-5f, "nor the world's, which is across its up");
        assertEquals(0f, state.velocity.z, 1e-5f);
    }

    /** Nothing overridden, nothing turns: the arithmetic is the world's, to the bit. */
    @Test
    void withTheWorldsUpNothingTurns() {
        MoveEnv env = new MoveEnv();
        env.gravity = 17f;
        env.descentGravity = 17f;
        env.resolveGravity(new GravityOverrides());
        assertEquals(17f, env.gravityFor(-1f), 0f);
        assertEquals(17f, env.gravityFor(1f), 0f);
    }
}
