package com.lowdragmc.entitystudio.core.movement.turn;

import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_CONST;
import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_CTX;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.movement.ModeTable;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveExecutor;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSolver;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphContext;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphResult;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.modes.WalkingMode;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>The blueprint half of the turn generator feature</b> — that a rule an author drew is asked,
 * and that its answer is what the body turns by.
 *
 * <p>Unreal ships {@code UBlueprintableTurnGenerator} beside the two native generators for exactly
 * this reason, and the thing worth testing is the same thing that keeps going missing in this
 * project: not the arithmetic, but <b>whether anything reaches the author's rule at all</b>.
 */
class GraphTurnGeneratorTest {

    private static final float DT = 0.05f;
    private static final float[] CONSTANTS = {0f, 1f, -1f, 777f};

    private static final class Library implements MoveGraphAssets {
        private final List<CompiledMoveGraph> graphs = new ArrayList<>();

        CompiledMoveGraph add(CompiledMoveGraph graph) {
            graphs.add(graph);
            return graph;
        }

        /** What a recompile does: the same reference, a different object. */
        void replace(CompiledMoveGraph graph) {
            graphs.removeIf(existing -> existing.ref().equals(graph.ref()));
            graphs.add(graph);
        }

        @Override
        public CompiledMoveGraph graph(String ref) {
            for (CompiledMoveGraph graph : graphs) {
                if (graph.ref().equals(ref)) {
                    return graph;
                }
            }
            return null;
        }
    }

    private final Library library = new Library();
    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove proposed = new ProposedMove();
    private final Vector3f out = new Vector3f();

    private CompiledMoveGraph compile(String ref, ExprProgram generate) {
        return library.add(new CompiledMoveGraph(
                ref,
                generate,
                null,
                null,
                new String[0],
                new float[0],
                new float[0],
                MoveMixMode.OVERRIDE_VELOCITY,
                0,
                0.5f,
                new FinishVelocity(),
                List.of()));
    }

    // ⚠️ The destination registers are named, not counted. MoveGraphResult orders them
    // VELOCITY_X/Y/Z then ANGULAR_YAW, ANGULAR_PITCH, ANGULAR_ROLL — yaw BEFORE pitch — and the
    // first version of this file assumed the other order, wrote its constant into the pitch slot
    // and read nothing out of the yaw one. Three tests failed identically, which is what a layout
    // mistake looks like when the numbers are spelled out by hand.

    /** Answers a constant heading rate, and nothing else — the smallest rule that is a rule. */
    private CompiledMoveGraph constantTurn() {
        return compile(
                "es:test/turn",
                new ExprProgram(
                        new short[] {
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_X, // unread by this seam
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_Y,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_Z,
                            OP_LOAD_CONST, 3, 0, MoveGraphResult.ANGULAR_YAW, // 777 deg/s
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.ANGULAR_PITCH,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.ANGULAR_ROLL,
                            OP_LOAD_CONST, 1, 0, MoveGraphResult.CONTRIBUTED,
                            OP_LOAD_CONST, 2, 0, MoveGraphResult.MODE,
                        },
                        CONSTANTS,
                        MoveGraphResult.SIZE,
                        0,
                        MoveGraphResult.SIZE));
    }

    /** Answers the target yaw itself, which only a graph that can READ the target can do. */
    private CompiledMoveGraph echoTheTarget() {
        return compile(
                "es:test/echo",
                new ExprProgram(
                        new short[] {
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_X,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_Y,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.VELOCITY_Z,
                            OP_LOAD_CTX, MoveGraphContext.TARGET_YAW, 0, MoveGraphResult.ANGULAR_YAW,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.ANGULAR_PITCH,
                            OP_LOAD_CONST, 0, 0, MoveGraphResult.ANGULAR_ROLL,
                            OP_LOAD_CONST, 1, 0, MoveGraphResult.CONTRIBUTED,
                            OP_LOAD_CONST, 2, 0, MoveGraphResult.MODE,
                        },
                        CONSTANTS,
                        MoveGraphResult.SIZE,
                        0,
                        MoveGraphResult.SIZE));
    }

    private GraphTurnGenerator generatorFor(CompiledMoveGraph graph) {
        GraphTurnGenerator generator = new GraphTurnGenerator();
        generator.graphRef = graph.ref();
        env.moveGraphs = library;
        return generator;
    }

    @Test
    void theAuthoredRuleIsAskedAndItsAnswerIsTheTurn() {
        GraphTurnGenerator generator = generatorFor(constantTurn());
        generator.getTurn(90f, 0f, 0f, state, input, env, settings, DT, proposed, out);
        assertEquals(777f, out.y, 1e-3f, "the graph's answer, whole");
        assertEquals(0f, out.x, 1e-3f);
        assertEquals(0f, out.z, 1e-3f);
    }

