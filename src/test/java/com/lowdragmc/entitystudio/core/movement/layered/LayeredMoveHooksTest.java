package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>{@code onStart}/{@code onEnd}, and the thing they exist to make possible.</b>
 *
 * <p>The hooks are not presentation. A move that means "push me the way I am facing" has to read
 * the facing <b>at the moment it starts</b>, and until there was a hook the only way to express
 * that was for the caller to resolve the direction when it queued the move — so a body that turned
 * in between was pushed the way it used to face. That whole class of move was inexpressible.
 */
class LayeredMoveHooksTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    private void generate(LayeredMoveGroup group) {
        input.dt = 0.05f;
        out.reset();
        group.generate(state, input, env, settings,
                new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out);
    }

    // ---- the hooks themselves ----

    /** ⭐ Once, on the move's first tick — not when it was added, and not again afterwards. */
    @Test
    void startFiresOnceOnTheFirstTick() {
        Counting move = new Counting(1f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        assertEquals(0, move.starts, "adding is not starting — there is no frame at that moment");

        generate(group);
        assertEquals(1, move.starts);
        generate(group);
        generate(group);
        assertEquals(1, move.starts, "and never again");
    }

    /** And the end fires when the duration runs out. */
    @Test
    void endFiresWhenItExpires() {
        Counting move = new Counting(2 * 0.05f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        generate(group);
        generate(group);
        assertEquals(0, move.ends, "still running");
        generate(group);
        assertEquals(1, move.ends, "gone, and it said so exactly once");
    }

    /**
     * ⚠️ A cancelled move ends too, on the next generate — a frame it can be presented in. A cancel
     * can arrive from a script or a hit handler, where there is no frame to hand the hook.
     */
    @Test
    void aCancelledMoveStillEnds() {
        Counting move = new Counting(-1f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        generate(group);
        assertEquals(1, move.starts);

        group.cancel(move);
        assertEquals(0, move.ends, "not while there is no frame");
        generate(group);
        assertEquals(1, move.ends, "on the next one");
    }

    /**
     * ⭐⭐⭐ <b>A replay does not start a move a second time.</b>
     *
     * <p>This is why {@code elapsed} is the test rather than a separate flag: it is already
     * replicated and rolled back. A snapshot taken mid-move restores a non-zero elapsed, and the
     * replay must not re-run {@code onStart} — for {@code LinearVelocityMove} that would rotate an
     * already-world vector a second time, and the dash would come out sideways.
     */
    @Test
    void aReplayFromMidMoveDoesNotStartItAgain() {
        Counting original = new Counting(10f);
        LayeredMoveGroup live = new LayeredMoveGroup();
        live.add(original);
        generate(live);
        generate(live);
        assertEquals(1, original.starts);

        // snapshot, as a correction would take it, then replay from it
        LayeredMoveGroup snapshot = new LayeredMoveGroup();
        snapshot.copyFrom(live);
        Counting replayed = (Counting) snapshot.moves().getFirst();
        assertTrue(replayed.elapsed > 0f, "the copy carries the clock");

        generate(snapshot);
        assertEquals(0, replayed.starts,
                "the replayed move was already running; starting it again would redo its sampling");
    }

    // ---- what the hook buys: a move that reads the world when it starts ----

    /**
     * ⭐⭐ <b>{@code START_RELATIVE} commits to the facing it had when it started.</b>
     *
     * <p>Queued while facing +Z and started after turning to face −X, it must go −X: the body
     * turned before the move began, so the move begins in the new direction. Turning afterwards
     * does not steer it.
     */
    @Test
    void startRelativeResolvesAgainstTheFacingItStartedWith() {
        LinearVelocityMove move = LinearVelocityMove.push(
                new Vector3f(0f, 0f, 6f), 10f, MoveMixMode.OVERRIDE_VELOCITY);
        move.space = LinearVelocityMove.Space.START_RELATIVE;

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        state.yaw = 90f;                 // turned between queueing and starting
        generate(group);
        assertEquals(-6f, out.velocity.x, 1e-4f, "it went the way the body faced when it started");
        assertEquals(0f, out.velocity.z, 1e-4f);

        // and turning again does NOT steer it
        state.yaw = 0f;
        generate(group);
        assertEquals(-6f, out.velocity.x, 1e-4f, "committed");
        assertEquals(0f, out.velocity.z, 1e-4f);
    }

    /** ⚠️ And it is rewritten in world axes, so a replay cannot rotate it twice. */
    @Test
    void startRelativeBecomesWorldSoItIsNeverResolvedTwice() {
        LinearVelocityMove move = LinearVelocityMove.push(
                new Vector3f(0f, 0f, 6f), 10f, MoveMixMode.OVERRIDE_VELOCITY);
        move.space = LinearVelocityMove.Space.START_RELATIVE;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        state.yaw = 90f;
        generate(group);

        assertEquals(LinearVelocityMove.Space.WORLD, move.space);
        assertEquals(-6f, move.velocity.x, 1e-4f, "the field itself is now world-space");
    }

    /**
     * ⭐⭐ <b>{@code ALWAYS_RELATIVE} follows the body every tick</b> — the mode a caller cannot
     * emulate, because it means "always push me forwards" and a turning body curves.
     */
    @Test
    void alwaysRelativeFollowsTheBody() {
        LinearVelocityMove move = LinearVelocityMove.push(
                new Vector3f(0f, 0f, 6f), 10f, MoveMixMode.OVERRIDE_VELOCITY);
        move.space = LinearVelocityMove.Space.ALWAYS_RELATIVE;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        state.yaw = 0f;
        generate(group);
        assertEquals(6f, out.velocity.z, 1e-4f);

        state.yaw = 90f;
        generate(group);
        assertEquals(-6f, out.velocity.x, 1e-4f, "it turned with the body");
        assertEquals(0f, out.velocity.z, 1e-4f);

        assertEquals(LinearVelocityMove.Space.ALWAYS_RELATIVE, move.space,
                "and it stays relative — the field is never rewritten");
    }

    /** The space survives the wire, or a watcher draws a dash going the wrong way. */
    @Test
    void theSpaceRoundTripsThroughTheWire() {
        LayeredMoves.bootstrap();
        for (LinearVelocityMove.Space space : LinearVelocityMove.Space.values()) {
            LinearVelocityMove move = LinearVelocityMove.push(
                    new Vector3f(1f, 2f, 3f), 5f, MoveMixMode.ADDITIVE_VELOCITY);
            move.space = space;

            ESStateBytes bytes = new ESStateBytes(64);
            move.write(bytes);
            LinearVelocityMove back = LinearVelocityMove.TYPE.create();
            back.read(ESStateBytes.reading(bytes.toByteArray()));
            assertEquals(space, back.space);
        }
    }

    /** Counts its own hooks. */
    private static final class Counting extends LayeredMove {
        static final LayeredMoveType<Counting> TYPE =
                LayeredMoves.register("es:test/counting_move", () -> new Counting(0f));

        int starts;
        int ends;

        Counting(float duration) {
            this.duration = duration;
            this.mixMode = MoveMixMode.ADDITIVE_VELOCITY;
        }

        @Override
        public LayeredMoveType<?> type() {
            return TYPE;
        }

        @Override
        public void onStart(Context context) {
            starts++;
        }

        @Override
        public void onEnd(Context context) {
            ends++;
        }

        @Override
        public boolean generateMove(MoveState state, MoveInput input, MoveEnv env,
                                    SharedSettings settings, ProposedMove out) {
            return false;
        }

        @Override
        public void write(com.lowdragmc.entitystudio.core.state.ESStateOut out) {
            writeBase(out);
        }

        @Override
        public void read(com.lowdragmc.entitystudio.core.state.ESStateIn in) {
            readBase(in);
        }

        @Override
        public LayeredMove copy() {
            return copyBase(new Counting(duration));
        }
    }
}
