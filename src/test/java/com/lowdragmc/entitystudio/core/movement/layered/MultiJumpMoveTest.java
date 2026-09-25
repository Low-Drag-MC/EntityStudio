package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.CharacterMoveBlock;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unreal's {@code FLayeredMove_MultiJump}, through the solver: the jump from the ground and nothing
 * else on its first slice, one jump in the air per fresh press until the count runs out, and done
 * once the body stands on a floor again.
 */
class MultiJumpMoveTest {

    private static final float GRAVITY_A_TICK = MoveEnv.VANILLA_GRAVITY / 20f;

    /** A floor at 0 and open sky above it, keeping the body's height. */
    private static final class Ground implements MoveExecutor {
        float y;

        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            if (y + delta.y <= 0f) {
                out.moved.set(delta.x, -y, delta.z);
                y = 0f;
                out.onGround = true;
                out.verticalCollision = true;
            } else {
                out.moved.set(delta);
                y += delta.y;
            }
        }
    }

    private final ModeTable modes = MovementModes.character(new ModeTable());
    private final SharedSettings settings = SharedSettings.defaults();
    private final MoveSolver.Scratch scratch = new MoveSolver.Scratch();
    /** One environment for the whole run: the floor the last tick found is on its blackboard. */
    private final MoveEnv env = new MoveEnv();
    private final Ground world = new Ground();
    private final MoveState state = new MoveState();
    private int frame;

    /** One tick, the jump just gone down or not — {@code jumpJustPressed} is the mover's to work out. */
    private void tick(boolean pressed) {
        MoveInput input = new MoveInput();
        input.tick = ++frame;
        input.jumpJustPressed = pressed;
        MoveSolver.step(state, input, env, settings, modes, world, scratch);
    }

    /** Standing, with the floor it stands on on the blackboard, as walking leaves it. */
    private void standing() {
        state.modeId = MovementModes.WALKING;
        state.block(CharacterMoveBlock.TYPE).grounded = true;
        tick(false);
        assertTrue(state.block(CharacterMoveBlock.TYPE).grounded, "standing to begin with");
    }

    private MultiJumpMove running() {
        return state.layered.findActive(MultiJumpMove.class);
    }

    @Test
    void theFirstPressOnAFloorIsTheJumpFromTheGroundAndIsNotCountedInTheAir() {
        standing();
        state.layered.add(MultiJumpMove.of(2, 8.4f));

        tick(true);

        assertEquals(MovementModes.FALLING, state.modeId, "into the air mode");
        assertEquals(8.4f, state.velocity.y, 1e-5f, "at the jump's speed");
        assertEquals(0.42f, world.y, 1e-5f, "and all of it on the tick it jumped");
        MultiJumpMove move = running();
        assertNotNull(move);
        assertEquals(2, move.jumpsInAirRemaining, "both jumps in the air are still to come");
    }

    /**
     * ⚠️ A correction forgets the board, and the first tick it replays found no floor where the tick
     * it replays had one — a jump off the ground taken for one in the air, and corrected again. With
     * nothing on the board the legs answer, as the state the correction put back has them.
     */
    @Test
    void aForgottenFloorIsTheLegsToAnswerFor() {
        standing();
        env.blackboard.invalidate(com.lowdragmc.entitystudio.core.movement.MoverBlackboard
                .InvalidationReason.ROLLBACK);
        state.layered.add(MultiJumpMove.of(2, 8.4f));

        tick(true);

        assertEquals(8.4f, state.velocity.y, 1e-5f, "the jump from the ground");
        assertEquals(2, running().jumpsInAirRemaining, "and not one of the jumps in the air");
    }

    @Test
    void eachFreshPressInTheAirIsOneJumpUntilTheyRunOut() {
        standing();
        state.layered.add(MultiJumpMove.of(1, 8.4f));
        tick(true);
        for (int i = 0; i < 3; i++) {
            tick(false);
        }
        float falling = state.velocity.y;
        assertEquals(8.4f - 3 * GRAVITY_A_TICK, falling, 1e-4f, "no press: the air mode's gravity alone");

        tick(true);
        assertEquals(8.4f, state.velocity.y, 1e-5f, "the jump in the air, at the jump's speed");
        assertEquals(0, running().jumpsInAirRemaining);

        tick(false);
        assertNull(running(), "out of jumps: done");
        tick(true);
        assertEquals(8.4f - 2 * GRAVITY_A_TICK, state.velocity.y, 1e-4f,
                "and a third press buys nothing");
    }

    @Test
    void standingOnAFloorAgainEndsIt() {
        standing();
        state.layered.add(MultiJumpMove.of(3, 8.4f));
        tick(true);
        for (int i = 0; i < 40 && !state.block(CharacterMoveBlock.TYPE).grounded; i++) {
            tick(false);
        }
        assertTrue(state.block(CharacterMoveBlock.TYPE).grounded, "landed");
        tick(false);
        tick(false);
        assertNull(running(), "a floor it did not start on ends it, jumps left or not");
    }

    /** Queued in the air — stepped off a ledge — the first press is already a jump in the air. */
    @Test
    void queuedInTheAirTheFirstPressIsAJumpInTheAir() {
        state.modeId = MovementModes.FALLING;
        state.block(CharacterMoveBlock.TYPE);
        world.y = 5f;
        tick(false);
        state.layered.add(MultiJumpMove.of(2, 8.4f));

        tick(true);

        assertEquals(8.4f, state.velocity.y, 1e-5f);
        assertEquals(1, running().jumpsInAirRemaining, "and it counted");
    }

    /**
     * Not twice in one frame — Unreal's {@code BaseSimTimeMs > TimeOfLastJumpMS}, which a tick split
     * by a change of mode would otherwise fail: both halves are handed the same press.
     */
    @Test
    void notTwiceInOneFrame() {
        MultiJumpMove move = MultiJumpMove.of(3, 8.4f);
        move.jumpsInAirRemaining = 3;
        move.elapsed = 1f;   // past its first slice, in the air
        MoveInput input = new MoveInput();
        input.tick = 12;
        input.jumpJustPressed = true;

        assertTrue(move.generateMove(state, input, env, settings, new ProposedMove()));
        assertFalse(move.generateMove(state, input, env, settings, new ProposedMove()),
                "the second half of the same frame");
        assertEquals(2, move.jumpsInAirRemaining);
    }

    /** Overriding — the default — the jump replaces the vertical and keeps the run it was taken at. */
    @Test
    void overridingItKeepsTheRun() {
        MultiJumpMove move = MultiJumpMove.of(1, 8.4f);
        move.jumpsInAirRemaining = 1;
        move.elapsed = 1f;
        state.velocity.set(3f, -2f, 1f);
        MoveInput input = new MoveInput();
        input.tick = 4;
        input.jumpJustPressed = true;
        ProposedMove out = new ProposedMove();

        assertTrue(move.generateMove(state, input, env, settings, out));
        assertEquals(new Vector3f(3f, 8.4f, 1f), out.velocity);
        assertEquals(MovementModes.FALLING, out.requestedMode, "and into the air mode");
    }

    /**
     * ⭐ And the platform it leaves: Unreal's overriding jump adds the base's velocity
     * ({@code MultiJumpLayeredMove.cpp:138-150}), its additive one does not.
     */
    @Test
    void anOverridingJumpKeepsThePlatformsVelocityAndAnAdditiveOneDoesNot() {
        env.baseVelocity.set(6f, 0f, 0f);
        state.velocity.set(3f, -2f, 1f);
        MoveInput input = new MoveInput();
        input.tick = 4;
        input.jumpJustPressed = true;

        MultiJumpMove overriding = MultiJumpMove.of(1, 8.4f);
        overriding.jumpsInAirRemaining = 1;
        overriding.elapsed = 1f;
        ProposedMove over = new ProposedMove();
        assertTrue(overriding.generateMove(state, input, env, settings, over));
        assertEquals(new Vector3f(9f, 8.4f, 1f), over.velocity);

        MultiJumpMove additive = MultiJumpMove.of(1, 8.4f);
        additive.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        additive.jumpsInAirRemaining = 1;
        additive.elapsed = 1f;
        ProposedMove add = new ProposedMove();
        assertTrue(additive.generateMove(state, input, env, settings, add));
        assertEquals(new Vector3f(0f, 8.4f, 0f), add.velocity);
    }

    /** Additive, the jump is added to what the body is doing instead of replacing its vertical. */
    @Test
    void additiveItAddsTheJump() {
        MultiJumpMove move = MultiJumpMove.of(1, 8.4f);
        move.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        move.jumpsInAirRemaining = 1;
        move.elapsed = 1f;
        state.velocity.set(3f, -2f, 1f);
        MoveInput input = new MoveInput();
        input.tick = 4;
        input.jumpJustPressed = true;
        ProposedMove out = new ProposedMove();

        assertTrue(move.generateMove(state, input, env, settings, out));
        assertEquals(new Vector3f(0f, 8.4f, 0f), out.velocity);
    }

    @Test
    void everythingItKeepsSurvivesTheWireAndACopy() {
        MultiJumpMove move = MultiJumpMove.of(3, 9.5f);
        move.jumpsInAirRemaining = 2;
        move.lastJumpFrame = 41;
        move.elapsed = 0.35f;

        ESStateBytes out = new ESStateBytes(64);
        move.write(out);
        MultiJumpMove read = new MultiJumpMove();
        read.read(ESStateBytes.reading(out.toByteArray()));
        MultiJumpMove copy = (MultiJumpMove) move.copy();

        for (MultiJumpMove other : new MultiJumpMove[]{read, copy}) {
            assertEquals(3, other.maximumInAirJumps);
            assertEquals(9.5f, other.upwardsSpeed, 0f);
            assertEquals(2, other.jumpsInAirRemaining);
            assertEquals(41, other.lastJumpFrame);
            assertEquals(0.35f, other.elapsed, 0f);
            assertEquals(-1f, other.duration, 0f);
        }
    }
}
