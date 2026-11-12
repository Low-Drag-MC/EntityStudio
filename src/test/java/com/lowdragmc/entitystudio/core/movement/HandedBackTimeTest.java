package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.movement.layered.LayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveType;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoves;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>A tick where the mode changes hands is still one tick long</b> — for the layered moves too.
 *
 * <p>A slice is all the time that is left, so a mode that hands half of it on is followed by a
 * second slice of that half. The body is only moved for the time each mode spent; the layered
 * moves used to be aged by both slices whole, which is one and a half ticks, and the second slice
 * asked each move for a moment of its life it had not reached yet. Unreal starts the next sub-step
 * {@code SubstepUsedMs} later ({@code MovementModeStateMachine.cpp:525}), so a move's age there is
 * right by construction.
 */
class HandedBackTimeTest {

    private static final float DT = 0.05f;

    /** A mode that spends {@code (1 - handedOn)} of the slice and hands the rest to {@code next}. */
    private record HandsOver(String id, String next, float handedOn) implements MovementMode {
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
            proposed.requestMode(next, input.dt * handedOn);
        }
    }

    /** A mode that spends whatever it is given. */
    private record Stays(String id) implements MovementMode {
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
                MoveExecutor.SweepResult scratch) {}
    }

    /** Writes down the age it was asked at, and how often it was started. */
    private static final class Aging extends LayeredMove {
        static final LayeredMoveType<Aging> TYPE = LayeredMoves.register("es:test/aging_move", () -> new Aging(0f));

        final List<Float> askedAt = new ArrayList<>();
        int starts;

        Aging(float duration) {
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
        public boolean generateMove(
                MoveState state, MoveInput input, MoveEnv env, SharedSettings settings, ProposedMove out) {
            askedAt.add(elapsed);
            return false;
        }

        @Override
        public void write(ESStateOut out) {
            writeBase(out);
        }

        @Override
        public void read(ESStateIn in) {
            readBase(in);
        }

        @Override
        public LayeredMove copy() {
            return copyBase(new Aging(duration));
        }
    }

    private static final MoveExecutor NOWHERE = (delta, out) -> {
        out.reset();
        out.moved.set(delta);
    };

    private static void step(MoveState state, ModeTable table) {
        MoveInput input = new MoveInput();
        input.dt = DT;
        MoveSolver.step(
                state, input, new MoveEnv(), SharedSettings.defaults(), table, NOWHERE, new MoveSolver.Scratch());
    }

    /**
     * ⭐ Aged by the tick, and asked on the second slice at the time the first one spent.
     */
    @Test
    void aMoveIsAgedByTheTickNotByTheSlices() {
        ModeTable table = new ModeTable().put(new HandsOver("a", "b", 0.5f)).put(new Stays("b"));
        MoveState state = new MoveState();
        state.modeId = "a";
        Aging move = new Aging(1f);
        state.layered.add(move);

        step(state, table);

        assertEquals("b", state.modeId, "the tick changed hands");
        assertEquals(2, move.askedAt.size(), "asked on each slice");
        assertEquals(0f, move.askedAt.get(0), 1e-6f);
        assertEquals(
                DT / 2f,
                move.askedAt.get(1),
                1e-6f,
                "the second slice starts where the first mode stopped, not a whole tick later");
        assertEquals(DT, move.elapsed, 1e-6f, "one tick long, not one and a half");
    }

    /**
     * ⚠️ A move whose first slice was handed back <b>whole</b> has run no time, but it has started —
     * and it must not be started again on the next slice.
     */
    @Test
    void aSliceHandedBackWholeDoesNotStartTheMoveAgain() {
        ModeTable table = new ModeTable().put(new HandsOver("a", "b", 1f)).put(new Stays("b"));
        MoveState state = new MoveState();
        state.modeId = "a";
        Aging move = new Aging(1f);
        state.layered.add(move);

        step(state, table);

        assertEquals("b", state.modeId);
        assertEquals(1, move.starts, "started once");
        assertEquals(0f, move.askedAt.get(1), 1e-6f, "and the second slice is still its start");
        assertEquals(DT, move.elapsed, 1e-5f, "one tick long");
    }

    /**
     * And a move that just fits in the tick is not dropped part-way through it: aged by both slices
     * whole, it looked finished by the second slice and was ended — with its finish velocity — having
     * run half of what it asked for.
     */
    @Test
    void aMoveTheTickFitsIsNotEndedHalfWayThroughIt() {
        ModeTable table = new ModeTable().put(new HandsOver("a", "b", 0.5f)).put(new Stays("b"));
        MoveState state = new MoveState();
        state.modeId = "a";
        Aging move = new Aging(DT);
        state.layered.add(move);

        step(state, table);

        assertEquals(2, move.askedAt.size(), "still running on the second slice");
        assertEquals(List.of(move), state.layered.moves(), "and not ended until the tick is over");
    }

    /**
     * ⚠️ A mode cannot hand on more than it was given — Unreal clamps what is handed on to the slice
     * ({@code MovementModeStateMachine.cpp:452, 511}). Unclamped, the next mode ran five ticks inside
     * one, and everything aged by the slices aged five ticks.
     */
    @Test
    void aModeCannotHandOnMoreThanItWasGiven() {
        ModeTable table = new ModeTable().put(new HandsOver("a", "b", 5f)).put(new Stays("b"));
        MoveState state = new MoveState();
        state.modeId = "a";
        Aging move = new Aging(1f);
        state.layered.add(move);

        step(state, table);

        assertEquals("b", state.modeId);
        assertEquals(DT, move.elapsed, 1e-5f, "one tick long, not five");
    }

    /**
     * ⚠️ Nor NaN, which turned the body by NaN and aged every move by it — for good, since nothing
     * recovers from a NaN angle. Clamped in {@code FMath::Clamp}'s order, a NaN hands the whole
     * slice on, as it does in Unreal.
     */
    @Test
    void aModeHandingOnNaNTurnsAndAgesNothingByIt() {
        ModeTable table =
                new ModeTable().put(new HandsOver("a", "b", Float.NaN)).put(new Stays("b"));
        MoveState state = new MoveState();
        state.modeId = "a";
        state.yaw = 30f;
        Aging move = new Aging(1f);
        state.layered.add(move);

        step(state, table);

        assertEquals("b", state.modeId);
        assertEquals(30f, state.yaw, 0f, "not turned, and above all not NaN");
        assertEquals(2, move.askedAt.size(), "the next mode had the slice, as Unreal's clamp gives it");
        assertEquals(DT, move.elapsed, 1e-5f, "and the tick is one tick long");
    }
}
