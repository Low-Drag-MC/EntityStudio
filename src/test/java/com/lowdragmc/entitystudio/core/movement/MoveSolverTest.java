package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.layered.LinearVelocityMove;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modes.FallingMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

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
        static final com.lowdragmc.entitystudio.core.state.ESStateSchema<GlideBlock> SCHEMA =
                com.lowdragmc.entitystudio.core.state.ESStateSchema.<GlideBlock>builder()
                        .f32(
                                "glideTime",
                                com.lowdragmc.entitystudio.core.state.ESStateField.NET,
                                block -> block.glideTime,
                                (block, v) -> block.glideTime = v)
                        .build();
        static final MoveStateBlockType<GlideBlock> TYPE =
                MoveStateBlocks.register("test:glide", GlideBlock::new, SCHEMA);

        float glideTime;

        @Override
        public void copyFrom(MoveStateBlock other) {
            glideTime = ((GlideBlock) other).glideTime;
        }

        @Override
        public boolean matches(MoveStateBlock other) {
            return other instanceof GlideBlock block && Float.compare(glideTime, block.glideTime) == 0;
        }

        @Override
        public void reset() {
            glideTime = 0f;
        }
    }

    /** A second, independently written one. The point is that it cannot disturb the first. */
    public static final class WallRunBlock implements MoveStateBlock {
        static final com.lowdragmc.entitystudio.core.state.ESStateSchema<WallRunBlock> SCHEMA =
                com.lowdragmc.entitystudio.core.state.ESStateSchema.<WallRunBlock>builder()
                        .f32(
                                "charge",
                                com.lowdragmc.entitystudio.core.state.ESStateField.NET,
                                block -> block.charge,
                                (block, v) -> block.charge = v)
                        .build();
        static final MoveStateBlockType<WallRunBlock> TYPE =
                MoveStateBlocks.register("test:wallrun", WallRunBlock::new, SCHEMA);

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
        /** A wall facing X only, so the mover slides along it — vanilla clips one axis at a time. */
        boolean wallFacingX;
        /** Headroom, in blocks above the floor. Unreachable by default. */
        float ceiling = Float.MAX_VALUE;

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
            } else if (wallFacingX) {
                out.moved.x = 0f;
                out.horizontalCollision = true;
            }
            if (hasFloor && y + delta.y <= 0f) {
                out.moved.y = -y;
                y = 0f;
                out.onGround = true;
                out.verticalCollision = true;
            } else if (y + delta.y >= ceiling) {
                out.moved.y = ceiling - y;
                y = ceiling;
                out.verticalCollision = true;
            } else {
                y += delta.y;
            }
        }
    }

    private static ModeTable humanoid() {
        return new ModeTable().put(new WalkingMode()).put(new FallingMode()).starting(MovementModes.WALKING);
    }

    private static MoveInput forward(float amount) {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, amount);
        return input;
    }

    /**
     * A move that carries the body sideways must not delete the gravity the mode computed.
     *
     * <p>⚠️ The case: a character rolls off a ledge. The montage's root motion owns the horizontal
     * velocity for as long as it plays; if it owned the vertical too, the body would float across
     * the gap and only start falling when the animation ended. Unreal keeps the vertical for the
     * same reason — {@code ConstrainAnimRootMotionVelocity}, "we want to keep the effect of
     * gravity".
     */
    @Test
    void anOverrideThatKeepsTheVerticalLetsTheBodyFallWhileItCarriesIt() {
        FlatWorld world = new FlatWorld();
        world.hasFloor = false; // stepped off the ledge
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        SharedSettings settings = SharedSettings.defaults();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        ModeTable modes = humanoid();

        LinearVelocityMove carry =
                LinearVelocityMove.push(new Vector3f(0f, 0f, 4f), 1f, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY);
        state.layered.add(carry);
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertEquals(4f, state.velocity.z, 1e-3f, "the move still owns the horizontal");
        assertTrue(state.velocity.y < -1f, "and the mode's gravity survived the override: " + state.velocity.y);

        // the same move overriding everything about the velocity deletes it
        MoveState plain = new MoveState();
        plain.modeId = MovementModes.FALLING;
        FlatWorld other = new FlatWorld();
        other.hasFloor = false;
        plain.layered.add(LinearVelocityMove.push(new Vector3f(0f, 0f, 4f), 1f, MoveMixMode.OVERRIDE_VELOCITY));
        for (int tick = 0; tick < 4; tick++) {
            MoveSolver.step(plain, forward(0f), new MoveEnv(), settings, modes, other, new MoveSolver.Scratch());
        }
        assertEquals(0f, plain.velocity.y, 1e-3f, "which is what the plain override does");
    }

    /** And it leaves the vertical alone on the tick it ends, rather than zeroing the fall. */
    @Test
    void suchAMoveDoesNotZeroTheFallSpeedAsItFinishes() {
        FlatWorld world = new FlatWorld();
        world.hasFloor = false;
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        SharedSettings settings = SharedSettings.defaults();
        ModeTable modes = humanoid();
        // one tick long, and it settles at zero when it ends — a montage's root motion move
        LinearVelocityMove carry =
                LinearVelocityMove.push(new Vector3f(0f, 0f, 4f), 0f, MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY);
        carry.finish.stop();
        state.layered.add(carry);

        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, new MoveSolver.Scratch());
        float falling = state.velocity.y;
        assertTrue(falling < 0f, "falling by the end of the move's only tick: " + falling);

        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, new MoveSolver.Scratch());
        assertTrue(state.layered.isEmpty(), "the move is over");
        assertEquals(0f, state.velocity.z, 1e-3f, "its horizontal was settled to zero");
        assertTrue(
                state.velocity.y < falling,
                "and the fall kept accelerating rather than being reset: " + state.velocity.y);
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
        SharedSettings settings = SharedSettings.defaults();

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
        SharedSettings settings = SharedSettings.defaults();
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
            MoveSolver.step(replayed, inputs.get(i), new MoveEnv(), settings, modes, replayWorld, replayScratch);
        }
        assertTrue(replayed.matches(live), "replaying the same inputs from a checkpoint produced a different state");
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
        SharedSettings settings = SharedSettings.defaults();

        float twenty = travel(modes, settings, 20);
        float forty = travel(modes, settings, 40);
        assertTrue(
                forty > twenty * 1.8f && forty < twenty * 2.2f,
                "40 ticks should travel about twice as far as 20, got " + twenty + " -> " + forty);
    }

    private static float travel(ModeTable modes, SharedSettings settings, int ticks) {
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
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertEquals(
                settings.characterMovement().maxSpeed,
                state.horizontalSpeed(),
                0.05f,
                "should have reached walk speed");

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertEquals(
                0f,
                state.horizontalSpeed(),
                1e-6f,
                "must snap to a real stop, not creep — a blend reads creep as walking");
    }

    /** Turning must not cost speed: the mover accelerates toward the new direction, not from zero. */
    @Test
    void turningKeepsSpeed() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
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
        assertTrue(
                state.horizontalSpeed() > straight * 0.9f,
                "a 90 degree turn should not cost most of the speed, got " + straight + " -> "
                        + state.horizontalSpeed());
    }

    @Test
    void walkingOffAnEdgeFallsWithinTheSameTick() {
        ModeTable modes = humanoid();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.hasFloor = false; // the floor is gone this tick

        MoveSolver.step(state, forward(1f), new MoveEnv(), SharedSettings.defaults(), modes, world, scratch);

        assertEquals(MovementModes.FALLING, state.modeId, "should have switched to falling");
        assertFalse(legs(state).grounded);
    }

    @Test
    void landingReturnsToWalking() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 3f;

        for (int i = 0; i < 40 && !legs(state).grounded; i++) {
            MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        }

        assertTrue(legs(state).grounded, "should have landed");
        assertEquals(MovementModes.WALKING, state.modeId);
        assertEquals(0f, state.velocity.y, 1e-6f);
    }

    /**
     * What the character mover's jump handler does ahead of a tick — Unreal's {@code Jump()}, a
     * {@link JumpImpulseEffect} applied before the modes are asked. The solver itself does not jump.
     */
    private static void jump(MoveState state, ModeTable modes, SharedSettings settings) {
        String was = state.modeId;
        JumpImpulseEffect.of(settings.characterMovement().jumpUpwardsSpeed).apply(state, null);
        MoveSolver.enterModeAfterWrite(state, modes, was, false, new MoveEnv(), 0);
    }

    /**
     * ⭐ <b>A jump from the ground leaves with the whole of its speed</b> — vanilla's 0.42 on the tick
     * it jumps — and gravity pulls from the next tick. Unreal's falling takes the tick's gravity off
     * before it moves, which would rise a third of a block less over the arc; see
     * {@code FallingMode}'s take-off tick.
     */
    @Test
    void aJumpTakesOffWithTheWholeOfItsSpeed() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        jump(state, modes, settings);
        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);

        assertEquals(MovementModes.FALLING, state.modeId);
        assertFalse(legs(state).grounded);
        assertEquals(0.42f, world.y, 1e-5f, "vanilla's 0.42 on the tick it jumped");
        assertEquals(8.4f, state.velocity.y, 1e-5f, "and no gravity taken off it yet");

        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        assertEquals(8.4f - MoveEnv.VANILLA_GRAVITY / 20f, state.velocity.y, 1e-4f, "gravity from the next tick on");
        assertEquals(0.42f + 0.34f, world.y, 1e-4f);
    }

    /**
     * ⚠️ The take-off tick is only for a body that begins the tick on the ground: one already in the
     * air that is pushed upward is under gravity at once, as Unreal's falling always is.
     */
    @Test
    void anUpwardPushInTheAirIsUnderGravityAtOnce() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 5f;
        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);
        assertFalse(legs(state).grounded, "in the air");

        state.velocity.y = 8.4f;
        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);

        assertEquals(8.4f - MoveEnv.VANILLA_GRAVITY / 20f, state.velocity.y, 1e-4f);
    }

    /**
     * The jump key means nothing to the modes any more — a jump is decided before the tick, by the
     * character mover — so holding it in the air is gravity and nothing else.
     */
    @Test
    void holdingJumpInTheAirIsGravityAndNothingElse() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.y = 5f; // high enough that one jump does not land within the test

        jump(state, modes, settings);
        MoveInput held = forward(0f).set(MoveFlags.JUMP, true);
        held.jumpJustPressed = true; // even a fresh press: no mode reads it
        MoveSolver.step(state, held, new MoveEnv(), settings, modes, world, scratch);
        float afterFirst = state.velocity.y;
        MoveSolver.step(state, held, new MoveEnv(), settings, modes, world, scratch);

        assertEquals(afterFirst - MoveEnv.VANILLA_GRAVITY / 20f, state.velocity.y, 1e-4f);
    }

    /**
     * Walking square into a wall zeroes the horizontal velocity.
     *
     * <p>Ours, not Minecraft's: the collider is vanilla's and this project deliberately does not
     * reimplement it, but what we do with the answer is here. Left unhandled, a mover walking into
     * a wall keeps a full walking velocity it is not achieving — and the animation blend reads that
     * velocity, so the character runs on the spot at full speed.
     */
    @Test
    void hittingAWallZeroesTheHorizontalVelocity() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);
        }
        assertTrue(state.horizontalSpeed() > 3f, "should be walking before it hits anything");

        world.wall = true;
        MoveSolver.step(state, forward(1f), new MoveEnv(), settings, modes, world, scratch);

        assertEquals(
                0f,
                state.horizontalSpeed(),
                1e-6f,
                "a mover against a wall must not report the speed it is failing to achieve");
    }

    /**
     * Brushing a wall at an angle keeps the speed that got through.
     *
     * <p>The counterpart to the test above, and the one that was missing: vanilla's {@code move}
     * clips each axis separately, so the mover really does slide along the wall. Zeroing both axes
     * meant the position slid while the velocity restarted from zero every single tick — the mover
     * crawled along walls at a fraction of its speed and the locomotion blend flickered between
     * standing and walking, with nothing in the code saying so.
     */
    @Test
    void slidingAlongAWallKeepsTheSpeedThatGotThrough() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();

        MoveInput diagonal = new MoveInput();
        diagonal.intent.set(0.7071f, 0f, 0.7071f);
        for (int i = 0; i < 40; i++) {
            MoveSolver.step(state, diagonal, new MoveEnv(), settings, modes, world, scratch);
        }
        float along = state.velocity.z;
        assertTrue(along > 2f, "should be moving diagonally before it touches anything, got " + along);

        world.wallFacingX = true;
        MoveSolver.step(state, diagonal, new MoveEnv(), settings, modes, world, scratch);

        assertEquals(0f, state.velocity.x, 1e-4f, "the blocked axis stops");
        assertEquals(
                along,
                state.velocity.z,
                0.2f,
                "the axis that got through must keep its speed, got " + state.velocity.z);
    }

    /**
     * The same, in mid-air. Falling has its own copy of the collision handling.
     *
     * <p>Written because nothing reached {@link com.lowdragmc.entitystudio.core.movement.modes.FallingMode}'s
     * call site: deleting it outright left every JUnit test and all 74 GameTests green, while in
     * game a character that jumps into a wall keeps a full run velocity for the rest of the fall and
     * the locomotion blend plays a sprint against a wall face.
     */
    @Test
    void fallingIntoAWallAlsoKeepsOnlyWhatGotThrough() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = new MoveState();
        state.modeId = MovementModes.FALLING;
        state.velocity.set(3f, 0f, 3f);
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.hasFloor = false;
        world.y = 20f;
        world.wallFacingX = true;

        MoveInput diagonal = new MoveInput();
        diagonal.intent.set(0.7071f, 0f, 0.7071f);
        MoveSolver.step(state, diagonal, new MoveEnv(), settings, modes, world, scratch);

        assertEquals(MovementModes.FALLING, state.modeId, "should still be falling");
        assertEquals(0f, state.velocity.x, 1e-4f, "the blocked axis stops in the air too");
        assertTrue(state.velocity.z > 2.5f, "and the free axis keeps its speed, got " + state.velocity.z);
    }

    /**
     * A wall stops a mover travelling the other way too.
     *
     * <p>Every other test here moves in +X/+Z, which leaves the sign handling in {@code slower}
     * unpinned: rewriting it as {@code Math.min(asked, achieved)} passes all of them, and then a
     * mover walking north keeps its full velocity straight into a wall — running on the spot at
     * full speed, which is the exact symptom the collision handling exists to prevent.
     */
    @Test
    void aWallStopsAMoverTravellingInNegativeAxes() {
        Vector3f intoTheWall = new Vector3f(-4.317f, 0f, -4.317f);
        MovementUtils.adoptSweptVelocity(intoTheWall, new Vector3f(0f, 0f, 0f), 1f / 20f);
        assertEquals(0f, intoTheWall.x, 1e-4f, "blocked going -X");
        assertEquals(0f, intoTheWall.z, 1e-4f, "blocked going -Z");

        Vector3f sliding = new Vector3f(-4f, 0f, -4f);
        MovementUtils.adoptSweptVelocity(sliding, new Vector3f(0f, 0f, -0.2f), 1f / 20f);
        assertEquals(0f, sliding.x, 1e-4f, "the blocked axis stops");
        assertEquals(-4f, sliding.z, 1e-4f, "the free axis keeps its (negative) speed");
    }

    /**
     * Jumping under a slab does not keep reporting a climb.
     *
     * <p>The tell, when walking still jumped and lacked this clamp, was in the animation:
     * {@code verticalSpeed()} reporting 8.4 blocks/s upward for an entity pinned against a ceiling
     * that has not moved. The take-off tick is falling's now, and falling has always clamped.
     */
    @Test
    void jumpingIntoACeilingDoesNotKeepClimbing() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        world.ceiling = 0.05f; // barely any headroom

        jump(state, modes, settings);
        MoveSolver.step(state, forward(0f), new MoveEnv(), settings, modes, world, scratch);

        assertEquals(
                0f,
                state.velocity.y,
                1e-4f,
                "a mover pinned under a slab must not report 8.4 blocks/s of climb, got " + state.velocity.y);
    }

    /** A ceiling drops upward velocity, and leaves everything else alone. */
    @Test
    void aCeilingOnlyRemovesUpwardVelocity() {
        Vector3f rising = new Vector3f(1f, 8.4f, 0f);
        MovementUtils.stopAtCeiling(rising, true);
        assertEquals(0f, rising.y, 1e-6f, "a jump into a slab stops climbing");
        assertEquals(1f, rising.x, 1e-6f, "and keeps its horizontal motion");

        Vector3f falling = new Vector3f(0f, -6f, 0f);
        MovementUtils.stopAtCeiling(falling, true);
        assertEquals(-6f, falling.y, 1e-6f, "landing is a vertical collision too, and is not a ceiling");
    }

    /**
     * A table that forgets to name a starting mode still starts somewhere it has.
     *
     * <p>{@link ModeTable}'s default is {@code es:falling}, which is right for legs and wrong for
     * everything else. Now that any mover can build a table, a hovering boss whose {@code buildModes}
     * omits {@code starting()} would point at a mode it does not have — and a mover pointing at a
     * mode it does not have stays exactly where it is, with nothing thrown and nothing logged.
     */
    @Test
    void aTableThatNamesNoStartingModeUsesItsFirst() {
        ModeTable hover = new ModeTable().put(new BouncingMode("test:hover", "test:hover"));
        assertEquals("test:hover", hover.startingMode(), "a table with no es:falling must not claim to start in it");

        assertEquals(MovementModes.WALKING, humanoid().startingMode(), "an explicit starting mode is still honoured");
    }

    /**
     * A collision cannot make a mover faster.
     *
     * <p>{@code Entity.move} also shoves a mover out of a block it was standing inside, and that
     * shove is a displacement like any other. Reading it back as a velocity would fire the mover
     * across the world from the one situation it is least able to recover from.
     */
    @Test
    void beingPushedOutOfABlockDoesNotBecomeSpeed() {
        Vector3f velocity = new Vector3f(2f, 0f, 2f);
        MovementUtils.adoptSweptVelocity(velocity, new Vector3f(5f, 0f, 0.05f), 1f / 20f);

        assertEquals(2f, velocity.x, 1e-4f, "a 100 blocks/s shove must not become velocity");
        assertEquals(1f, velocity.z, 1e-4f, "while a genuinely shortened axis still does");
    }

    /** A fresh state has not chosen a mode; the mover's own table decides where it starts. */
    @Test
    void aFreshStateHasNoModeUntilATableSaysSo() {
        assertEquals(MovementModes.NONE, new MoveState().modeId);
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
            public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer gameplayTags() {
                return com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.of(MoverTags.IS_FLYING);
            }

            @Override
            public void generateMove(
                    MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
                out.velocity.set(input.intent).mul(12f);
                out.velocity.y = -1f; // a slow sink
                out.delta.set(out.velocity).mul(input.dt);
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
                state.block(GlideBlock.TYPE).glideTime += input.dt; // its own block, no shared indices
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
        MoveSolver.step(state, input, new MoveEnv(), SharedSettings.defaults(), dragon, world, scratch);

        assertEquals(glide, state.modeId);
        assertEquals(12f, state.velocity.z, 1e-4f, "the custom mode decided the velocity");
        assertEquals(
                1f / 20f,
                state.block(GlideBlock.TYPE).glideTime,
                1e-6f,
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
        MoveSolver.step(state, forward(1f), new MoveEnv(), SharedSettings.defaults(), table, new FlatWorld(), scratch);
        assertTrue(state.modeId.equals(MovementModes.WALKING) || state.modeId.equals(pong));
    }

    /** Each simulate() hands the whole remaining slice straight back to the other mode. */
    private record BouncingMode(String id, String other) implements MovementMode {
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
            proposed.requestMode(other, input.dt);
        }
    }

    /** An id nothing registered leaves the mover alone rather than throwing on the entity's tick. */
    @Test
    void anUnknownModeIsInertNotFatal() {
        MoveState state = new MoveState();
        state.modeId = "somebody_elses:mode";
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        MoveSolver.step(
                state, forward(1f), new MoveEnv(), SharedSettings.defaults(), humanoid(), new FlatWorld(), scratch);

        assertEquals("somebody_elses:mode", state.modeId);
        assertEquals(0f, state.horizontalSpeed(), 1e-6f);
    }

    // ---- the world only reaches the solver through MoveEnv ----

    /** Ice: the same intent, the same target speed, far longer to get there. */
    @Test
    void groundFrictionChangesHowFastSpeedIsReached() {
        ModeTable modes = humanoid();
        SharedSettings settings = SharedSettings.defaults();

        MoveEnv ice = new MoveEnv();
        ice.groundFriction = 0.98f;
        MoveEnv dirt = new MoveEnv();

        assertTrue(
                speedAfter(modes, settings, dirt, 4) > speedAfter(modes, settings, ice, 4),
                "ordinary ground should build speed faster than ice");
    }

    private static float speedAfter(ModeTable modes, SharedSettings settings, MoveEnv env, int ticks) {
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
        SharedSettings settings = SharedSettings.defaults();

        float half = terminalSpeed(modes, settings, 0.5f);
        float full = terminalSpeed(modes, settings, 1f);
        float over = terminalSpeed(modes, settings, 4f);

        assertEquals(full * 0.5f, half, 0.05f, "half deflection should be half speed");
        assertEquals(full, over, 1e-4f, "beyond full deflection must clamp, not go faster");
    }

    private static float terminalSpeed(ModeTable modes, SharedSettings settings, float magnitude) {
        MoveState state = grounded();
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        FlatWorld world = new FlatWorld();
        for (int i = 0; i < 60; i++) {
            MoveSolver.step(state, forward(magnitude), new MoveEnv(), settings, modes, world, scratch);
        }
        return state.horizontalSpeed();
    }
}