    /**
     * ⭐⭐⭐ The argument {@code GetTurn} exists to be given. Without the frame slot the graph has no
     * way to name it, and a generator that cannot see where it is being asked to face can only ever
     * be a constant.
     */
    @Test
    void theGraphCanReadTheTargetOrientationItWasHanded() {
        GraphTurnGenerator generator = generatorFor(echoTheTarget());
        generator.getTurn(123f, 0f, 0f, state, input, env, settings, DT, proposed, out);
        assertEquals(123f, out.y, 1e-3f, "the target reached the graph");

        generator.getTurn(-45f, 0f, 0f, state, input, env, settings, DT, proposed, out);
        assertEquals(-45f, out.y, 1e-3f, "and it is this tick's, not the one it was bound with");
    }

    /**
     * ⚠️ A graph this side does not have turns the body <b>nothing</b>, rather than falling back to
     * the settings' rate. A mode that was given a generator has said what it wants; turning at some
     * other speed because an asset failed to resolve is the sort of nearly-right that is found
     * months later.
     */
    @Test
    void aGraphThatCannotBeResolvedTurnsNothing() {
        GraphTurnGenerator generator = new GraphTurnGenerator();
        generator.graphRef = "es:test/absent";
        env.moveGraphs = library;
        generator.getTurn(90f, 0f, 0f, state, input, env, settings, DT, proposed, out);
        assertEquals(0f, out.y, 1e-6f);

        GraphTurnGenerator unset = new GraphTurnGenerator();
        unset.getTurn(90f, 0f, 0f, state, input, new MoveEnv(), settings, DT, proposed, out);
        assertEquals(
                0f,
                unset.getTurn(90f, 0f, 0f, state, input, new MoveEnv(), settings, DT, proposed, out).y,
                1e-6f,
                "and so does one with no graph named at all");
    }

    /** A walking mode with a slot that can be filled — what an authored mode looks like. */
    private static final class TurningWalk extends WalkingMode {
        TurningWalk(TurnGenerator generator) {
            setTurnGenerator(generator);
        }
    }

    private static final class Nowhere implements MoveExecutor {
        @Override
        public void sweep(Vector3f delta, SweepResult result) {
            result.reset();
            result.moved.set(delta);
            result.onGround = true;
        }
    }

    /**
     * ⭐⭐⭐ <b>End to end</b>: an authored graph, dropped into a stock mode's slot through the Java
     * API, and the body turns by what it said. Every other test here could pass with the solver
     * never asking a mode for its generator.
     */
    @Test
    void anAuthoredRuleInAStockModesSlotTurnsTheBody() {
        GraphTurnGenerator generator = generatorFor(constantTurn());
        ModeTable modes = new ModeTable().put(new TurningWalk(generator)).starting(MovementModes.WALKING);

        state.modeId = MovementModes.WALKING;
        input.intent.set(0f, 0f, 1f);
        com.lowdragmc.entitystudio.core.movement.Orientation.forward(90f, 0f, input.orientationIntent);

        MoveSolver.Scratch scratch = new MoveSolver.Scratch();
        MoveSolver.step(state, input, env, settings, modes, new Nowhere(), scratch);

        assertEquals(
                777f,
                scratch.proposed.angularYaw,
                1e-3f,
                "the graph's turn reached the proposal through the mode's slot");
    }

    /**
     * ⭐⭐⭐ <b>Editing the drawing reaches a body that already exists.</b>
     *
     * <p>⚠️⚠️⚠️ This generator lives on a movement mode, which lives on a prefab, which lives as
     * long as the entity does — so a reference it resolved once and kept was a reference it kept
     * <b>forever</b>. Save a change to the graph and every character already standing in the world
     * went on turning by the old program; only a re-spawn picked it up. The layer below is the
     * cache and it re-keys on the asset's own tag for exactly this reason; a second cache on top,
     * keyed by name, undid that.
     *
     * <p>Modelled the way the real library behaves: a recompile replaces the entry under the same
     * reference with a <b>different object</b>, which is the signal this seam is allowed to use.
     */
    @Test
    void recompilingTheGraphUnderTheSameReferenceReachesAGeneratorThatIsAlreadyRunning() {
        GraphTurnGenerator generator = generatorFor(constantTurn());
        assertEquals(777f, turn(generator).y, 1e-3f);

        library.replace(compileTurning("es:test/turn", 2)); // the author edits and saves

        assertEquals(
                CONSTANTS[2], turn(generator).y, 1e-3f, "the edit reached a generator that had already bound once");
    }

    /** The same shape as {@link #constantTurn()}, with the yaw taken from another constant. */
    private CompiledMoveGraph compileTurning(String ref, int constant) {
        return new CompiledMoveGraph(
                ref,
                new ExprProgram(
                        new short[] {
                            OP_LOAD_CONST,
                            (short) constant,
                            0,
                            MoveGraphResult.ANGULAR_YAW,
                            OP_LOAD_CONST,
                            1,
                            0,
                            MoveGraphResult.CONTRIBUTED,
                        },
                        CONSTANTS,
                        MoveGraphResult.SIZE,
                        0,
                        MoveGraphResult.SIZE),
                null,
                null,
                new String[0],
                new float[0],
                new float[0],
                MoveMixMode.OVERRIDE_VELOCITY,
                0,
                0.5f,
                new FinishVelocity(),
                List.of());
    }

    private Vector3f turn(GraphTurnGenerator generator) {
        return generator.getTurn(0f, 0f, 0f, state, input, env, settings, DT, proposed, out);
    }
}
