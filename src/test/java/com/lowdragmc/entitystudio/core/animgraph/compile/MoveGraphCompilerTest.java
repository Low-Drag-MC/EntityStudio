package com.lowdragmc.entitystudio.core.animgraph.compile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import com.lowdragmc.entitystudio.core.movement.graph.MoveGraphAssets;
import com.lowdragmc.entitystudio.core.movement.layered.FinishVelocity;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * <b>An authored movement graph, from IR to a moving body</b> — the whole of what a person drawing
 * one is buying.
 *
 * <p>{@code GraphLayeredMoveTest} runs hand-assembled programs, which proves the runtime contract
 * with no compiler in the way. This proves the other half: that a <b>graph</b> becomes one of those
 * programs, and that the rules the compiler is responsible for — an unwired pin, a state variable
 * nobody set, a mode that does not exist — come out the way the notes say they do.
 *
 * <p>The graphs are built as IR directly. That is the persisted form, so building it here rather
 * than driving the editor is testing what is actually saved, and it costs no UI.
 */
class MoveGraphCompilerTest {

    private final MoveState state = new MoveState();
    private final MoveInput input = new MoveInput();
    private final MoveEnv env = new MoveEnv();
    private final SharedSettings settings = SharedSettings.defaults();
    private final ProposedMove out = new ProposedMove();

    // ---- building IR by hand ----

    private final List<IRNode> nodes = new ArrayList<>();
    private final List<IRWire> wires = new ArrayList<>();

    private IRNode node(String typeId, Map<String, Object> options) {
        IRNode node = new IRNode(UUID.randomUUID(), typeId, options);
        nodes.add(node);
        return node;
    }

    /** A reading off the movement frame, by the name {@code MoveGraphContext} knows it as. */
    private IRNode reading(String name) {
        return node(NodeTypeIds.MOVE_CONTEXT, Map.of("reading", name));
    }

    private IRNode variable(String name) {
        return node(NodeTypeIds.VAR_GET, Map.of("var", name));
    }

    private void wire(IRNode from, String fromPort, IRNode to, String toPort) {
        wires.add(new IRWire(from.id(), fromPort, to.id(), toPort));
    }

    private IRGraph graph() {
        IRGraph built = new IRGraph(
                IRGraph.CURRENT_VERSION, "move_graph", List.copyOf(nodes), List.copyOf(wires), List.of(), Map.of());
        nodes.clear();
        wires.clear();
        return built;
    }

    private static ParameterTable table(String[] names, VarType[] types, float[] defaults) {
        return new ParameterTable(names, types, defaults);
    }

    private static MoveGraphCompiler.Settings plainSettings() {
        return new MoveGraphCompiler.Settings(
                MoveMixMode.OVERRIDE_VELOCITY, 0, 1f, new FinishVelocity(), new String[0]);
    }

    private final CompileReport report = new CompileReport();

    private CompiledMoveGraph compile(IRGraph generate, ParameterTable table, int stateVariables) {
        return MoveGraphCompiler.compile("es:test/graph", generate, table, stateVariables, plainSettings(), report);
    }

    /** Runs a compiled graph for one tick and hands back what it proposed. */
    private MoveMixMode run(CompiledMoveGraph compiled, float dt) {
        env.moveGraphs = ref -> compiled;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        input.dt = dt;
        out.reset();
        return mixed(group);
    }

    /** One generate with the default mixer: the combination's mix mode, or null when nothing ran. */
    private MoveMixMode mixed(LayeredMoveGroup group) {
        return group.generate(
                        state, input, env, settings, new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out)
                ? out.mixMode
                : null;
    }

    // ---- the tests ----

    /** The smallest graph that is a move: read the body's own velocity, propose it back. */
    @Test
    void aGraphCompilesAndProposesWhatItReads() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        wire(reading("velocity"), "out", proposed, "velocity");

