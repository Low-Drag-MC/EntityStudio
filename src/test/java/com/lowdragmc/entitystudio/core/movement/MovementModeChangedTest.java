package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Unreal's {@code OnMovementModeChanged} — told of every change of mode as the tick makes it, after the new mode has
 * been entered ({@code UMovementModeStateMachine::AdvanceToNextMode}).
 */
class MovementModeChangedTest {

    private static final float DT = 0.05f;

    /** Writes down when it was entered, beside what the listener is told. */
    private record Entered(String id, List<String> heard) implements MovementMode {
        @Override
        public void onEnter(MoveState state, String from, MoveEnv env) {
            heard.add("entered " + id);
        }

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

    /** Hands the rest of the tick to {@code next}. */
    private record HandsOver(String id, String next) implements MovementMode {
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
            proposed.requestMode(next, input.dt / 2f);
        }
    }

    private static MoveInput tick() {
        MoveInput input = new MoveInput();
        input.dt = DT;
        return input;
    }

    /** Told which mode it left and which it is in — after the one it is in was entered. */
    @Test
    void theListenerIsToldAfterTheNewModeIsEntered() {
        List<String> heard = new ArrayList<>();
        ModeTable table = new ModeTable().put(new HandsOver("a", "b")).put(new Entered("b", heard));
        MoveState state = new MoveState();
        state.modeId = "a";
        MoveEnv env = new MoveEnv();
        env.modeChanged = (previous, next) -> heard.add("changed " + previous + " -> " + next);

        MoveSolver.step(state, tick(), env, SharedSettings.defaults(), table, Worlds.NOWHERE, new MoveSolver.Scratch());

        assertEquals(List.of("entered b", "changed a -> b"), heard);
    }

    /**
     * A prediction runs the modes on a copy, and a mode it only predicted the body into is no
     * change of the body's: the listener is the body's, and a copy of its environment does not
     * carry it.
     */
    @Test
    void aPredictionIsNotAChangeOfTheBodys() {
        List<String> heard = new ArrayList<>();
        ModeTable table = new ModeTable().put(new HandsOver("a", "b")).put(new Entered("b", new ArrayList<>()));
        MoveState state = new MoveState();
        state.modeId = "a";
        MoveEnv env = new MoveEnv();
        env.modeChanged = (previous, next) -> heard.add("changed " + previous + " -> " + next);

        MoveTrajectory out = new MoveTrajectory(2);
        MovePredictor.predict(
                state, tick(), env, SharedSettings.defaults(), table, DT, 2, new MovePredictor.Scratch(), out);

        assertEquals("b", out.modeAt(0), "the prediction did change mode");
        assertEquals(List.of(), heard, "and the body was not told it had");
    }
}
