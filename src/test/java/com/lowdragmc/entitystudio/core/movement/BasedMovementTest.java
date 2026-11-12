package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.settings.PlanarConstraintSettings;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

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
        final List<Vector3f> each = new ArrayList<>();
        int sweeps;

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            asked.add(delta);
            each.add(new Vector3f(delta));
            sweeps++;
        }
    }

    /** A mode that proposes nothing and sweeps whatever it was given. */
    private record Still(String id) implements MovementMode {

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /** A mode that keeps whatever speed the body already had — enough to see momentum turned. */
    private record Coasting(String id) implements MovementMode {

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            out.velocity.set(state.velocity);
            out.delta.set(state.velocity).mul(input.dt);
        }

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
                MoveExecutor.SweepResult scratch) {
            scratch.reset();
            executor.sweep(proposed.delta, scratch);
            state.velocity.set(proposed.velocity);
        }
    }

    /** A mode that does half the tick and hands the rest to {@code other}. */
    private record HalfWay(String id, String other) implements MovementMode {

        @Override
        public void generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {}

        @Override
        public void simulate(
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                ProposedMove proposed,
                MoveExecutor executor,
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

    /**
     * ⭐ A standing body is moved by exactly one tick of its platform's travel — in a sweep of its
     * own, before the mode's, as Unreal's based movement moves it ({@code ApplyMovementBaseChange}).
     */
    @Test
    void theCarryIsSweptOnItsOwnBeforeTheMode() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(
                standing("test:still"),
                tick(),
                carrying(0.1f, 0f, 0f),
                SharedSettings.defaults(),
                table,
                world,
                new MoveSolver.Scratch());

        assertEquals(2, world.sweeps, "the carry, then the mode");
        assertEquals(0.1f, world.each.get(0).x, EPS, "one tick of the platform's travel, first");
        assertEquals(0f, world.each.get(1).length(), EPS, "and none of it in the mode's step");
    }

    /**
     * ⚠️⚠️⚠️ <b>What a mode reads back as its own movement is its own.</b>
     *
     * <p>A rider walking one way on a deck travelling the other, brushing a wall: the walk reads what
     * it achieved back into its velocity whenever it touches something. With the deck's travel in
     * the same sweep, what it achieved was the deck's — the rider's velocity turned round and it
     * walked backwards across the deck with the key held forward.
     */
    @Test
    void aRiderBrushingAWallKeepsItsOwnWalk() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveInput input = tick();
        input.intent.set(0f, 0f, 1f); // forward, which is +Z at yaw 0
        MoveEnv env = carrying(0f, 0f, -0.3f); // a deck travelling the other way, six a second
        // a floor, and a wall running alongside: touched every tick, in the way of nothing
        MoveExecutor alongAWall = (delta, out) -> {
            out.reset();
            out.moved.set(delta.x, Math.max(delta.y, 0f), delta.z);
            out.onGround = true;
            out.verticalCollision = delta.y < 0f;
            out.horizontalCollision = true;
        };
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        for (int i = 0; i < 10; i++) {
            MoveSolver.step(state, input, env, SharedSettings.defaults(), Worlds.characterTable(), alongAWall, scratch);
        }

        assertTrue(state.velocity.z > 3f, "still walking forward across the deck: " + state.velocity.z);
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

        MoveSolver.step(
                standing("test:first"),
                tick(),
                carrying(0.1f, 0f, 0f),
                SharedSettings.defaults(),
                table,
                world,
                new MoveSolver.Scratch());

        assertEquals(3, world.sweeps, "the carry, then the tick's two slices");
        assertEquals(0.1f, world.asked.x, EPS, "and exactly one tick's worth of carry between them");
    }

    /**
     * ⚠️⚠️⚠️ <b>Being carried is not moving.</b>
     *
     * <p>While the body stands on the platform its velocity is its own — the speed it walks across
     * the deck — as Unreal's based movement keeps it ("keep same velocity"). What it takes when it
     * leaves is {@link MoveEnv#baseVelocity}: {@link #walkingOffAPlatformKeepsItsVelocity}.
     */
    @Test
    void theCarryIsNotAddedToTheBodysVelocity() {
        // ⚠️ A mode that keeps whatever velocity the body had, so anything put into it shows: one
        // that sets its own from nothing would wipe the evidence
        ModeTable table = new ModeTable().put(new Coasting("test:still")).starting("test:still");
        MoveState state = standing("test:still");

        MoveSolver.step(
                state,
                tick(),
                carrying(0.1f, 0f, 0f),
                SharedSettings.defaults(),
                table,
                new Recording(),
                new MoveSolver.Scratch());

        assertEquals(0f, state.velocity.x, EPS, "the body is not moving under its own power");
        assertEquals(0f, state.horizontalSpeed(), EPS);
    }

    /**
     * ⭐ <b>Walking off a moving platform keeps its velocity</b> — "so we carry momentum", Unreal's
     * walking ({@code WalkingMode.cpp:393-402}). It used to drop straight down beside a deck that
     * sailed on, which is the rule Unreal's comment is there to state the opposite of.
     */
    @Test
    void walkingOffAPlatformKeepsItsVelocity() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = carrying(0.3f, 0f, 0f);
        env.baseVelocity.set(6f, 0f, 0f);

        // nothing underfoot: the walk ends at the edge
        MoveSolver.step(
                state,
                tick(),
                env,
                SharedSettings.defaults(),
                Worlds.characterTable(),
                Worlds.NOWHERE,
                new MoveSolver.Scratch());

        assertEquals(MovementModes.FALLING, state.modeId, "it walked off");
        assertEquals(6f, state.velocity.x, 1e-3f, "and took the deck's velocity with it");
    }

    /** And a body that stays on it does not: standing still on a deck is standing still. */
    @Test
    void standingOnAPlatformDoesNotTakeItsVelocity() {
        MoveState state = Worlds.in(MovementModes.WALKING);
        MoveEnv env = carrying(0.3f, 0f, 0f);
        env.baseVelocity.set(6f, 0f, 0f);

        MoveSolver.step(
                state,
                tick(),
                env,
                SharedSettings.defaults(),
                Worlds.characterTable(),
                Worlds.FLOOR,
                new MoveSolver.Scratch());

        assertEquals(MovementModes.WALKING, state.modeId);
        assertEquals(0f, state.velocity.x, EPS);
    }

    /** Nothing under the body is nothing added — the ordinary case, and it must cost nothing. */
    @Test
    void noBaseIsNoCarry() {
        ModeTable table = new ModeTable().put(new Still("test:still")).starting("test:still");
        Recording world = new Recording();

        MoveSolver.step(
                standing("test:still"),
                tick(),
                new MoveEnv(),
                SharedSettings.defaults(),
                table,
                world,
                new MoveSolver.Scratch());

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

        MoveSolver.step(
                standing("test:still"),
                tick(),
                carrying(0.1f, 0f, 0.15f),
                settings,
                table,
                world,
                new MoveSolver.Scratch());

        assertEquals(0.1f, world.asked.x, EPS, "carried along the plane");
        assertEquals(0f, world.asked.z, EPS, "and not across it");
        assertEquals(
                0f,
                world.each.get(0).z,
                EPS,
                "not even for the length of the carry's own sweep, to be pulled back after it");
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
        // nothing asks for a facing, so the platform's turn is all of it

        MoveSolver.step(state, tick(), env, settings, table, new Recording(), new MoveSolver.Scratch());

        assertEquals(75f, state.yaw, 1e-3f, "the body went round with the platform");
    }

    /**
     * ⚠️ <b>But not its momentum.</b> Unreal turns the component with its base and keeps the world
     * velocity ("keep same velocity", {@code BasedMovementUtils.cpp:519-524}); turning the velocity
     * too was ours. A rider walking across a turning deck is walked by its own input, which already
     * points where it means to go.
     */
    @Test
    void aTurningPlatformLeavesTheBodysVelocityAlone() {
        ModeTable table = new ModeTable().put(new Coasting("test:still")).starting("test:still");
        MoveState state = standing("test:still");
        state.velocity.set(0f, 0f, 4f); // walking along +Z
        MoveEnv env = new MoveEnv();
        env.baseCarryYaw = 90f;
        SharedSettings settings = SharedSettings.defaults();

        MoveSolver.step(state, tick(), env, settings, table, new Recording(), new MoveSolver.Scratch());

        assertEquals(90f, state.yaw, 1e-3f, "the body turned with the deck");
        assertEquals(0f, state.velocity.x, 1e-3f, "and its velocity did not");
        assertEquals(4f, state.velocity.z, 1e-3f);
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

        MoveSolver.step(
                state, tick(), carrying(0.1f, 0f, 0f), settings, table, new Recording(), new MoveSolver.Scratch());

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

        MoveSolver.step(
                state,
                tick(),
                carrying(0.25f, 0f, 0.5f),
                SharedSettings.defaults(),
                table,
                new Recording(),
                new MoveSolver.Scratch());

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
            out.moved.set(delta.x * 0.25f, delta.y, delta.z); // three quarters refused
            out.horizontalCollision = true;
        };

        MoveSolver.step(
                state,
                tick(),
                carrying(0.4f, 0f, 0f),
                SharedSettings.defaults(),
                table,
                wall,
                new MoveSolver.Scratch());

        assertEquals(0.1, state.locationX(), 1e-4, "only what the wall let through");
        assertTrue(state.locationX() < 0.4, "and not the whole request");
    }
}
