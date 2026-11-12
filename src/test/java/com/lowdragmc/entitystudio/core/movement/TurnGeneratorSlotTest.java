package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import com.lowdragmc.entitystudio.core.movement.turn.LinearTurnGenerator;
import com.lowdragmc.entitystudio.core.movement.turn.TurnGenerator;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>The slot, not the arithmetic</b> — that a movement mode's own {@link TurnGenerator} is asked,
 * and that it replaces the default rule rather than being added to it.
 *
 * <h2>⚠️⚠️⚠️ Why this exists as its own test</h2>
 *
 * <p>The failure this repository keeps repeating is <i>"the rule was transcribed and the extension
 * point was never wired up"</i> — a mixer that was hardcoded, a handle-adoption method with no
 * callers, an editor node nothing could place. Every one of those had a green test of the rule
 * beside it. A generator whose maths is perfect and whose slot the solver never reads would pass
 * {@code TurnGeneratorTest} completely, so the slot needs a test that fails when nobody asks.
 *
 * <p>It is therefore deliberately driven by a generator written <b>here</b>, not by either of the
 * built-in ones: a test using {@code LinearTurnGenerator} would still pass if the solver quietly
 * went on computing the same linear turn itself.
 */
class TurnGeneratorSlotTest {

    /** Answers a constant, which nothing the solver could compute for itself would match. */
    private static final class ShoutingTurnGenerator extends TurnGenerator {
        static final float ANSWER = 12345f;
        int asked;
        float sawTargetYaw = Float.NaN;

        @Override
        public String id() {
            return "test:shouting";
        }

        @Override
        public Vector3f getTurn(
                float targetYaw,
                float targetPitch,
                float targetRoll,
                MoveState state,
                MoveInput input,
                MoveEnv env,
                SharedSettings settings,
                float dt,
                ProposedMove proposed,
                Vector3f out) {
            asked++;
            sawTargetYaw = targetYaw;
            return out.set(0f, ANSWER, 0f);
        }

        @Override
        protected String writeFields() {
            return "";
        }

        @Override
        protected void readFields(String[] fields) {}

        @Override
        public TurnGenerator copy() {
            return new ShoutingTurnGenerator();
        }
    }

    /** Walking, with a slot that can be filled — what an authored mode would look like. */
    private static final class TurningWalk extends WalkingMode {
        TurnGenerator generator;

        @Override
        public TurnGenerator turnGenerator() {
            return generator;
        }
    }

    private static final class Nowhere implements MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult out) {
            out.reset();
            out.moved.set(delta);
            out.onGround = true;
        }
    }

    private static MoveState standing() {
        MoveState state = new MoveState();
        state.modeId = MovementModes.WALKING;
        return state;
    }

    private static MoveInput facing(float orientationYaw) {
        MoveInput input = new MoveInput();
        input.intent.set(0f, 0f, 1f);
        Orientation.forward(orientationYaw, 0f, input.orientationIntent);
        return input;
    }

    @Test
    void theModesOwnGeneratorIsAskedAndItsAnswerIsWhatTheBodyTurnsBy() {
        TurningWalk walking = new TurningWalk();
        ShoutingTurnGenerator shouting = new ShoutingTurnGenerator();
        walking.generator = shouting;
        ModeTable modes = new ModeTable().put(walking).starting(MovementModes.WALKING);

        MoveState state = standing();
        MoveSolver.step(
                state,
                facing(90f),
                new MoveEnv(),
                SharedSettings.defaults(),
                modes,
                new Nowhere(),
                new MoveSolver.Scratch());

        assertEquals(1, shouting.asked, "the solver must ask the mode's generator");
        assertEquals(
                90f,
                shouting.sawTargetYaw,
                1e-3f,
                "and hand it where the body is being asked to face, not where it already is");
    }

    /**
     * ⭐ Unreal's ordering, which is what makes the slot mean anything: the shared helper fills a
     * turn in and the generator <b>replaces</b> it ({@code WalkingMode.cpp:116-119}). A generator
     * whose answer were added to the default would be a body turning at some third speed nobody
     * authored.
     */
    @Test
    void theGeneratorReplacesTheDefaultRuleRatherThanAddingToIt() {
        TurningWalk walking = new TurningWalk();
        walking.generator = new ShoutingTurnGenerator();
        ModeTable modes = new ModeTable().put(walking).starting(MovementModes.WALKING);

        MoveState state = standing();
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turningRate = 30f; // the default rule would produce this, and must not
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        MoveSolver.step(state, facing(90f), new MoveEnv(), settings, modes, new Nowhere(), scratch);

        assertEquals(
                ShoutingTurnGenerator.ANSWER,
                scratch.proposed.angularYaw,
                1e-3f,
                "the generator's answer, whole — not summed with the default, not clamped by it");
    }

    /**
     * ⚠️ Null is "use the default", not "do not turn" — the distinction every mode that does not
     * declare a generator depends on.
     */
    @Test
    void aModeWithNoGeneratorStillTurnsAtTheSettingsRate() {
        ModeTable modes = new ModeTable().put(new WalkingMode()).starting(MovementModes.WALKING);
        MoveState state = standing();
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turningRate = 30f;
        MoveSolver.Scratch scratch = new MoveSolver.Scratch();

        MoveSolver.step(state, facing(90f), new MoveEnv(), settings, modes, new Nowhere(), scratch);

        assertEquals(
                30f,
                scratch.proposed.angularYaw,
                1e-3f,
                "a mode with an empty slot turns by the settings' rate, as it always did");
    }

    @Test
    void aBuiltInGeneratorCanBeDroppedIntoTheSlotAndChangesHowTheBodyTurns() {
        TurningWalk snapping = new TurningWalk();
        LinearTurnGenerator linear = new LinearTurnGenerator();
        linear.headingRate = -1f; // Unreal's "snap" convention
        snapping.generator = linear;
        ModeTable modes = new ModeTable().put(snapping).starting(MovementModes.WALKING);

        MoveState state = standing();
        SharedSettings settings = SharedSettings.defaults();
        settings.characterMovement().turningRate = 30f; // slow, and deliberately ignored
        MoveSolver.step(state, facing(90f), new MoveEnv(), settings, modes, new Nowhere(), new MoveSolver.Scratch());

        assertEquals(90f, state.yaw, 0.5f, "a snapping generator arrives inside one tick");
    }
}
