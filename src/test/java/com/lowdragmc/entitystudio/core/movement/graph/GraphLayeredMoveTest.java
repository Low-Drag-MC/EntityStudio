package com.lowdragmc.entitystudio.core.movement.graph;

import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_ADD;
import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_CONST;
import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_CTX;
import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_LOAD_PARAM;
import static com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram.OP_MOV;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.state.ESStateBytes;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>A layered move that somebody authored rather than wrote</b> — the runtime half, with the
 * programs hand-assembled so that no compiler sits between the assertion and the thing asserted.
 *
 * <p>The graphs here are the shapes real moves have: a constant push (Unreal's
 * {@code FLayeredMove_LinearVelocity}), one that counts (its {@code MultiJump}), one that reads the
 * frame. What is being tested is not the arithmetic — {@code ExprProgramTest} owns that — but the
 * <b>contract around it</b>: that state is an output, that a snapshot of it rolls back, that a
 * graph this side does not have is inert, and that the whole thing survives the wire.
 */
class GraphLayeredMoveTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    /** {@code constants[0]} is 0, {@code [1]} is 1 and {@code [2]} is −1 in every program below. */
    private static final float[] CONSTANTS = {0f, 1f, -1f};

    /** A library holding exactly the graphs a test put in it. */
    private static final class Library implements MoveGraphAssets {
        private final List<CompiledMoveGraph> graphs = new ArrayList<>();

        CompiledMoveGraph add(CompiledMoveGraph graph) {
            graphs.add(graph);
            return graph;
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

    private MoveMixMode generate(LayeredMoveGroup group, float dt) {
        input.dt = dt;
        out.reset();
        return group.generate(
                        state, input, env, settings, new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out)
                ? out.mixMode
                : null;
    }

    private CompiledMoveGraph compile(String ref, ExprProgram generate, int stateCount, int parameterCount) {
        // no named parameters: these graphs are hand-assembled programs, and naming the slots is
        // the compiler's job — what is under test here is the runtime contract above it
        return library.add(new CompiledMoveGraph(
                ref,
                generate,
                null,
                null,
                new String[0],
                new float[parameterCount],
                new float[stateCount],
                MoveMixMode.OVERRIDE_VELOCITY,
                0,
                0.5f,
                new FinishVelocity(),
                List.of()));
    }

    /**
     * {@code velocity.y = parameters[0]}, every tick — the shape of a constant push, and the
     * smallest graph that is a move at all.
     */
    private CompiledMoveGraph constantPush() {
        return compile(
                "es:test/push",
                new ExprProgram(
                        new short[] {
                            OP_LOAD_CONST, 0, 0, 0, // velocity.x = 0
                            OP_LOAD_PARAM, 0, 0, 1, // velocity.y = the parameter
                            OP_LOAD_CONST, 0, 0, 2, // velocity.z = 0
                            OP_LOAD_CONST, 0, 0, 3, // no turn
                            OP_LOAD_CONST, 0, 0, 4,
                            OP_LOAD_CONST, 0, 0, 5,
                            OP_LOAD_CONST, 1, 0, 6, // contributed
                            OP_LOAD_CONST, 2, 0, 7, // and no mode is asked for
                        },
                        CONSTANTS,
                        8,
                        0,
                        MoveGraphResult.SIZE),
                0,
                1);
    }

    @Test
    void anAuthoredGraphPushesTheBody() {
        env.moveGraphs = library;
        GraphLayeredMove move = GraphLayeredMove.of(constantPush());
        move.setParameter(0, 9f);

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        assertEquals(
                MoveMixMode.OVERRIDE_VELOCITY,
                generate(group, 0.05f),
                "the mix mode the graph was authored with reaches the mixer");
        assertEquals(9f, out.velocity.y, 1e-6f);
        assertEquals(0f, out.velocity.x, 1e-6f);
    }

    /**
     * ⭐⭐⭐ <b>State is an output.</b>
     *
     * <p>The graph answers a proposal <i>and</i> what it will be carrying next tick, and the runtime
     * is what stores it. This counts: the velocity it proposes is what it counted up to, so a
     * reading that climbs is a reading that the second half of the result block came back.
     *
     * <p>Unreal mutates its instanced data in place. We cannot — see {@link MoveGraphResult} — and
     * this is the test that says the alternative works at all.
     */
    @Test
    void theGraphsOwnStateComesBackAsPartOfTheAnswer() {
        env.moveGraphs = library;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(counter()));

        for (int tick = 0; tick < 5; tick++) {
            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, generate(group, 0.05f), "tick " + tick);
            assertEquals(tick, out.velocity.y, 1e-6f, "tick " + tick + " should propose what it had counted to");
        }
    }

    /**
     * {@code velocity.y = state[0]}, and {@code state[0] += 1} — Unreal's {@code MultiJump} keeps
     * its remaining jumps exactly like this.
     *
     * <p>⚠️ With no parameters, the state block starts at parameter index 0: the program reads one
     * block and the compiler is what knows which half a slot is in. See
     * {@code GraphLayeredMove.withState}.
     */
    private CompiledMoveGraph counter() {
        return compile(
                "es:test/counter",
                new ExprProgram(
                        new short[] {
                            OP_LOAD_PARAM, 0, 0, 9, // r9 = the state coming in
                            OP_LOAD_CONST, 1, 0, 10, // r10 = 1
                            OP_LOAD_CONST, 0, 0, 0,
                            OP_MOV, 9, 0, 1, // velocity.y = the count so far
                            OP_LOAD_CONST, 0, 0, 2,
                            OP_LOAD_CONST, 0, 0, 3,
                            OP_LOAD_CONST, 0, 0, 4,
                            OP_LOAD_CONST, 0, 0, 5,
                            OP_LOAD_CONST, 1, 0, 6,
                            OP_LOAD_CONST, 2, 0, 7,
                            OP_ADD, 9, 10, 8, // and the state going out is one more
                        },
                        CONSTANTS,
                        11,
                        0,
                        MoveGraphResult.SIZE + 1),
                1,
                0);
    }

    /**
     * ⭐⭐⭐ <b>And because it is an output, a rollback restores it.</b>
     *
     * <p>This is the assertion the whole design exists for. A correction hands the mover a state
     * from some earlier tick and the inputs since; replaying has to arrive at the same place. A
     * graph that wrote to its own fields would be reading the present on the second pass, and the
     * replay would diverge — silently, and only under packet loss.
     */
    @Test
    void aSnapshotOfAnAuthoredMoveReplaysToTheSameAnswer() {
        env.moveGraphs = library;
        LayeredMoveGroup live = new LayeredMoveGroup();
        live.add(GraphLayeredMove.of(counter()));

        generate(live, 0.05f);
        generate(live, 0.05f);
        generate(live, 0.05f);

        LayeredMoveGroup snapshot = new LayeredMoveGroup();
        snapshot.copyFrom(live);

        List<Float> original = new ArrayList<>();
        for (int tick = 0; tick < 4; tick++) {
            generate(live, 0.05f);
            original.add(out.velocity.y);
        }

        LayeredMoveGroup replayed = new LayeredMoveGroup();
        replayed.copyFrom(snapshot);
        for (int tick = 0; tick < 4; tick++) {
            generate(replayed, 0.05f);
            assertEquals(
                    original.get(tick),
                    out.velocity.y,
                    0f,
                    "replayed tick " + tick + " must reach the same answer, exactly");
        }

        // and the snapshot itself was not advanced by either run — it is a state, not a view
        LayeredMoveGroup again = new LayeredMoveGroup();
        again.copyFrom(snapshot);
        generate(again, 0.05f);
        assertEquals(original.get(0), out.velocity.y, 0f);
    }

    /** The frame reaches the program: this one proposes whatever the body's own speed is. */
    @Test
    void theGraphCanReadTheMovementFrame() {
        env.moveGraphs = library;
        compile(
                "es:test/frame",
                new ExprProgram(
                        new short[] {
                            OP_LOAD_CONST, 0, 0, 0,
                            OP_LOAD_CTX, MoveGraphContext.HORIZONTAL_SPEED, 0, 1,
                            OP_LOAD_CONST, 0, 0, 2,
                            OP_LOAD_CONST, 0, 0, 3,
                            OP_LOAD_CONST, 0, 0, 4,
                            OP_LOAD_CONST, 0, 0, 5,
                            OP_LOAD_CONST, 1, 0, 6,
                            OP_LOAD_CONST, 2, 0, 7,
                        },
                        CONSTANTS,
                        8,
                        0,
                        MoveGraphResult.SIZE),
                0,
                0);

        state.velocity.set(3f, 99f, 4f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(library.graph("es:test/frame")));

        generate(group, 0.05f);
        assertEquals(5f, out.velocity.y, 1e-5f, "3-4-5, and the vertical is not in a horizontal speed");
    }

    /**
     * ⚠️ A graph this side does not have contributes nothing <b>and gets out of the way</b>.
     *
     * <p>A server may ship an asset a client does not, and the move still replicates. Lingering
     * would hold one of {@code MAX_MOVES} for ever with something that can never run.
     */
    @Test
    void aGraphThisSideDoesNotHaveIsInertRatherThanFatal() {
        env.moveGraphs = library;
        GraphLayeredMove move = new GraphLayeredMove();
        move.graphRef = "es:test/absent";
        move.duration = -1f; // would never expire on its own

        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);

        assertNull(generate(group, 0.05f), "nothing contributed");
        assertNull(generate(group, 0.05f), "and it is gone rather than retried for ever");
        assertTrue(group.isEmpty());
    }

    /** No library at all — a mover in a world that resolves nothing. Same answer, no exception. */
    @Test
    void noLibraryIsTheSameAsNoGraph() {
        env.moveGraphs = null;
        LayeredMoveGroup group = new LayeredMoveGroup();
        GraphLayeredMove move = GraphLayeredMove.of(constantPush());
        move.duration = -1f;
        group.add(move);

        assertNull(generate(group, 0.05f));
        // dropped at the top of the NEXT round, which is where the group drops anything finished
        assertNull(generate(group, 0.05f));
        assertTrue(group.isEmpty());
    }

    /**
     * ⚠️ The reference, the parameters and the state, exactly — {@code elapsed} included.
     *
     * <p>{@link com.lowdragmc.entitystudio.core.movement.layered.LayeredMove} says why: a move that
     * serialises its inputs and forgets its progress restarts on every correction.
     */
    @Test
    void anAuthoredMoveSurvivesTheWire() {
        env.moveGraphs = library;
        GraphLayeredMove move = GraphLayeredMove.of(counter());
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        generate(group, 0.05f);
        generate(group, 0.05f);

        ESStateBytes bytes = new ESStateBytes(64);
        move.write(bytes);
        GraphLayeredMove read = new GraphLayeredMove();
        read.read(ESStateBytes.reading(bytes.toByteArray()));

        assertEquals("es:test/counter", read.graphRef);
        assertEquals(0.1f, read.elapsed, 1e-6f);
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, read.mixMode);

        // and it carries on counting from where the original had got to rather than from zero
        LayeredMoveGroup landed = new LayeredMoveGroup();
        landed.add(read);
        generate(landed, 0.05f);
        assertEquals(2f, out.velocity.y, 1e-6f);
    }

    /** A copy is independent: advancing one must not advance the other. */
    @Test
    void aCopyDoesNotShareItsState() {
        env.moveGraphs = library;
        GraphLayeredMove move = GraphLayeredMove.of(counter());
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        generate(group, 0.05f);

        GraphLayeredMove copy = (GraphLayeredMove) move.copy();
        LayeredMoveGroup other = new LayeredMoveGroup();
        other.add(copy);
        generate(other, 0.05f);
        generate(other, 0.05f);

        generate(group, 0.05f);
        assertEquals(1f, out.velocity.y, 1e-6f, "the original is on its second tick, not its fourth");
        assertFalse(move == copy);
    }
}
