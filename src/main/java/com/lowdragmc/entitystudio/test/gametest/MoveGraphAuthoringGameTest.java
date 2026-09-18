package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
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
import com.lowdragmc.entitystudio.gui.editor.example.KnockUpExample;
import com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraphDocument;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveReadingEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.movegraph.nodes.MoveResultEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.resource.MoveGraphResource;
import com.lowdragmc.entitystudio.runtime.asset.MoveGraphCache;
import com.lowdragmc.entitystudio.runtime.prefab.BuiltInPrefabs;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.animal.Pig;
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
                .declare(MoveGraphDocument.Var.of("speed", VarType.FLOAT, 6f));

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
                .filter(node -> NodeTypeIds.MOVE_PROPOSED.equals(node.typeId()))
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
                // "ticks" is state and "lift" is not, and neither says so: the Set State node below
                // is what makes the difference, which is the only place the asset reads it from
                .declare(MoveGraphDocument.Var.of("lift", VarType.FLOAT, 7f))
                .declare(MoveGraphDocument.Var.of("ticks", VarType.FLOAT, 0f));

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
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(document.graph());
        var cache = new MoveGraphCache();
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
     * <b>A state variable that is a vector</b> — carried, written and read back a tick later.
     *
     * <p>⚠️⚠️ The table, the compiler and the asset were width-aware from the start, and the
     * <b>editor</b> was not: {@code Set State} took a float pin and nothing else, so a vector state
     * variable was declarable and unwritable — a slot an author could read and never fill. Written
     * as a test of the run rather than of the node's existence, because a node with the right pin
     * that lands in the wrong slots looks identical from the palette.
     *
     * <p>The graph accumulates the body's velocity into {@code drift} and proposes the total, so
     * getting the width wrong in either direction moves the wrong numbers and the second tick says
     * so.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVectorStateVariableIsCarriedBetweenTicks(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                // ⚠️ Long enough to see a second tick: the default is 0, which means ONE tick, and
                // a move that has ended proposes nothing — which reads exactly like state that did
                // not carry
                .duration(1f)
                .declare(MoveGraphDocument.Var.of("drift", VarType.VECTOR, 0f, 0f, 0f));

        CustomGraphModelImpl model = document.graph().graphModel;
        NodeModel carried = add(model, GetVariableEditorNodes.GetVector.class, 0, 0);
        GraphAuthoring.setOption(carried, "var", "drift");
        NodeModel velocity = add(model, MoveReadingEditorNodes.Vector.class, 0, 160);
        GraphAuthoring.setOption(velocity, "reading", "velocity");
        NodeModel total = add(model, VectorEditorNodes.Add.class, 200, 80);
        GraphAuthoring.wire(model, carried, "out", total, "a");
        GraphAuthoring.wire(model, velocity, "out", total, "b");
        NodeModel store = add(model, MoveResultEditorNodes.SetStateVector.class, 400, 80);
        GraphAuthoring.setOption(store, "var", "drift");
        GraphAuthoring.wire(model, total, "out", store, "value");
        GraphAuthoring.wire(model, total, "out", proposalOf(model), "velocity");

        // through the asset, so the width survives the round trip the game actually takes
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(document.graph());
        CompiledMoveGraph loaded = new MoveGraphCache().get("es:test/vector_state", asset);
        assertTrue(helper, "the saved asset compiled", loaded != null);
        assertEq(helper, "no parameters", 0, loaded.parameterCount());
        assertEq(helper, "one state variable, three slots wide", 3, loaded.stateCount());

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> loaded;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        MoveState state = new MoveState();
        state.velocity.set(1f, 2f, 3f);
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(loaded));

        ProposedMove first = new ProposedMove();
        group.generate(state, input, env, new MoveSettings(), first);
        assertTrue(helper, "the first tick proposes one helping, got " + first.velocity,
                first.velocity.distance(1f, 2f, 3f) < 1e-4f);

        // the second tick sees what the first stored — all three components of it
        ProposedMove second = new ProposedMove();
        group.generate(state, input, env, new MoveSettings(), second);
        assertTrue(helper, "the second tick proposes two, got " + second.velocity,
                second.velocity.distance(2f, 4f, 6f) < 1e-4f);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The worked example, run</b> — {@link KnockUpExample}, which is what a person opens to
     * see what a movement graph looks like.
     *
     * <p>Two things are asserted and the second is the point. It reaches the height its parameter
     * names, so the arithmetic in the drawing is right; and it <b>hangs</b> — it spends far longer
     * near the top than a parabola reaching the same height would. An example whose comment claims
     * a hang and whose curve does not have one is worse than no example.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKnockUpExampleReachesItsHeightAndHangs(GameTestHelper helper) {
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(
                KnockUpExample.graph().graph());
        CompiledMoveGraph loaded = new MoveGraphCache().get("es:test/knock_up", asset);
        assertTrue(helper, "the example compiled", loaded != null);

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> loaded;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        MoveState state = new MoveState();
        state.velocity.set(3f, 0f, 0f);   // drifting sideways, to check the horizontal survives
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(loaded));
        ProposedMove out = new ProposedMove();

        // integrate the proposal, which is what the solver would have done with it
        float wanted = 2.5f;          // the parameter's declared default
        float slow = 1.5f;            // "near the top" — blocks per second
        float height = 0f;
        float peak = 0f;
        int slices = 0;
        int nearTheTop = 0;
        float drift = 0f;
        for (int tick = 0; tick < Math.round(KnockUpExample.DURATION / input.dt); tick++) {
            out.reset();
            group.generate(state, input, env, new MoveSettings(), out);
            height += out.velocity.y * input.dt;
            drift = out.velocity.x;
            peak = Math.max(peak, height);
            slices++;
            if (Math.abs(out.velocity.y) < slow) {
                nearTheTop++;
            }
        }

        assertTrue(helper, "it rises to the height the parameter names, peaked at " + peak,
                Math.abs(peak - wanted) < 0.15f);
        assertTrue(helper, "and it keeps the horizontal it was given, got " + drift,
                Math.abs(drift - 3f) < 1e-4f);

        // ⭐ The claim is comparative, so the thing it is compared against is computed rather than
        // guessed at: a PARABOLA through the same height in the same time — vy = p·s with
        // p = 4H/T — is slower than `slow` for the fraction slow/p of its flight. The cubic's
        // vy = c·s³ with c = 8H/T is, for the cube root of slow/c. Written out because "it hangs"
        // is not a property of one number, and a threshold picked by hand would drift with DURATION.
        float parabola = slow / (4f * wanted / KnockUpExample.DURATION);
        float cubic = (float) Math.cbrt(slow / (8f * wanted / KnockUpExample.DURATION));
        assertTrue(helper, "the shapes should differ; the test's own arithmetic is wrong",
                parabola > 0f && cubic > parabola * 2f);
        assertTrue(helper, "it hangs: " + nearTheTop + " of " + slices + " slices near the top, "
                        + "against the " + Math.round(parabola * slices) + " a parabola would give",
                nearTheTop >= Math.round(cubic * slices) - 1);
        helper.succeed();
    }

    /**
     * <b>What the node does to the move it queues</b> — the parameters an author fills in, by name.
     *
     * <p>This is the half of {@code Queue Layered Move} that is testable without a library: the
     * graph says which parameters it has, the node turns a pin into one by name, and a name the
     * graph does not have is refused rather than dropped.
     *
     * <p>⚠️⚠️ <b>Running it on a body is NOT tested here, and that is not an omission.</b> A
     * {@code GraphLayeredMove} looks its graph up <b>by reference</b> every tick, through the
     * resolver on whichever side it is running — which is what lets it replicate as a name rather
     * than as a program. A graph compiled inside a test and never put in a library resolves to
     * nothing there, the move contributes nothing, and the lent mover hands itself back: the pig
     * simply does not move, with no error anywhere. The world path belongs where a library exists,
     * which is {@code es_launch}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theNodeFillsInTheParametersTheGraphDeclares(GameTestHelper helper) {
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(KnockUpExample.graph().graph());
        CompiledMoveGraph graph = new MoveGraphCache().get("es:test/queued_knock_up", asset);
        assertTrue(helper, "the example compiled", graph != null);
        assertEq(helper, "it exposes the height parameter", 1, graph.parameters().size());
        assertEq(helper, "named as the author declared it", KnockUpExample.HEIGHT,
                graph.parameters().getFirst().name());

        GraphLayeredMove move = GraphLayeredMove.of(graph);
        assertTrue(helper, "an override lands on a parameter the graph declares",
                move.setParameter(KnockUpExample.HEIGHT, 4f));
        assertTrue(helper, "and a name it does not declare is refused rather than ignored",
                !move.setParameter("nosuch", 1f));

        // and the override is what the arc is built from, not the declared default of 2.5
        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> graph;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        ProposedMove out = new ProposedMove();
        group.generate(new MoveState(), input, env, new MoveSettings(), out);
        // peak = 8 * height / duration, sampled half a slice in
        float expected = 8f * 4f / KnockUpExample.DURATION;
        assertTrue(helper, "the first tick climbs at the overridden height's rate, got "
                        + out.velocity.y + " against about " + expected,
                Math.abs(out.velocity.y - expected) < expected * 0.15f);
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