        CompiledMoveGraph compiled = compile(graph(), table(new String[0], new VarType[0], new float[0]), 0);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());

        state.velocity.set(1f, 2f, 3f);
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, run(compiled, 0.05f));
        assertEquals(1f, out.velocity.x, 1e-6f);
        assertEquals(2f, out.velocity.y, 1e-6f);
        assertEquals(3f, out.velocity.z, 1e-6f);
    }

    /**
     * ⚠️ An unwired {@code contributed} means <b>yes</b>.
     *
     * <p>A graph with a Proposed Move node in it means to propose something. Defaulting the other
     * way would make the common case wire a constant true, and forgetting it would produce a move
     * that runs, replicates and does nothing.
     */
    @Test
    void aProposalWithNothingWiredToContributedStillContributes() {
        node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        CompiledMoveGraph compiled = compile(graph(), table(new String[0], new VarType[0], new float[0]), 0);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, run(compiled, 0.05f), "it contributed");
        assertEquals(0f, out.velocity.y, 1e-6f, "a stop, which is what it proposed");
    }

    /** The graph's exposed parameters reach it, by name. */
    @Test
    void anExposedParameterReachesTheProgram() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        IRNode height = variable("upwards");
        IRNode vector = node(NodeTypeIds.EXPR_MAKE_VECTOR, Map.of());
        wire(height, "out", vector, "y");
        wire(vector, "out", proposed, "velocity");

        ParameterTable params = table(new String[] {"upwards"}, new VarType[] {VarType.FLOAT}, new float[] {7f});
        CompiledMoveGraph compiled = compile(graph(), params, 0);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());

        assertEquals(1, compiled.parameterCount());
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, run(compiled, 0.05f));
        assertEquals(7f, out.velocity.y, 1e-6f, "the authored default");
    }

    /**
     * ⭐⭐⭐ <b>State, through the compiler</b>: a variable a {@code Set State} node advances, read
     * back the next tick.
     *
     * <p>This is the shape of Unreal's {@code MultiJump} keeping its remaining jumps, and it is the
     * compiler half of what {@code GraphLayeredMoveTest} proves about the runtime — that the second
     * part of the result block is the graph's own state and that the runtime stores it.
     */
    @Test
    void aStateVariableAdvancesAndIsReadBackNextTick() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        IRNode count = variable("count");
        IRNode vector = node(NodeTypeIds.EXPR_MAKE_VECTOR, Map.of());
        wire(count, "out", vector, "y");
        wire(vector, "out", proposed, "velocity");

        // a constant is a literal typed into an unwired pin — this compiler has no Const node
        IRNode sum = node(NodeTypeIds.EXPR_ADD, Map.of("pin.b", 1f));
        wire(count, "out", sum, "a");
        IRNode set = node(NodeTypeIds.MOVE_SET_STATE, Map.of("var", "count"));
        wire(sum, "out", set, "value");

        ParameterTable params = table(new String[] {"count"}, new VarType[] {VarType.FLOAT}, new float[] {0f});
        CompiledMoveGraph compiled = compile(graph(), params, 1);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());
        assertEquals(0, compiled.parameterCount(), "it is all state, no parameters");
        assertEquals(1, compiled.stateCount());

        env.moveGraphs = ref -> compiled;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        for (int tick = 0; tick < 4; tick++) {
            input.dt = 0.05f;
            out.reset();
            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, mixed(group));
            assertEquals(tick, out.velocity.y, 1e-6f, "tick " + tick);
        }
    }

    /**
     * ⚠️⚠️ <b>A state variable nobody sets keeps its value</b> rather than being cleared.
     *
     * <p>The program answers the <i>whole</i> state block every tick, so a variable with no setter
     * has to compile to a read of itself. Without that, a graph updating one of its counters would
     * silently zero the others — which is the kind of thing nobody notices until the third one is
     * added.
     */
    @Test
    void aStateVariableWithNoSetterIsCarriedForward() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        IRNode kept = variable("kept");
        IRNode vector = node(NodeTypeIds.EXPR_MAKE_VECTOR, Map.of());
        wire(kept, "out", vector, "y");
        wire(vector, "out", proposed, "velocity");
        // and a second state variable that IS advanced, so the block is genuinely half-written
        IRNode touched = variable("touched");
        IRNode sum = node(NodeTypeIds.EXPR_ADD, Map.of("pin.b", 1f));
        wire(touched, "out", sum, "a");
        IRNode set = node(NodeTypeIds.MOVE_SET_STATE, Map.of("var", "touched"));
        wire(sum, "out", set, "value");

        ParameterTable params = table(
                new String[] {"kept", "touched"}, new VarType[] {VarType.FLOAT, VarType.FLOAT}, new float[] {5f, 0f});
        CompiledMoveGraph compiled = compile(graph(), params, 2);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());

        env.moveGraphs = ref -> compiled;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        for (int tick = 0; tick < 3; tick++) {
            input.dt = 0.05f;
            out.reset();
            mixed(group);
            assertEquals(
                    5f,
                    out.velocity.y,
                    1e-6f,
                    "tick " + tick + ": the untouched variable must stay at its declared default");
        }
    }

    /**
     * ⭐ <b>{@code Initial State} decides what an activation begins with</b> —
     * {@code ULayeredMoveLogic::OnStart}.
     *
     * <p>⚠️ It runs on the first <b>tick</b> rather than when the move was queued, so that it sees a
     * real frame. Here it reads one: the count starts at whatever the body's horizontal speed was
     * when the move first ran, which nothing knows at queue time.
     */
    @Test
    void anInitialStateNodeDecidesWhatAnActivationBeginsWith() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        IRNode count = variable("count");
        IRNode vector = node(NodeTypeIds.EXPR_MAKE_VECTOR, Map.of());
        wire(count, "out", vector, "y");
        wire(vector, "out", proposed, "velocity");

        IRNode initial = node(NodeTypeIds.MOVE_INITIAL_STATE, Map.of("var", "count"));
        wire(reading("horizontal_speed"), "out", initial, "value");

        ParameterTable params = table(new String[] {"count"}, new VarType[] {VarType.FLOAT}, new float[] {0f});
        CompiledMoveGraph compiled = compile(graph(), params, 1);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());

        state.velocity.set(3f, 0f, 4f);
        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, run(compiled, 0.05f));
        assertEquals(5f, out.velocity.y, 1e-5f, "it started at the speed it saw on its first tick");
    }

    /**
     * ⚠️ With no {@code Initial State} node the variable's <b>declared default</b> stands, not zero.
     *
     * <p>An author who typed a default meant it, and an activation is exactly where a default
     * applies. Zeroing it would make the default field on a state variable decorative.
     */
    @Test
    void aStateVariableWithNoInitialNodeStartsAtItsDeclaredDefault() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        IRNode count = variable("count");
        IRNode vector = node(NodeTypeIds.EXPR_MAKE_VECTOR, Map.of());
        wire(count, "out", vector, "y");
        wire(vector, "out", proposed, "velocity");

        ParameterTable params = table(new String[] {"count"}, new VarType[] {VarType.FLOAT}, new float[] {12f});
        CompiledMoveGraph compiled = compile(graph(), params, 1);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());

        assertEquals(MoveMixMode.OVERRIDE_VELOCITY, run(compiled, 0.05f));
        assertEquals(12f, out.velocity.y, 1e-6f);
    }

    /**
     * ⭐ <b>{@code Is Finished} ends the move on the graph's own terms</b>, ahead of its duration —
     * and it is the transition rule's own Result node, because it is the same question.
     */
    @Test
    void anIsFinishedNodeEndsTheMoveEarly() {
        node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        // finished once it has run for more than a tick and a half
        IRNode over = node(NodeTypeIds.EXPR_GT, Map.of("pin.b", 0.07f));
        wire(reading("elapsed"), "out", over, "a");
        IRNode result = node(NodeTypeIds.RESULT, Map.of());
        wire(over, "out", result, "in");

        CompiledMoveGraph compiled = compile(graph(), table(new String[0], new VarType[0], new float[0]), 0);
        assertNotNull(compiled, () -> "compile failed: " + report.errors());
        assertTrue(compiled.hasFinishedRule());

        env.moveGraphs = ref -> compiled;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        for (int tick = 0; tick < 2; tick++) {
            input.dt = 0.05f;
            out.reset();
            assertEquals(MoveMixMode.OVERRIDE_VELOCITY, mixed(group), "tick " + tick + " is still inside the rule");
        }
        // elapsed is 0.1 by now, which is past the bar
        input.dt = 0.05f;
        out.reset();
        assertNull(mixed(group), "the graph ended it");
        assertTrue(group.isEmpty());
    }

    /** A graph with no Proposed Move node answers nothing, and says so rather than compiling. */
    @Test
    void aGraphWithNoProposalIsARefusal() {
        reading("velocity");
        assertNull(compile(graph(), table(new String[0], new VarType[0], new float[0]), 0));
        assertTrue(report.hasErrors());
        assertTrue(
                report.errors().toString().contains("no Proposed Move"), () -> "unhelpful message: " + report.errors());
    }

    /**
     * ⚠️ Two nodes writing one state variable is a refusal, because only one of them could win and
     * nothing on screen would say which.
     */
    @Test
    void twoNodesWritingOneStateVariableIsARefusal() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        wire(reading("velocity"), "out", proposed, "velocity");
        node(NodeTypeIds.MOVE_SET_STATE, Map.of("var", "count"));
        node(NodeTypeIds.MOVE_SET_STATE, Map.of("var", "count"));
        assertNull(compile(graph(), table(new String[] {"count"}, new VarType[] {VarType.FLOAT}, new float[] {0f}), 1));
        assertTrue(report.errors().toString().contains("more than one"), () -> "unhelpful message: " + report.errors());
    }

    /**
     * ⚠️ And so is writing a variable the graph never declared — a typo, or a rename that left the
     * node behind. Nothing would have looked for it, so nothing would have missed it.
     */
    @Test
    void writingAVariableThatDoesNotExistIsARefusal() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        wire(reading("velocity"), "out", proposed, "velocity");
        node(NodeTypeIds.MOVE_SET_STATE, Map.of("var", "conut"));
        assertNull(compile(graph(), table(new String[] {"count"}, new VarType[] {VarType.FLOAT}, new float[] {0f}), 1));
        assertTrue(
                report.errors().toString().contains("conut")
                        && report.errors().toString().contains("count"),
                () -> "it should name the typo and the real ones: " + report.errors());
    }

    /** A reading nothing is called is a compile error, not a silent zero. */
    @Test
    void anUnknownReadingIsACompileError() {
        IRNode proposed = node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        wire(reading("altitude"), "out", proposed, "velocity");
        assertNull(compile(graph(), table(new String[0], new VarType[0], new float[0]), 0));
        assertTrue(
                report.errors().toString().contains("altitude"),
                () -> "the message should name it: " + report.errors());
    }

    /** ⚠️ And a movement reading is refused outside a movement graph — see the rule-graph precedent. */
    @Test
    void aMovementReadingIsRefusedInARuleGraph() {
        IRNode result = node(NodeTypeIds.RESULT, Map.of());
        wire(reading("grounded"), "out", result, "in");
        IRGraph rule = graph();

        GraphIndex index = new GraphIndex(rule, report);
        IRNode source = rule.nodes().stream()
                .filter(n -> NodeTypeIds.MOVE_CONTEXT.equals(n.typeId()))
                .findFirst()
                .orElseThrow();
        ExprCompiler compiler = new ExprCompiler(
                index, table(new String[0], new VarType[0], new float[0]), report, true, new java.util.HashSet<>());
        assertNull(compiler.compile(source, "out"));
        assertTrue(
                report.errors().toString().contains("movement graph"),
                () -> "should say where it IS allowed: " + report.errors());
    }

    /** An unresolvable library is the runtime's problem, not the compiler's — it still compiles. */
    @Test
    void compilingDoesNotNeedALibrary() {
        node(NodeTypeIds.MOVE_PROPOSED, Map.of());
        CompiledMoveGraph compiled = compile(graph(), table(new String[0], new VarType[0], new float[0]), 0);
        assertNotNull(compiled);
        assertEquals("es:test/graph", compiled.ref());
        assertNull(MoveGraphAssets.NONE.graph("es:test/graph"));
    }
}
