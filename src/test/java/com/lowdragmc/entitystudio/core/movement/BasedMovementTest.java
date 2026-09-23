package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The solver's half of based movement</b>: a body is carried — and turned — by what it stands on.
 *
 * <p>Finding the base is the runtime's job and {@code BasedMovementGameTest} holds it down against a
 * real boat. What lives here is the arithmetic, and in particular the one part of it that is easy to
 * write wrong and impossible to see: the carry is <b>one tick's displacement spent once</b>, not
 * something scaled by a slice.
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
                                 SharedSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /** A mode that keeps whatever speed the body already had — enough to see momentum turned. */
    private record Coasting(String id) implements MovementMode {

        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 SharedSettings settings, ProposedMove out) {
            out.velocity.set(state.velocity);
            out.delta.set(state.velocity).mul(input.dt);
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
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
                                 SharedSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings,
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

    /** One tick's worth of platform travel, which is what the component hands the solver. */
    private static MoveEnv carrying(float x, float y, float z) {
        MoveEnv env = new MoveEnv();
        env.baseCarry.set(x, y, z);
        return env;
    }

    /** ⭐ A standing body is moved by exactly one tick of its platform's travel. */
    @Test
    void theCarryReachesTheSweep() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(standing("test:still"), tick(), carrying(0.1f, 0f, 0f),
                SharedSettings.defaults(), table, world, new MoveSolver.Scratch());

        assertEquals(0.1f, world.asked.x, EPS, "one tick of the platform's travel");
        assertEquals(1, world.sweeps);
    }

    /**
     * ⚠️⚠️⚠️ <b>One tick's carry however the tick is divided.</b>
     *
     * <p>A mode that hands part of the tick to another makes the solver go round twice, and a slice's
     * dt is all the time that is <i>left</i> — so the slices' dts sum to <b>more</b> than the tick
     * (0.05 then 0.025 here). Anything spent per slice is therefore over-applied, and only on the
     * ticks something interesting happened: stepping off a ledge, entering water. That is the kind of
     * error that reads as a twitch and gets blamed on the animation.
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

        MoveSolver.step(standing("test:first"), tick(), carrying(0.1f, 0f, 0f),
                SharedSettings.defaults(), table, world, new MoveSolver.Scratch());

        assertEquals(2, world.sweeps, "the tick really was sliced in two");
        assertEquals(0.1f, world.asked.x, EPS,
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

        MoveSolver.step(state, tick(), carrying(0.1f, 0f, 0f), SharedSettings.defaults(), table,
                new Recording(), new MoveSolver.Scratch());

        assertEquals(0f, state.velocity.x, EPS, "the body is not moving under its own power");
        assertEquals(0f, state.horizontalSpeed(), EPS);
    }

    /** Nothing under the body is nothing added — the ordinary case, and it must cost nothing. */
    @Test
    void noBaseIsNoCarry() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(standing("test:still"), tick(), new MoveEnv(), SharedSettings.defaults(),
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
        SharedSettings settings = SharedSettings.defaults();
        settings.get(PlanarConstraintSettings.TYPE).constrainToPlane = true;
        settings.get(PlanarConstraintSettings.TYPE).planeConstraintNormal.set(0f, 0f, 1f);
        Recording world = new Recording();

        MoveSolver.step(standing("test:still"), tick(), carrying(0.1f, 0f, 0.15f), settings, table,
                world, new MoveSolver.Scratch());

        assertEquals(0.1f, world.asked.x, EPS, "carried along the plane");
        assertEquals(0f, world.asked.z, EPS, "and not across it");
    }

    // ---- the half a carried velocity could never express ----

    /**
     * ⭐⭐⭐ <b>A turning platform turns its rider.</b>
     *
     * <p>This is the whole reason based movement stopped being "sample the platform's velocity and
     * add it to the step": a velocity has no rotation in it, so a body on a boat that spun on the
     * spot was left facing wherever it started. Unreal composes the base's rotation delta onto the
     * component's quaternion in {@code ApplyMovementBaseChange}; here it is one turn applied to the
     * facing before anything else looks at it.
     */
    @Test
    void aTurningPlatformTurnsTheBody() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        MoveState state = standing("test:still");
        state.yaw = 30f;
        MoveEnv env = new MoveEnv();
        env.baseCarryYaw = 45f;
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turnBody = false;   // nothing else is steering, so the platform's turn is all of it

        MoveSolver.step(state, tick(), env, settings, table, new Recording(),
                new MoveSolver.Scratch());

        assertEquals(75f, state.yaw, 1e-3f, "the body went round with the platform");
    }

    /**
     * ⭐ <b>And turns its momentum with it.</b>
     *
     * <p>A rider walking across a turning boat keeps walking across the boat. Left alone, the
     * velocity is a world-space direction that no longer means what it meant when the mode computed
     * it, so the rider walks off the side — and does it smoothly enough to read as a physics bug
     * rather than as a missing rotation.
     */
    @Test
    void aTurningPlatformTurnsTheBodysVelocityWithIt() {
        ModeTable table = new ModeTable().put(new Coasting("test:still")).starting("test:still");
        MoveState state = standing("test:still");
        state.velocity.set(0f, 0f, 4f);   // walking along +Z
        MoveEnv env = new MoveEnv();
        env.baseCarryYaw = 90f;
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turnBody = false;

        MoveSolver.step(state, tick(), env, settings, table, new Recording(),
                new MoveSolver.Scratch());

        // Minecraft's yaw: +Z turned by 90° points along −X — see Orientation
        assertEquals(-4f, state.velocity.x, 1e-3f, "the walk turned with the deck");
        assertEquals(0f, state.velocity.z, 1e-3f);
        assertEquals(4f, state.horizontalSpeed(), 1e-3f, "and kept its speed");
    }

    /**
     * ⚠️ A platform that is not turning costs nothing and changes nothing — the ordinary case, and
     * the one where a stray rotation would be a body shivering on solid ground.
     */
    @Test
    void aPlatformThatIsNotTurningLeavesTheFacingAlone() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        MoveState state = standing("test:still");
        state.yaw = 30f;
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turnBody = false;

        MoveSolver.step(state, tick(), carrying(0.1f, 0f, 0f), settings, table, new Recording(),
                new MoveSolver.Scratch());

        assertEquals(30f, state.yaw, EPS);
    }

    /**
     * ⚠️⚠️ <b>The platform's turn happens once, not once per slice</b> — the same trap as the
     * displacement, on the axis nobody thinks to check. A tick sliced in two would otherwise spin
     * the rider twice as far.
     */
    @Test
    void theTurnIsOneTicksWorthHoweverTheTickIsSliced() {
        ModeTable table = new ModeTable()
                .put(new HalfWay("test:first", "test:second"))
                .put(new Still("test:second"))
                .starting("test:first");
        MoveState state = standing("test:first");
        MoveEnv env = new MoveEnv();
        env.baseCarryYaw = 20f;
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turnBody = false;
        Recording world = new Recording();

        MoveSolver.step(state, tick(), env, settings, table, world, new MoveSolver.Scratch());

        assertEquals(2, world.sweeps, "the tick really was sliced in two");
        assertEquals(20f, state.yaw, 1e-3f, "and the platform turned the body once");
    }

    /**
     * ⭐ <b>The state knows where the body ended up</b>, because every sweep goes through the
     * tracker. Without it the plane constraint below would be measuring a position a tick old.
     */
    @Test
    void theStateFollowsTheBodyThroughTheSweep() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        MoveState state = standing("test:still");
        state.setLocationWorld(100.0, 64.0, -7.0);

        MoveSolver.step(state, tick(), carrying(0.25f, 0f, 0.5f), SharedSettings.defaults(), table,
                new Recording(), new MoveSolver.Scratch());

        assertEquals(100.25, state.locationX(), 1e-4);
        assertEquals(-6.5, state.locationZ(), 1e-4);
    }

    /**
     * ⚠️⚠️⚠️ <b>What the sweep achieved, not what it was asked for.</b>
     *
     * <p>A body stopped by a wall, stepped up onto a slab or shoved out of a block it was standing
     * inside all moved by something other than the delta they were handed, and the state has to
     * agree with the world or the pull-back half of the plane constraint corrects toward a position
     * the body is not at.
     */
    @Test
    void theStateFollowsWhatTheWorldAllowed() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        MoveState state = standing("test:still");
        state.setLocationWorld(0.0, 64.0, 0.0);
        MoveExecutor wall = (delta, out) -> {
            out.reset();
            out.moved.set(delta.x * 0.25f, delta.y, delta.z);   // three quarters refused
            out.horizontalCollision = true;
        };

        MoveSolver.step(state, tick(), carrying(0.4f, 0f, 0f), SharedSettings.defaults(), table,
                wall, new MoveSolver.Scratch());

        assertEquals(0.1, state.locationX(), 1e-4, "only what the wall let through");
        assertTrue(state.locationX() < 0.4, "and not the whole request");
    }
}
