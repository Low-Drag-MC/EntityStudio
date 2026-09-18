package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.graph.CompiledMoveGraph;
import com.lowdragmc.entitystudio.core.movement.graph.GraphLayeredMove;
import com.lowdragmc.entitystudio.core.movement.layered.LayeredMoveGroup;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ExprEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.VectorEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphDocument;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveReadingEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>A movement graph drawn out of real editor nodes, compiled, and run in a solver.</b>
 *
 * <p>{@code MoveGraphCompilerTest} builds IR by hand and {@code GraphLayeredMoveTest} runs
 * hand-assembled programs — deliberately, so that each proves its own half with nothing in between.
 * Neither touches the <b>front end</b>: the step that turns the node models an author actually
 * places into that IR, carrying their options, their pin literals and their wires. This is the only
 * test of the whole chain, and it is the one that would go red if a node forgot to export an option
 * or was registered for the wrong graph type.
 *
 * <p>⚠️ A GameTest rather than a JUnit because building editor node models touches the toolkit's
 * registries, which only exist in a loaded game — the same reason {@code ESCommonComponentsTest}
 * cannot construct certain components outside one.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoveGraphAuthoringGameTest {

    private MoveGraphAuthoringGameTest() {
    }

    private static NodeModel add(CustomGraphModelImpl model, Class<?> type, float x, float y) {
        @SuppressWarnings("unchecked")
        var node = (Class<? extends com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.Node>) type;
        return GraphAuthoring.addNode(model, node, new Vector2f(x, y));
    }

    /** The Proposed Move node every movement graph is created with — see {@code MoveGraph}. */
    private static NodeModel proposalOf(CustomGraphModelImpl model) {
        return GraphAuthoring.require(model, MoveResultEditorNodes.Proposed.class);
    }

    /**
     * ⭐⭐⭐ <b>The whole chain</b>: nodes an author places → IR → a program → a body being pushed.
     *
     * <p>The graph is Unreal's {@code FLayeredMove_LinearVelocity} as a drawing: an exposed
     * {@code speed} parameter, scaled along the body's own facing, proposed as the velocity. Reading
     * the facing rather than taking a vector parameter is the point — it makes the graph depend on
     * the <b>frame</b>, which is the thing only this test exercises end to end.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aGraphDrawnFromEditorNodesRunsInTheSolver(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                .duration(1f)
                .declare(MoveGraphDocument.Var.parameter("speed", VarType.FLOAT, 6f));

        CustomGraphModelImpl model = document.graph().graphModel;
        NodeModel forward = add(model, MoveReadingEditorNodes.Vector.class, 0, 0);
        GraphAuthoring.setOption(forward, "reading", "forward");
        NodeModel speed = add(model, GetVariableEditorNodes.GetFloat.class, 0, 140);
        GraphAuthoring.setOption(speed, "var", "speed");
        NodeModel scale = add(model, VectorEditorNodes.Scale.class, 180, 0);
        GraphAuthoring.wire(model, forward, "out", scale, "vector");
        GraphAuthoring.wire(model, speed, "out", scale, "scale");
        GraphAuthoring.wire(model, scale, "out", proposalOf(model), "velocity");

        CompileReport report = new CompileReport();
        CompiledMoveGraph compiled = document.compile("es:test/authored", report);
        assertTrue(helper, "it compiled: " + report.errors(), compiled != null);
        assertEq(helper, "one exposed parameter", 1, compiled.parameterCount());

        MoveState state = new MoveState();
        MoveInput input = new MoveInput();
        MoveEnv env = new MoveEnv();
        MoveSettings settings = new MoveSettings();
        ProposedMove out = new ProposedMove();
        env.moveGraphs = ref -> compiled;

        // yaw 0 faces +Z, so a graph that scales the facing should propose the speed along z
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        input.dt = 0.05f;
        assertEq(helper, "the mix mode the document declared", MoveMixMode.OVERRIDE_VELOCITY,
                group.generate(state, input, env, settings, out));
        assertTrue(helper, "it proposed 6 along z, got " + out.velocity,
                Math.abs(out.velocity.z - 6f) < 1e-4f && Math.abs(out.velocity.x) < 1e-4f);

        // and it follows the body: turned to face west, the same graph pushes west
        state.yaw = 90f;
        out.reset();
        group.generate(state, input, env, settings, out);
        assertTrue(helper, "turned, it proposed 6 along -x, got " + out.velocity,
                Math.abs(out.velocity.x + 6f) < 1e-4f && Math.abs(out.velocity.z) < 1e-4f);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A pin literal an author typed in reaches the program.</b>
     *
     * <p>Nothing else covers it for these nodes: the front end carries unwired pin constants into
     * the IR as {@code pin.<port>} options, and the movement compiler reads them for the proposal's
     * own pins. A regression here would present as a number an author typed being silently zero.
     *
     * <p>⚠️ <b>{@code OVERRIDE_ALL}, and that is the subject as much as the literal is.</b> Under
     * {@code OVERRIDE_VELOCITY} the group deliberately keeps the mode's own turn — an override of
     * the velocity says where the body goes, not where it looks — so a turn set there is discarded,
     * which is what {@code MoveGraphCompiler} now warns about. This mode is the one that turns the
     * body, and it is the only test of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aNumberTypedIntoAPinReachesTheProgram(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.OVERRIDE_ALL).duration(1f);
        CustomGraphModelImpl model = document.graph().graphModel;
        GraphAuthoring.setInputConstant(proposalOf(model), "yaw", 45f);

        // asserted on the IR first: if the literal is lost it is lost HERE, in the front end, and a
        // reading of zero further down would look like the compiler's fault
        var ir = document.toIR();
        var proposedIR = ir.nodes().stream()
                .filter(node -> com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds
                        .MOVE_PROPOSED.equals(node.typeId()))
                .findFirst().orElseThrow();
        assertTrue(helper, "the front end carried it: " + proposedIR.options(),
                Math.abs(proposedIR.floatOption("pin.yaw", 0f) - 45f) < 1e-4f);

        CompileReport report = new CompileReport();
        CompiledMoveGraph compiled = document.compile("es:test/literal", report);
        assertTrue(helper, "it compiled: " + report.errors(), compiled != null);

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> compiled;
        ProposedMove out = new ProposedMove();
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        MoveMixMode mixed = group.generate(new MoveState(), input, env, new MoveSettings(), out);

        assertTrue(helper, "it contributed at all (ir=" + proposedIR.options() + ")", mixed != null);
        assertTrue(helper, "the turn rate typed into the pin, got " + out.angularYaw
                        + " (ir=" + proposedIR.options() + ")",
                Math.abs(out.angularYaw - 45f) < 1e-4f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Saved, loaded the way a server loads it, and still the same move.</b>
     *
     * <p>This is the path that actually runs in a world: the editor writes a document, and the
     * runtime reads back the {@code ir} segment and the declared variables — <b>never the node
     * models</b>. That split is what lets a dedicated server run an authored move at all, since it
     * has no editor and no graph toolkit to load one with, and it is exactly the half that a test
     * driving the document object would skip.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredMoveSurvivesBeingSavedAndLoaded(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                .duration(0.5f)
                .declare(MoveGraphDocument.Var.parameter("lift", VarType.FLOAT, 7f))
                .declare(MoveGraphDocument.Var.state("ticks", VarType.FLOAT, 0f));

        CustomGraphModelImpl model = document.graph().graphModel;
        NodeModel lift = add(model, GetVariableEditorNodes.GetFloat.class, 0, 0);
        GraphAuthoring.setOption(lift, "var", "lift");
        NodeModel vector = add(model, VectorEditorNodes.Make.class, 180, 0);
        GraphAuthoring.wire(model, lift, "out", vector, "y");
        GraphAuthoring.wire(model, vector, "out", proposalOf(model), "velocity");
        // and something that only exists on the state half, so the split survives the round trip
        NodeModel ticks = add(model, GetVariableEditorNodes.GetFloat.class, 0, 200);
        GraphAuthoring.setOption(ticks, "var", "ticks");
        NodeModel next = add(model, ExprEditorNodes.Add.class, 180, 200);
        GraphAuthoring.wire(model, ticks, "out", next, "a");
        GraphAuthoring.setInputConstant(next, "b", 1f);
        NodeModel setTicks = add(model, MoveResultEditorNodes.SetState.class, 360, 200);
        GraphAuthoring.setOption(setTicks, "var", "ticks");
        GraphAuthoring.wire(model, next, "out", setTicks, "value");

        // through the file form and back, with nothing of the editor in between
        var asset = com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource.INSTANCE
                .serializeGraphResource(document.graph());
        var cache = new com.lowdragmc.entitystudio.runtime.asset.MoveGraphCache();
        CompiledMoveGraph loaded = cache.get("es:test/saved", asset);
        assertTrue(helper, "the saved asset compiled on the runtime's side", loaded != null);
        assertEq(helper, "one parameter", 1, loaded.parameterCount());
        assertEq(helper, "one state slot", 1, loaded.stateCount());
        assertEq(helper, "the duration the author set", 0.5f, loaded.defaultDuration());

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> loaded;
        ProposedMove out = new ProposedMove();
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(loaded));
        group.generate(new MoveState(), input, env, new MoveSettings(), out);
        assertTrue(helper, "it lifts by the parameter's default, got " + out.velocity,
                Math.abs(out.velocity.y - 7f) < 1e-4f);

        // and the same instance is handed back rather than recompiled
        assertTrue(helper, "compiled once and cached", cache.get("es:test/saved", asset) == loaded);
        helper.succeed();
    }

    /**
     * ⚠️ The Proposed Move node is created with the graph and cannot be removed — a movement graph
     * that proposes nothing is refused by the compiler, so it is better that it cannot be made.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFreshGraphAlreadyHasItsProposal(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument();
        long proposals = document.graph().graphModel.getNodeModels().stream()
                .filter(model -> model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                        && custom.getNode() instanceof MoveResultEditorNodes.Proposed)
                .count();
        assertEq(helper, "exactly one Proposed Move, placed for the author", 1L, proposals);
        helper.succeed();
    }
}
