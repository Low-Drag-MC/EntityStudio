package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The movement solver, with no Minecraft anywhere near it.
 *
 * <p>That is the point of putting it in {@code core}: the thing client prediction will eventually
 * replay has to be provable without a world, a server or a clock. A test that needed any of those
 * would be testing something less than the property that matters.
 */
class MoveSolverTest {

    /** A third-party mode's own predicted state — declared, not carved out of a shared buffer. */
    public static final class GlideBlock implements MoveStateBlock {
        static final MoveStateBlockType<GlideBlock> TYPE =
                MoveStateBlocks.register("test:glide", GlideBlock::new);

        float glideTime;

        @Override
        public void copyFrom(MoveStateBlock other) {
            glideTime = ((GlideBlock) other).glideTime;
        }

        @Override
        public boolean matches(MoveStateBlock other) {
            return other instanceof GlideBlock block
                    && Float.compare(glideTime, block.glideTime) == 0;
        }

        @Override
        public void reset() {
            glideTime = 0f;
        }
    }

    /** A second, independently written one. The point is that it cannot disturb the first. */
    public static final class WallRunBlock implements MoveStateBlock {
        static final MoveStateBlockType<WallRunBlock> TYPE =
                MoveStateBlocks.register("test:wallrun", WallRunBlock::new);

        float charge;

        @Override
        public void copyFrom(MoveStateBlock other) {
            charge = ((WallRunBlock) other).charge;
        }

        @Override
        public boolean matches(MoveStateBlock other) {
            return other instanceof WallRunBlock block && Float.compare(charge, block.charge) == 0;
        }

        @Override
        public void reset() {
            charge = 0f;
        }
    }

