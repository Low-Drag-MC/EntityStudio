package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>The solver's half of based movement</b>: a body is carried by what it stands on.
 *
 * <p>Finding the base is the runtime's job and {@code BasedMovementGameTest} holds it down against a
 * real boat. What lives here is the arithmetic, and in particular the one part of it that is easy to
 * write wrong and impossible to see: the carry is a <b>velocity scaled by the slice</b>, not a
 * displacement added once per pass through the loop.
 */
class BasedMovementTest {

    private static final float DT = 1f / 20f;
    private static final float EPS = 1e-5f;

    /** Records what the solver asked the world to do, and grants it. */
    private static final class Recording implements MoveExecutor {

        final Vector3f asked = new Vector3f();
        int sweeps;

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            asked.add(delta);
            sweeps++;
        }
    }

    /** A mode that proposes nothing and sweeps whatever it was given. */
    private record Still(String id) implements MovementMode {

        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /** A mode that does half the tick and hands the rest to {@code other}. */
    private record HalfWay(String id, String other) implements MovementMode {

        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            proposed.requestMode(other, input.dt * 0.5f);
        }
    }

    private static MoveState standing(String mode) {
        MoveState state = new MoveState();
        state.modeId = mode;
        return state;
    }

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        return input;
    }

    private static MoveEnv carrying(float x, float y, float z) {
        MoveEnv env = new MoveEnv();
        env.baseVelocity.set(x, y, z);
        return env;
    }

    /** ⭐ A standing body is moved by exactly one tick of its platform's travel. */
    @Test
    void theCarryReachesTheSweep() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(standing("test:still"), tick(), carrying(2f, 0f, 0f),
                MoveSettings.defaults(), table, world, new MoveSolver.Scratch());

        assertEquals(2f * DT, world.asked.x, EPS, "one tick of the platform's travel");
        assertEquals(1, world.sweeps);
    }

    /**
     * ⚠️⚠️⚠️ <b>One tick's carry however the tick is divided.</b>
     *
     * <p>A mode that hands part of the tick to another makes the solver go round twice, and a slice's
     * dt is all the time that is <i>left</i> — so the slices' dts sum to <b>more</b> than the tick
     * (0.05 then 0.025 here). A carry applied per slice is therefore applied half as much again,
     * and only on the ticks something interesting happened: stepping off a ledge, entering water.
     * That is the kind of error that reads as a twitch and gets blamed on the animation.
     *
     * <p>This test was written expecting the per-slice form to be correct and caught it instead.
     */
    @Test
    void theCarryIsOneTicksWorthHoweverTheTickIsSliced() {
        ModeTable table = new ModeTable()
                .put(new HalfWay("test:first", "test:second"))
                .put(new Still("test:second"))
                .starting("test:first");
        Recording world = new Recording();

        MoveSolver.step(standing("test:first"), tick(), carrying(2f, 0f, 0f),
                MoveSettings.defaults(), table, world, new MoveSolver.Scratch());

        assertEquals(2, world.sweeps, "the tick really was sliced in two");
        assertEquals(2f * DT, world.asked.x, EPS,
                "and the two slices between them carry exactly one tick's worth");
    }

    /**
     * ⚠️⚠️⚠️ <b>Being carried is not moving.</b>
     *
     * <p>The body's own velocity is untouched, so stepping off a platform drops it where it was
     * rather than flinging it. Adding a velocity is the easier way to write this and is the wrong
     * one; Unreal leaves {@code Velocity} alone for the same reason.
     */
    @Test
    void theCarryIsNotAddedToTheBodysVelocity() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        MoveState state = standing("test:still");

        MoveSolver.step(state, tick(), carrying(2f, 0f, 0f), MoveSettings.defaults(), table,
                new Recording(), new MoveSolver.Scratch());

        assertEquals(0f, state.velocity.x, EPS, "the body is not moving under its own power");
        assertEquals(0f, state.horizontalSpeed(), EPS);
    }

    /** Nothing under the body is nothing added — the ordinary case, and it must cost nothing. */
    @Test
    void noBaseIsNoCarry() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(standing("test:still"), tick(), new MoveEnv(), MoveSettings.defaults(),
                table, world, new MoveSolver.Scratch());

        assertEquals(0f, world.asked.x, EPS);
        assertEquals(0f, world.asked.y, EPS);
        assertEquals(0f, world.asked.z, EPS);
    }

    /**
     * ⚠️ A plane constraint beats a platform: a constrained body carried off its plane would be a
     * plane something can push you out of, which is not one.
     */
    @Test
    void aConstrainedBodyIsNotCarriedOffItsPlane() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        MoveSettings settings = MoveSettings.defaults();
        settings.planarConstraint = true;
        settings.planarConstraintNormal.set(0f, 0f, 1f);
        Recording world = new Recording();

        MoveSolver.step(standing("test:still"), tick(), carrying(2f, 0f, 3f), settings, table,
                world, new MoveSolver.Scratch());

        assertEquals(2f * DT, world.asked.x, EPS, "carried along the plane");
        assertEquals(0f, world.asked.z, EPS, "and not across it");
    }
}