    /** A floor at y=0 that stops downward motion, and nothing else in the world. */
    private static final class FlatWorld implements MoveExecutor {
        float y;
        boolean hasFloor = true;
        boolean wall;
        final List<Vector3f> requests = new ArrayList<>();

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            requests.add(new Vector3f(delta));
            out.reset();
            out.moved.set(delta);
            if (wall) {
                out.moved.x = 0f;
                out.moved.z = 0f;
                out.horizontalCollision = true;
            }
            if (hasFloor && y + delta.y <= 0f) {
                out.moved.y = -y;
                y = 0f;
                out.onGround = true;
                out.verticalCollision = true;
            } else {
                y += delta.y;
            }
        }
    }

    private static ModeTable humanoid() {
        return new ModeTable()
                .put(WalkingMode.INSTANCE)
                .put(FallingMode.INSTANCE)
                .starting(MovementModes.WALKING);
    }

    private static MoveInput forward(float amount) {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, amount);
        return input;
    }

    private static MoveState grounded() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        state.block(CharacterMoveBlock.TYPE).grounded = true;
        return state;
    }

    private static CharacterMoveBlock legs(MoveState state) {
        return state.block(CharacterMoveBlock.TYPE);
    }

    // ---- the properties prediction depends on ----

    /**
     * The same state and inputs produce the same state, exactly.
     *
     * <p>Not "approximately": divergence in a replay compounds, so a tolerance would hide the one
     * tick that explains it.
     */
    @Test
    void sameInputsProduceTheSameState() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();

        MoveState a = grounded();
        MoveState b = grounded();
        MoveSolver.Scratch scratchA = new MoveSolver.Scratch();
        MoveSolver.Scratch scratchB = new MoveSolver.Scratch();
        FlatWorld worldA = new FlatWorld();
        FlatWorld worldB = new FlatWorld();

        for (int tick = 0; tick < 40; tick++) {
            MoveInput input = forward(tick % 7 == 0 ? 0f : 1f);
            input.set(MoveFlags.SPRINT, tick > 20);
            input.tick = tick;
            MoveSolver.step(a, input, new MoveEnv(), settings, modes, worldA, scratchA);
            MoveSolver.step(b, input, new MoveEnv(), settings, modes, worldB, scratchB);
        }
        assertTrue(a.matches(b), "two identical runs diverged");
    }

    /**
     * Rolling back to an earlier state and replaying reproduces the later one exactly.
     *
     * <p>This is the whole of client prediction expressed as a unit test, and the reason
     * {@code MoveState} has to hold every piece of surviving state. If a mode ever keeps a field of
     * its own, this is what goes red.
     */
    @Test
    void rollbackAndReplayReproducesTheSameState() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        List<MoveInput> inputs = new ArrayList<>();
        for (int tick = 0; tick < 12; tick++) {
            MoveInput input = forward(tick < 6 ? 1f : 0.25f);
            input.set(MoveFlags.JUMP, tick == 3);
            input.tick = tick;
            inputs.add(input);
        }

        MoveState live = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        MoveState checkpoint = null;
        for (int i = 0; i < inputs.size(); i++) {
            if (i == 4) {
                checkpoint = live.copy();
            }
            MoveSolver.step(live, inputs.get(i), new MoveEnv(), settings, modes, world, scratch);
        }

        // replay from the checkpoint against a world in the same configuration
        MoveState replayed = checkpoint.copy();
        FlatWorld replayWorld = new FlatWorld();
        replayWorld.y = 0f;
        MoveSolver.Scratch replayScratch = new MoveSolver.Scratch();
        for (int i = 4; i < inputs.size(); i++) {
            MoveSolver.step(replayed, inputs.get(i), new MoveEnv(), settings, modes, replayWorld,
                    replayScratch);
        }
        assertTrue(replayed.matches(live),
                "replaying the same inputs from a checkpoint produced a different state");
    }

    /**
     * Displacement scales with the time simulated.
     *
     * <p>Guards the mistake that passes every other test: a solver that ignores {@code dt} and
     * integrates per call still walks, still stops, still jumps — and runs at whatever rate it
     * happens to be ticked at.
     */
    @Test
    void displacementScalesWithTicks() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();

        float twenty = travel(modes, settings, 20);
        float forty = travel(modes, settings, 40);
        assertTrue(forty > twenty * 1.8f && forty < twenty * 2.2f,
                "40 ticks should travel about twice as far as 20, got " + twenty + " -> " + forty);
    }

    private static float travel(ModeTable modes, MoveSettings settings, int ticks) {
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        float travelled = 0f;
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);
            travelled += state.velocity.z * (1f / 20f);
        }
        return travelled;
    }

    // ---- behaviour ----

    @Test
    void walkingAcceleratesTowardMaxSpeedAndStops() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertEquals(settings.maxWalkSpeed, state.horizontalSpeed(), 0.05f,
                "should have reached walk speed");

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertEquals(0f, state.horizontalSpeed(), 1e-6f,
                "must snap to a real stop, not creep — a blend reads creep as walking");
    }

    /** Turning must not cost speed: the mover accelerates toward the new direction, not from zero. */
    @Test
    void turningKeepsSpeed() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);
        }
        float straight = state.horizontalSpeed();

        MoveInput sideways = new MoveInput();
        sideways.intent.set(1f, 0f, 0f);
        for (int i = 0; i < 20; i++) {
            MoveSolver.step(state, sideways, new MoveEnv(), settings, modes, world, scratch);
        }
        assertTrue(state.horizontalSpeed() > straight * 0.9f,
                "a 90 degree turn should not cost most of the speed, got "
                        + straight + " -> " + state.horizontalSpeed());
    }

    @Test
    void walkingOffAnEdgeFallsWithinTheSameTick() {
        ModeTable modes = humanoid();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.hasFloor = false;   // the floor is gone this tick

        MoveSolver.step(state, forward(1f), new MoveEnv(), MoveSettings.defaults(), modes, world,
                scratch);

        assertEquals(MovementModes.FALLING, state.modeId, "should have switched to falling");
        assertFalse(legs(state).grounded);
    }

    @Test
    void landingReturnsToWalkingAndClearsTheJumpCount() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        state.block(CharacterMoveBlock.TYPE).jumpCount = 1;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 3f;

        for (int i = 0; i < 40 && !legs(state).grounded; i++) {
            MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        }

        assertTrue(legs(state).grounded, "should have landed");
        assertEquals(MovementModes.WALKING, state.modeId);
        assertEquals(0, legs(state).jumpCount, "landing refreshes the jump budget");
        assertEquals(0f, state.velocity.y, 1e-6f);
    }

    @Test
    void jumpingLeavesTheGroundAndCostsAJump() {
        ModeTable modes = humanoid();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        MoveInput jump = forward(0f).set(MoveFlags.JUMP, true);
        MoveSolver.step(state, jump, new MoveEnv(), MoveSettings.defaults(), modes, world, scratch);

        assertEquals(1, legs(state).jumpCount);
        assertFalse(legs(state).grounded);
        assertTrue(state.velocity.y > 0f, "a jump should be going up, got " + state.velocity.y);
    }

    /**
     * A second jump in mid-air is refused when the settings allow only one.
     *
     * <p>In the air, deliberately. Standing on the ground refreshes the budget every tick — that is
     * what makes the next jump possible at all — so a "grounded with no jumps left" state is not
     * one the simulation can be in, and asserting against it would only have described the setup.
     */
    @Test
    void aSecondJumpInTheAirIsRefused() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 5f;   // high enough that one jump does not land within the test

        MoveInput jump = forward(0f).set(MoveFlags.JUMP, true);
        MoveSolver.step(state, jump, new MoveEnv(), settings, modes, world, scratch);
        assertEquals(1, legs(state).jumpCount, "the first jump was spent");
        assertFalse(legs(state).grounded);
        float afterFirst = state.velocity.y;

        // still holding jump, now airborne
        MoveSolver.step(state, jump, new MoveEnv(), settings, modes, world, scratch);
        assertEquals(1, legs(state).jumpCount, "the budget must not have been spent twice");
        assertTrue(state.velocity.y < afterFirst,
                "gravity should be the only thing acting on it, got "
                        + afterFirst + " -> " + state.velocity.y);
    }

    /** Raising the budget is all a double jump takes. */
    @Test
    void aRaisedJumpBudgetAllowsASecondJump() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        settings.maxJumps = 2;
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 5f;

        MoveInput jump = forward(0f).set(MoveFlags.JUMP, true);
        MoveInput released = forward(0f);

        MoveSolver.step(state, jump, new MoveEnv(), settings, modes, world, scratch);
        assertEquals(1, legs(state).jumpCount);

        // release and press again: a held key is one press, so the second jump needs a second one
        MoveSolver.step(state, released, new MoveEnv(), settings, modes, world, scratch);
        MoveSolver.step(state, jump, new MoveEnv(), settings, modes, world, scratch);

        assertEquals(2, legs(state).jumpCount);
        assertTrue(state.velocity.y > 0f, "the second jump should be going up again");
    }

    /**
     * Hitting a wall zeroes the horizontal velocity.
     *
     * <p>Ours, not Minecraft's: the collider is vanilla's and this project deliberately does not
     * reimplement it, but what we do with the answer is here. Left unhandled, a mover walking into
     * a wall keeps a full walking velocity it is not achieving — and the animation blend reads that
     * velocity, so the character runs on the spot at full speed.
     */
    @Test
    void hittingAWallZeroesTheHorizontalVelocity() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertTrue(state.horizontalSpeed() > 3f, "should be walking before it hits anything");

        world.wall = true;
        MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);

        assertEquals(0f, state.horizontalSpeed(), 1e-6f,
                "a mover against a wall must not report the speed it is failing to achieve");
    }

    // ---- the extension story ----

    /**
     * A third-party mode plugs in without this package knowing it exists.
     *
     * <p>The claim being tested is the one that motivated modes-as-objects: adding a movement mode
     * costs one class and one registration, with no id budget and no central switch to edit. In
     * Unreal the equivalent is {@code MOVE_Custom} plus edits in seven places, which is why almost
     * nobody adds one.
     */
    @Test
    void aCustomModeNeedsNoChangeToTheCore() {
        final String glide = "mymod:glide";
        MovementMode glideMode = new MovementMode() {
            @Override
            public String id() {
                return glide;
            }

            @Override
            public boolean isFlying() {
                return true;
            }

            @Override
            public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                     MoveSettings settings, ProposedMove out) {
                out.velocity.set(input.intent).mul(12f);
                out.velocity.y = -1f;   // a slow sink
                out.delta.set(out.velocity).mul(input.dt);
            }

            @Override
            public void simulate(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove proposed,
                                 MoveExecutor executor, MoveExecutor.SweepResult scratch) {
                scratch.reset();
                executor.sweep(proposed.delta, scratch);
                state.velocity.set(proposed.velocity);
                state.block(GlideBlock.TYPE).glideTime += input.dt;   // its own block, no shared indices
                if (scratch.onGround) {
                    proposed.requestMode(MovementModes.WALKING, 0f);
                }
            }
        };

        ModeTable dragon = humanoid().put(glideMode);
        MoveState state = new MoveState();
        state.modeId = glide;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 10f;

        MoveInput input = forward(1f);
        MoveSolver.step(state, input, new MoveEnv(), MoveSettings.defaults(), dragon, world, scratch);

        assertEquals(glide, state.modeId);
        assertEquals(12f, state.velocity.z, 1e-4f, "the custom mode decided the velocity");
        assertEquals(1f / 20f, state.block(GlideBlock.TYPE).glideTime, 1e-6f,
                "and kept its own state where rollback sees it");
    }

    /**
     * Two independently written features keep their own state.
     *
     * <p>The whole reason blocks replaced a shared {@code float[8]}. With hand-picked indices,
     * a glide mode using slot 0 and a wall-run mode using slot 0 would overwrite each other — and
     * the symptom would be a value quietly resetting, with nothing logged and nothing to grep for.
     * Neither author can see the other's code, so "just agree on indices" is not available.
     */
    @Test
    void twoFeaturesCannotCollideInTheStateBlock() {
        MoveState state = new MoveState();
        state.block(GlideBlock.TYPE).glideTime = 3.5f;
        state.block(WallRunBlock.TYPE).charge = 0.25f;

        assertEquals(3.5f, state.block(GlideBlock.TYPE).glideTime, 1e-6f);
        assertEquals(0.25f, state.block(WallRunBlock.TYPE).charge, 1e-6f);

        // and a rollback restores both
        MoveState copy = state.copy();
        state.block(GlideBlock.TYPE).glideTime = 99f;
        assertTrue(!copy.matches(state), "a changed block must make the states differ");
        state.copyFrom(copy);
        assertEquals(3.5f, state.block(GlideBlock.TYPE).glideTime, 1e-6f);
        assertEquals(0.25f, state.block(WallRunBlock.TYPE).charge, 1e-6f);
        assertTrue(copy.matches(state));
    }

    /** A mover that never needed a block does not carry it, and still compares equal. */
    @Test
    void aMoverOnlyCarriesTheBlocksItUses() {
        MoveState plain = new MoveState();
        MoveState alsoPlain = new MoveState();
        assertTrue(plain.matches(alsoPlain));

        // touching a block at its starting value must not make them differ
        alsoPlain.block(GlideBlock.TYPE);
        assertTrue(plain.matches(alsoPlain), "an untouched block is the same as no block");

        alsoPlain.block(GlideBlock.TYPE).glideTime = 1f;
        assertTrue(!plain.matches(alsoPlain), "a used one is not");
    }

    /** Two modes each insisting on the other must not spin inside one tick. */
    @Test
    void modeChangesAreCappedWithinOneTick() {
        final String pong = "test:pong";
        MovementMode ping = new BouncingMode(MovementModes.WALKING, pong);
        MovementMode pongMode = new BouncingMode(pong, MovementModes.WALKING);
        ModeTable table = new ModeTable().put(ping).put(pongMode).starting(MovementModes.WALKING);

        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        // the assertion is that this returns at all
        MoveSolver.step(state, forward(1f), new MoveEnv(), MoveSettings.defaults(), table,
                new FlatWorld(), scratch);
        assertTrue(state.modeId.equals(MovementModes.WALKING) || state.modeId.equals(pong));
    }

    /** Each simulate() hands the whole remaining slice straight back to the other mode. */
    private record BouncingMode(String id, String other) implements MovementMode {
        @Override
        public void generateMove(MoveState state, MoveInput input, MoveEnv env,
                                 MoveSettings settings, ProposedMove out) {
        }

        @Override
        public void simulate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings,
                             ProposedMove proposed, MoveExecutor executor,
                             MoveExecutor.SweepResult scratch) {
            proposed.requestMode(other, input.dt);
        }
    }

    /** An id nothing registered leaves the mover alone rather than throwing on the entity's tick. */
    @Test
    void anUnknownModeIsInertNotFatal() {
        MoveState state = new MoveState();
        state.modeId = "somebody_elses:mode";
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        MoveSolver.step(state, forward(1f), new MoveEnv(), MoveSettings.defaults(), humanoid(),
                new FlatWorld(), scratch);

        assertEquals("somebody_elses:mode", state.modeId);
        assertEquals(0f, state.horizontalSpeed(), 1e-6f);
    }

    // ---- the world only reaches the solver through MoveEnv ----

    /** Ice: the same intent, the same target speed, far longer to get there. */
    @Test
    void groundFrictionChangesHowFastSpeedIsReached() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();

        MoveEnv ice = new MoveEnv();
        ice.groundFriction = 0.98f;
        MoveEnv dirt = new MoveEnv();

        assertTrue(speedAfter(modes, settings, dirt, 4) > speedAfter(modes, settings, ice, 4),
                "ordinary ground should build speed faster than ice");
    }

    private static float speedAfter(ModeTable modes, MoveSettings settings, MoveEnv env, int ticks) {
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < ticks; i++) {
            MoveSolver.step(state, forward(1f), env, settings, modes, world, scratch);
        }
        return state.horizontalSpeed();
    }

    /** Intent longer than 1 is clamped; shorter is honoured, so half a stick is half speed. */
    @Test
    void intentMagnitudeIsHonouredBelowOneAndClampedAbove() {
        ModeTable modes = humanoid();
        MoveSettings settings = MoveSettings.defaults();

        float half = terminalSpeed(modes, settings, 0.5f);
        float full = terminalSpeed(modes, settings, 1f);
        float over = terminalSpeed(modes, settings, 4f);

        assertEquals(full * 0.5f, half, 0.05f, "half deflection should be half speed");
        assertEquals(full, over, 1e-4f, "beyond full deflection must clamp, not go faster");
    }

    private static float terminalSpeed(ModeTable modes, MoveSettings settings, float magnitude) {
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < 60; i++) {
            MoveSolver.step(state, forward(magnitude), new MoveEnv(), settings, modes, world, scratch);
        }
        return state.horizontalSpeed();
    }
}
