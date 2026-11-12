package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileReport;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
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
import com.lowdragmc.entitystudio.runtime.asset.MoveGraphAssetCompiler;
import com.lowdragmc.entitystudio.runtime.movement.DrivenEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.TemporaryMovers;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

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

    private MoveGraphAuthoringGameTest() {}

    /** One generate with the default mixer: the combination's mix mode, or null when nothing ran. */
    private static MoveMixMode generate(
            LayeredMoveGroup group,
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            ProposedMove out) {
        return group.generate(
                        state, input, env, settings, new com.lowdragmc.entitystudio.core.movement.MovementMixer(), out)
                ? out.mixMode
                : null;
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
        SharedSettings settings = SharedSettings.defaults();
        ProposedMove out = new ProposedMove();
        env.moveGraphs = ref -> compiled;

        // yaw 0 faces +Z, so a graph that scales the facing should propose the speed along z
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(compiled));
        input.dt = 0.05f;
        assertEq(
                helper,
                "the mix mode the document declared",
                MoveMixMode.OVERRIDE_VELOCITY,
                generate(group, state, input, env, settings, out));
        assertTrue(
                helper,
                "it proposed 6 along z, got " + out.velocity,
                Math.abs(out.velocity.z - 6f) < 1e-4f && Math.abs(out.velocity.x) < 1e-4f);

        // and it follows the body: turned to face west, the same graph pushes west
        state.yaw = 90f;
        out.reset();
        generate(group, state, input, env, settings, out);
        assertTrue(
                helper,
                "turned, it proposed 6 along -x, got " + out.velocity,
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
        MoveGraphDocument document =
                new MoveGraphDocument().mixMode(MoveMixMode.OVERRIDE_ALL).duration(1f);
        CustomGraphModelImpl model = document.graph().graphModel;
        GraphAuthoring.setInputConstant(proposalOf(model), "yaw", 45f);

        // asserted on the IR first: if the literal is lost it is lost HERE, in the front end, and a
        // reading of zero further down would look like the compiler's fault
        var ir = document.toIR();
        var proposedIR = ir.nodes().stream()
                .filter(node -> NodeTypeIds.MOVE_PROPOSED.equals(node.typeId()))
                .findFirst()
                .orElseThrow();
        assertTrue(
                helper,
                "the front end carried it: " + proposedIR.options(),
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
        MoveMixMode mixed = generate(group, new MoveState(), input, env, SharedSettings.defaults(), out);

        assertTrue(helper, "it contributed at all (ir=" + proposedIR.options() + ")", mixed != null);
        assertTrue(
                helper,
                "the turn rate typed into the pin, got " + out.angularYaw + " (ir=" + proposedIR.options() + ")",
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
        ESAssets library = ESAssets.builder()
                .put(ESAssetKinds.MOVE_GRAPH, "es:test/saved", asset)
                .build();
        CompiledMoveGraph loaded = library.get(ESAssetKinds.COMPILED_MOVE_GRAPH, "es:test/saved");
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
        generate(group, new MoveState(), input, env, SharedSettings.defaults(), out);
        assertTrue(
                helper,
                "it lifts by the parameter's default, got " + out.velocity,
                Math.abs(out.velocity.y - 7f) < 1e-4f);

        // and the same instance is handed back rather than recompiled
        assertTrue(
                helper,
                "compiled once and cached",
                library.get(ESAssetKinds.COMPILED_MOVE_GRAPH, "es:test/saved") == loaded);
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
        CompiledMoveGraph loaded = MoveGraphAssetCompiler.compile("es:test/vector_state", asset);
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
        generate(group, state, input, env, SharedSettings.defaults(), first);
        assertTrue(
                helper,
                "the first tick proposes one helping, got " + first.velocity,
                first.velocity.distance(1f, 2f, 3f) < 1e-4f);

        // the second tick sees what the first stored — all three components of it
        ProposedMove second = new ProposedMove();
        generate(group, state, input, env, SharedSettings.defaults(), second);
        assertTrue(
                helper,
                "the second tick proposes two, got " + second.velocity,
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
     *
     * <p>⚠️ At the dial's <b>top</b> rather than its default. The claim below is about what the
     * cube does, so it is asked of the cube; {@code theHeightMeansBlocksAtEveryHangSetting} is
     * what covers the settings a caller will actually use.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theKnockUpExampleReachesItsHeightAndHangs(GameTestHelper helper) {
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(
                KnockUpExample.graph(1f).graph());
        CompiledMoveGraph loaded = MoveGraphAssetCompiler.compile("es:test/knock_up", asset);
        assertTrue(helper, "the example compiled", loaded != null);

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> loaded;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        MoveState state = new MoveState();
        state.velocity.set(3f, 0f, 0f); // drifting sideways, to check the horizontal survives
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(loaded));
        ProposedMove out = new ProposedMove();

        // integrate the proposal, which is what the solver would have done with it
        float wanted = 2.5f; // the parameter's declared default
        float slow = 1.5f; // "near the top" — blocks per second
        float height = 0f;
        float peak = 0f;
        int slices = 0;
        int nearTheTop = 0;
        float drift = 0f;
        for (int tick = 0; tick < Math.round(KnockUpExample.DURATION / input.dt); tick++) {
            out.reset();
            generate(group, state, input, env, SharedSettings.defaults(), out);
            height += out.velocity.y * input.dt;
            drift = out.velocity.x;
            peak = Math.max(peak, height);
            slices++;
            if (Math.abs(out.velocity.y) < slow) {
                nearTheTop++;
            }
        }

        assertTrue(
                helper,
                "it rises to the height the parameter names, peaked at " + peak,
                Math.abs(peak - wanted) < 0.15f);
        assertTrue(helper, "and it keeps the horizontal it was given, got " + drift, Math.abs(drift - 3f) < 1e-4f);

        // ⭐ The claim is comparative, so the thing it is compared against is computed rather than
        // guessed at: a PARABOLA through the same height in the same time — vy = p·s with
        // p = 4H/T — is slower than `slow` for the fraction slow/p of its flight. The cubic's
        // vy = c·s³ with c = 8H/T is, for the cube root of slow/c. Written out because "it hangs"
        // is not a property of one number, and a threshold picked by hand would drift with DURATION.
        float parabola = slow / (4f * wanted / KnockUpExample.DURATION);
        float cubic = (float) Math.cbrt(slow / (8f * wanted / KnockUpExample.DURATION));
        assertTrue(
                helper,
                "the shapes should differ; the test's own arithmetic is wrong",
                parabola > 0f && cubic > parabola * 2f);
        assertTrue(
                helper,
                "it hangs: " + nearTheTop + " of " + slices + " slices near the top, " + "against the "
                        + Math.round(parabola * slices) + " a parabola would give",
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
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(
                KnockUpExample.graph().graph());
        CompiledMoveGraph graph = MoveGraphAssetCompiler.compile("es:test/queued_knock_up", asset);
        assertTrue(helper, "the example compiled", graph != null);
        assertEq(
                helper,
                "it exposes the two parameters it declares",
                2,
                graph.parameters().size());
        assertEq(
                helper,
                "named as the author declared them, in order",
                KnockUpExample.HEIGHT,
                graph.parameters().getFirst().name());
        assertEq(
                helper,
                "and the hang dial after it",
                KnockUpExample.HANG,
                graph.parameters().get(1).name());

        GraphLayeredMove move = GraphLayeredMove.of(graph);
        assertTrue(
                helper,
                "an override lands on a parameter the graph declares",
                move.setParameter(KnockUpExample.HEIGHT, 4f));
        assertTrue(
                helper,
                "and on the second one, so the order is not what makes it work",
                move.setParameter(KnockUpExample.HANG, KnockUpExample.HANG_DEFAULT));
        assertTrue(
                helper,
                "and a name it does not declare is refused rather than ignored",
                !move.setParameter("nosuch", 1f));

        // and the override is what the arc is built from, not the declared default of 2.5
        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> graph;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(move);
        ProposedMove out = new ProposedMove();
        generate(group, new MoveState(), input, env, SharedSettings.defaults(), out);
        // peak = 8 * height / (duration * (2 - hang)), sampled half a slice in
        float expected = 8f * 4f / (KnockUpExample.DURATION * (2f - KnockUpExample.HANG_DEFAULT));
        assertTrue(
                helper,
                "the first tick climbs at the overridden height's rate, got " + out.velocity.y + " against about "
                        + expected,
                Math.abs(out.velocity.y - expected) < expected * 0.15f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A vector state variable starts at the default it was declared with — all three
     * components of it.</b>
     *
     * <p>An activation's starting state comes from one of two places and they have to agree. With
     * no {@code Initial State} node anywhere, {@code CompiledMoveGraph.defaultState} is used, and
     * that is built slot by slot — correct. With one, {@code OnStart} runs instead, and variables
     * it has no node for fall back to their declared default there too.
     *
     * <p>⚠️⚠️⚠️ That fallback was <b>one float</b>, broadcast across the variable's width, so a
     * vector declared {@code (1, 2, 3)} began at {@code (1, 1, 1)}. What makes it nasty is the
     * trigger: the graph below is correct until somebody adds an {@code Initial State} node for
     * {@code hops}, a completely unrelated scalar — that switches {@code push} onto the other path
     * and changes its starting value, with nothing said anywhere.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aVectorStateVariableStartsAtItsWholeDeclaredDefault(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                .duration(1f)
                .declare(MoveGraphDocument.Var.of("push", VarType.VECTOR, 1f, 2f, 3f))
                .declare(MoveGraphDocument.Var.of("hops", VarType.FLOAT, 0f));

        CustomGraphModelImpl model = document.graph().graphModel;
        // the proposal is simply the variable, so the first tick reports what it started at
        NodeModel push = add(model, GetVariableEditorNodes.GetVector.class, -200, 0);
        GraphAuthoring.setOption(push, "var", "push");
        GraphAuthoring.wire(model, push, "out", proposalOf(model), "velocity");

        // ⚠️⚠️ And it has to be written somewhere, or it is not STATE at all — `stateVariablesOf`
        // decides that from what writes a variable, so a vector only ever read is a parameter and
        // takes the (correct) parameter-defaults path. The first version of this test had no Set
        // State node and passed with the defect in place, for exactly that reason.
        NodeModel carry = add(model, MoveResultEditorNodes.SetStateVector.class, 60, 200);
        GraphAuthoring.setOption(carry, "var", "push");
        GraphAuthoring.wire(model, push, "out", carry, "value");

        // ⚠️ An Initial State node for the OTHER variable. This is the whole trigger: it makes
        // OnStart exist, which puts `push` on the fallback path without mentioning `push`.
        NodeModel initial = add(model, MoveResultEditorNodes.InitialState.class, -200, 200);
        GraphAuthoring.setOption(initial, "var", "hops");
        GraphAuthoring.setInputConstant(initial, "value", 7f);

        CompileReport report = new CompileReport();
        CompiledMoveGraph graph = document.compile("es:test/vector_start", report);
        assertTrue(helper, "it compiled: " + report.errors(), graph != null);

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> graph;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        LayeredMoveGroup group = new LayeredMoveGroup();
        group.add(GraphLayeredMove.of(graph));
        ProposedMove out = new ProposedMove();
        generate(group, new MoveState(), input, env, SharedSettings.defaults(), out);

        assertTrue(
                helper,
                "it starts at the whole declared vector, got " + out.velocity,
                Math.abs(out.velocity.x - 1f) < 1e-4f
                        && Math.abs(out.velocity.y - 2f) < 1e-4f
                        && Math.abs(out.velocity.z - 3f) < 1e-4f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Is Finished, placed the way an author places it.</b>
     *
     * <p>{@code MoveGraphCompilerTest} covers what the compiler does with a {@code rule.result}
     * node — by hand-building that node in IR. That is the right shape for a compiler test and it
     * is exactly why this was missed: <b>no editor node emitted that id for a movement graph</b>.
     * {@code RuleResultEditorNode} declares {@code graphTypes = TransitionRuleGraph.class} and
     * {@code graphTypes} is an exact match, so Is Finished was absent from the node menu, and a
     * feature that compiled, was documented and had a green test could not be authored at all.
     *
     * <h2>⚠️⚠️⚠️ The registry assertion is the one that catches it</h2>
     *
     * <p>The first version of this test only built and ran the graph, and it <b>passed with the
     * defect deliberately put back</b> — {@code GraphAuthoring.addNode} instantiates a node class
     * directly and never consults {@code graphTypes}, so a test that authors through it proves the
     * compiler works and says nothing about whether an author could have placed the node. Checking
     * {@code MoveGraph.NODE_REGISTRY} is checking the list the node menu is actually built from,
     * which is the thing that was wrong.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredIsFinishedNodeEndsTheMove(GameTestHelper helper) {
        // ⭐ First: an author can actually reach it. This is the assertion the defect fails.
        assertTrue(
                helper,
                "Is Finished is in the movement graph's node menu",
                com.lowdragmc.entitystudio.gui.editor.movegraph.MoveGraph.NODE_REGISTRY
                        .getNodeClasses()
                        .contains(MoveResultEditorNodes.IsFinished.class));

        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.OVERRIDE_VELOCITY)
                .duration(10f) // long, so only the condition can end it
                .declare(MoveGraphDocument.Var.of("stop", VarType.FLOAT, 0f));

        CustomGraphModelImpl model = document.graph().graphModel;
        GraphAuthoring.setInputConstant(proposalOf(model), "velocity", new org.joml.Vector3f());

        // finished = stop > 0.5, with `stop` a parameter the caller sets
        NodeModel stop = add(model, GetVariableEditorNodes.GetFloat.class, -200, 0);
        GraphAuthoring.setOption(stop, "var", "stop");
        NodeModel greater = add(model, ExprEditorNodes.Gt.class, -40, 0);
        GraphAuthoring.wire(model, stop, "out", greater, "a");
        GraphAuthoring.setInputConstant(greater, "b", 0.5f);
        NodeModel finished = add(model, MoveResultEditorNodes.IsFinished.class, 140, 0);
        GraphAuthoring.wire(model, greater, "out", finished, "in");

        CompileReport report = new CompileReport();
        CompiledMoveGraph graph = document.compile("es:test/is_finished", report);
        assertTrue(helper, "it compiled: " + report.errors(), graph != null);

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> graph;
        MoveInput input = new MoveInput();
        input.dt = 0.05f;
        SharedSettings settings = SharedSettings.defaults();
        MoveState state = new MoveState();

        GraphLayeredMove running = GraphLayeredMove.of(graph);
        assertTrue(helper, "with the condition false it keeps going", !running.isFinished(state, input, env, settings));

        GraphLayeredMove ending = GraphLayeredMove.of(graph);
        assertTrue(helper, "the graph declares the parameter", ending.setParameter("stop", 1f));
        assertTrue(
                helper,
                "and with it true the move is over, well inside its 10s duration",
                ending.isFinished(state, input, env, settings));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A parameter's declared default reaches the pin that sends it.</b>
     *
     * <p>The defect this pins down was invisible in every way a defect can be. {@code Queue
     * Layered Move} mirrors a graph's parameters as pins and sends what they hold; an input pin
     * nothing is wired to reads back as its <b>type's zero</b>, not as null; so every declared
     * default was overwritten with 0 by callers that never touched it. Nothing threw and nothing
     * logged — the arc simply came out half the height it was asked for, in the wrong shape, and
     * the handler's own comment claimed an untouched pin would fall through to "the author's
     * default" through a branch that could not be reached.
     *
     * <p>⚠️ What makes it worth a test of its own rather than a line in another one: it is a
     * property of the <b>seam</b>, not of any graph. It would come back the moment a pin is
     * defined somewhere without carrying its declaration across, and the symptom would again be a
     * number that is quietly wrong rather than anything that fails.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDeclaredDefaultSurvivesTheTripToThePin(GameTestHelper helper) {
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(
                KnockUpExample.graph(0.75f).graph());
        CompiledMoveGraph graph = MoveGraphAssetCompiler.compile(HANDOVER_REF, asset);
        assertTrue(helper, "the example compiled", graph != null);

        ESAssets previous = ESAssets.server();
        ESAssets.installServer(handover(graph));
        try {
            var declared = com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets.parameters(HANDOVER_REF, "");
            assertEq(helper, "both parameters are mirrored", 2, declared.size());
            for (var param : declared) {
                assertTrue(
                        helper, param.name() + " carries a default to put on its pin", param.declaredDefault() != null);
            }
            assertEq(
                    helper,
                    "and it is the value the author declared, not the type's zero",
                    0.75f,
                    ((Number) declared.get(1).declaredDefault()).floatValue(),
                    1e-4f);
            assertEq(
                    helper,
                    "the same for the first one",
                    2.5f,
                    ((Number) declared.getFirst().declaredDefault()).floatValue(),
                    1e-4f);
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A declared default has to arrive as the type of the pin it is going on.</b>
     *
     * <p>The two sides of that are derived differently and do not agree by construction: the pin's
     * type comes from the variable's <b>kind</b> ({@code EsTypeHandles.forVarType} gives a boolean
     * a {@code BOOL} pin) and the default came from its <b>width</b>, which is 1 for a boolean just
     * as it is for a float. So a bool parameter got a {@code Float} default on a checkbox, and the
     * toolkit accepts a mismatched default without a word.
     *
     * <p>⚠️ Covered here rather than left to the float case because floats are the only kind any
     * example currently declares — the mismatch is invisible until somebody authors the first bool,
     * which is exactly when nobody will be looking for it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDeclaredDefaultArrivesAsThePinsOwnType(GameTestHelper helper) {
        MoveGraphDocument document = new MoveGraphDocument()
                .mixMode(MoveMixMode.ADDITIVE_VELOCITY)
                .duration(1f)
                .declare(MoveGraphDocument.Var.of("enabled", VarType.BOOL, 1f))
                .declare(MoveGraphDocument.Var.of("push", VarType.VECTOR, 1f, 2f, 3f));
        GraphAuthoring.setInputConstant(proposalOf(document.graph().graphModel), "velocity", new org.joml.Vector3f());

        CompileReport report = new CompileReport();
        CompiledMoveGraph graph = document.compile(HANDOVER_REF, report);
        assertTrue(helper, "it compiled: " + report.errors(), graph != null);

        ESAssets previous = ESAssets.server();
        ESAssets.installServer(handover(graph));
        try {
            var declared = com.lowdragmc.entitystudio.runtime.script.MoveGraphAssets.parameters(HANDOVER_REF, "");
            assertEq(helper, "both are mirrored", 2, declared.size());
            assertTrue(
                    helper,
                    "a bool default is a Boolean, not a Float, got "
                            + declared.getFirst().declaredDefault(),
                    declared.getFirst().declaredDefault() instanceof Boolean flag && flag);
            assertTrue(
                    helper,
                    "and a vec3 default is the whole vector, got "
                            + declared.get(1).declaredDefault(),
                    declared.get(1).declaredDefault() instanceof org.joml.Vector3f v
                            && Math.abs(v.x - 1f) < 1e-4f
                            && Math.abs(v.y - 2f) < 1e-4f
                            && Math.abs(v.z - 3f) < 1e-4f);
        } finally {
            ESAssets.installServer(previous);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>{@code height} means blocks wherever the hang dial is set.</b>
     *
     * <p>The dial changes the shape of the velocity curve, and the area under that curve is the
     * height — so the peak coefficient has to move with it, {@code 8/(2-hang)}. That is the one
     * piece of arithmetic in {@link KnockUpExample} that a reader cannot check by looking, and
     * getting it wrong is <b>invisible</b>: the arc still runs, still hangs, still lands. It just
     * stops going as high as it was asked to, and {@code height} quietly becomes a number with no
     * unit — the kind of defect that gets discovered by someone tuning a boss fight.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theHeightMeansBlocksAtEveryHangSetting(GameTestHelper helper) {
        float wanted = 2.5f; // KnockUpExample's declared default for `height`
        for (float hang : new float[] {0f, KnockUpExample.HANG_DEFAULT, 0.7f, 1f}) {
            var asset = MoveGraphResource.INSTANCE.serializeGraphResource(
                    KnockUpExample.graph(hang).graph());
            CompiledMoveGraph loaded = MoveGraphAssetCompiler.compile("es:test/hang_" + hang, asset);
            assertTrue(helper, "hang " + hang + " compiled", loaded != null);

            MoveEnv env = new MoveEnv();
            env.moveGraphs = ref -> loaded;
            MoveInput input = new MoveInput();
            input.dt = 0.05f;
            LayeredMoveGroup group = new LayeredMoveGroup();
            group.add(GraphLayeredMove.of(loaded));
            ProposedMove out = new ProposedMove();
            MoveState state = new MoveState();

            float height = 0f;
            float peak = 0f;
            float fastest = 0f;
            for (int tick = 0; tick < Math.round(KnockUpExample.DURATION / input.dt); tick++) {
                out.reset();
                generate(group, state, input, env, SharedSettings.defaults(), out);
                height += out.velocity.y * input.dt;
                peak = Math.max(peak, height);
                fastest = Math.max(fastest, Math.abs(out.velocity.y) * input.dt);
            }
            assertTrue(
                    helper,
                    "at hang " + hang + " it peaked at " + peak + ", not " + wanted,
                    Math.abs(peak - wanted) < 0.15f);
            // ⭐ The cost of hang, as a number rather than an adjective: the same height in the
            // same time, bought with a faster tick at the ends. This is what "it teleports to the
            // ground" was, and why the dial does not rest at 1.
            EntityStudio.LOGGER.info("[es] hang {} peaks at {} and its fastest tick covers {}", hang, peak, fastest);
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The handover when a layered move ends, on the authority alone.</b>
     *
     * <p>Reported from a world as "it teleports to the ground": a knocked-up body drawn falling
     * smoothly, then stopping dead for a beat, then finishing the drop. A watcher's trace put the
     * stall exactly at the frame the move ended — and a watcher has a network, a proxy and an
     * interpolator between it and the truth, any of which could own a stall.
     *
     * <p>So this asks the question with all three removed. One pig, one server, one tick at a time.
     * If the body pauses here, nothing about replication is involved and every client is drawing a
     * pause that is really there.
     *
     * <h2>⚠️⚠️⚠️ Two ways this measured nothing before it measured anything</h2>
     *
     * <p>The first version spawned the pig twelve blocks up in an empty room, so what it recorded
     * was a nine-block free fall ending on the floor — and it read the landing as the dropped tick
     * it was hunting for. A fall's last step is always followed by the body not moving again.
     *
     * <p>The second read as a clean fall and proved nothing at all, because the move was inert:
     * {@link GraphLayeredMove} re-resolves its graph <b>by reference every tick</b> against
     * {@code MoveEnv.moveGraphs}, and a graph compiled on the side ({@link MoveGraphAssetCompiler}) is
     * not in the library that resolver reads. It bound to nothing on tick two, ended itself, and
     * left the pig falling under plain gravity — evenly, which is what a check for evenness then
     * happily confirmed. The graph has to be <b>written where the server reads assets from</b>,
     * which is what {@code writeHandoverGraph} does and what the multiplayer scenario already did.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void theBodyDoesNotPauseWhenTheMoveEnds(GameTestHelper helper) {
        // ⚠️ On the floor, not in the air: the arc has to be the only thing moving the body, or a
        // free fall it was already in is what gets measured.
        Pig pig = ESGameTestHelpers.pig(helper, new BlockPos(1, 3, 1));
        for (int tick = 0; tick < 2; tick++) {
            ESGameTestHelpers.tick(pig);
        }
        var asset = MoveGraphResource.INSTANCE.serializeGraphResource(
                KnockUpExample.graph().duration(0.9f).graph());
        CompiledMoveGraph graph = MoveGraphAssetCompiler.compile(HANDOVER_REF, asset);
        assertTrue(helper, "the example compiled", graph != null);

        ESAssets previous = ESAssets.server();
        ESAssets.installServer(handover(graph));
        try {
            runTheHandover(helper, pig, graph);
        } finally {
            ESAssets.installServer(previous);
        }
    }

    private static final String HANDOVER_REF = "es:test/handover";

    /** A library with exactly one movement graph in it, compiled — what the solver re-resolves every tick. */
    private static ESAssets handover(CompiledMoveGraph graph) {
        return ESAssets.builder()
                .put(ESAssetKinds.COMPILED_MOVE_GRAPH, HANDOVER_REF, graph)
                .build();
    }

    private static void runTheHandover(GameTestHelper helper, Pig pig, CompiledMoveGraph graph) {
        GraphLayeredMove move = GraphLayeredMove.of(graph);
        move.setParameter(KnockUpExample.HEIGHT, 3f);
        assertTrue(helper, "the pig took the move", TemporaryMovers.start(pig, move));

        // ⚠️ The per-tick heights, kept rather than summarised: what is in question is whether ONE
        // tick is missing from an otherwise even sequence, and an average cannot answer that.
        List<Double> heights = new ArrayList<>();
        List<Boolean> carrying = new ArrayList<>();
        for (int tick = 0; tick < 40; tick++) {
            ESGameTestHelpers.tick(pig);
            heights.add(pig.getY());
            MovementComponent lent = DrivenEntities.drivingMover(pig);
            carrying.add(lent != null && lent.hasLayeredMoves());
        }

        // the descent: from the peak until it is back on the ground
        int peak = 0;
        for (int i = 1; i < heights.size(); i++) {
            if (heights.get(i) > heights.get(peak)) {
                peak = i;
            }
        }
        // ⚠️⚠️ Stop at the ground. The last step of any fall is followed by the body not moving
        // again, and a check that does not know that reports the landing as a dropped tick — which
        // is exactly what the first version of this did, on a fall that was in fact perfectly even.
        int landed = heights.size() - 1;
        for (int i = peak + 1; i < heights.size() - 1; i++) {
            if (Math.abs(heights.get(i) - heights.get(i + 1)) < 1e-6) {
                landed = i;
                break;
            }
        }
        double worstPause = 0;
        double previousStep = 0;
        int pausedAt = -1;
        for (int i = peak + 2; i < landed; i++) {
            double step = heights.get(i - 1) - heights.get(i);
            if (step < 0.05 && previousStep > 0.3 && worstPause < previousStep) {
                // it was falling fast and then barely moved: a dropped tick mid-fall
                worstPause = previousStep;
                pausedAt = i;
            }
            previousStep = step;
        }
        com.lowdragmc.entitystudio.EntityStudio.LOGGER.info(
                "[es] descent per tick = {}, carrying = {}",
                heights.subList(peak, heights.size()),
                carrying.subList(peak, carrying.size()));

        // ⚠️⚠️ The guard that makes everything below mean something. An inert move draws a
        // textbook gravity curve, and a check for evenness passes on it — so establish first that
        // the arc really ran. Eighteen ticks of a 0.9s move; ten carried is well clear of both a
        // move that bound to nothing (one) and the handful either end.
        int carried = (int) carrying.stream().filter(Boolean::booleanValue).count();
        assertTrue(helper, "the move actually carried the body, got " + carried + " ticks", carried >= 10);
        assertTrue(
                helper,
                "and it rose, got " + (heights.get(peak) - heights.getFirst()),
                heights.get(peak) - heights.getFirst() > 1.5);

        assertTrue(
                helper,
                "the fall has no dropped tick; it was moving " + worstPause + " a tick and then stopped, at index "
                        + pausedAt,
                worstPause < 0.3);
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
                .filter(model ->
                        model instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                                && custom.getNode() instanceof MoveResultEditorNodes.Proposed)
                .count();
        assertEq(helper, "exactly one Proposed Move, placed for the author", 1L, proposals);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>A turning rule somebody drew gives the same answers as the one somebody wrote.</b>
     *
     * <p>{@code LeashTurnExample} reproduces {@code LeashedTurnGenerator} out of nodes, and this
     * runs the two side by side over the cases that distinguish a leash from a rate: inside the
     * leash, dragged past it, dragged the other way, and a rate that reaches inside on its own.
     *
     * <p>⚠️ It is a comparison rather than four expected numbers on purpose. The question the pair
     * exists to answer is <b>"is the graph route real"</b> — that an author who cannot write Java
     * can express the same rule — and a drawing that merely produced <i>some</i> plausible turn
     * would pass a table of its own numbers forever.
     *
     * <p>⚠️⚠️ The {@code LOOK} flag is set throughout, because the drawing cannot test it (a
     * movement graph has {@code flags} as a number and no node that reads a bit in it). Without
     * that the two differ for an unsteered body, and the example says so in as many words.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theDrawnLeashAgreesWithTheWrittenOne(GameTestHelper helper) {
        CompileReport report = new CompileReport();
        CompiledMoveGraph drawn = com.lowdragmc.entitystudio.gui.editor.example.LeashTurnExample.graph(50f, 500f)
                .compile("es:test/leash", report);
        assertTrue(helper, "the drawing compiled: " + report.errors(), drawn != null);
        assertEq(helper, "its two variables are exposed", 2, drawn.parameterCount());

        var byHand = new com.lowdragmc.entitystudio.core.movement.turn.LeashedTurnGenerator();
        byHand.leashDegrees = 50f;
        byHand.headingRate = 500f;
        var graphed = new com.lowdragmc.entitystudio.core.movement.turn.GraphTurnGenerator();
        graphed.graphRef = "es:test/leash";

        MoveEnv env = new MoveEnv();
        env.moveGraphs = ref -> drawn;
        SharedSettings settings = SharedSettings.defaults();
        ProposedMove proposed = new ProposedMove();

        // body yaw, where the camera looks, where the mode wants it to face
        float[][] cases = {
            {0f, 40f, 0f}, // inside the leash: nothing drags it
            {0f, 90f, 0f}, // past it: dragged to the edge
            {0f, -90f, 0f}, // and the other way round
            {0f, 60f, 60f}, // the rate gets inside on its own this tick
            {170f, -170f, 170f}, // across the wrap, which is where sign errors live
        };
        for (float[] sample : cases) {
            MoveState state = new MoveState();
            state.yaw = sample[0];
            MoveInput input = new MoveInput();
            input.dt = 0.05f;
            input.controlYaw = sample[1];
            input.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;

            float written = byHand.getTurn(
                            sample[2], 0f, 0f, state, input, env, settings, input.dt, proposed, new org.joml.Vector3f())
                    .y;
            float graphedTurn = graphed.getTurn(
                            sample[2], 0f, 0f, state, input, env, settings, input.dt, proposed, new org.joml.Vector3f())
                    .y;
            assertEq(
                    helper,
                    "yaw " + sample[0] + ", camera " + sample[1] + ", target " + sample[2],
                    written,
                    graphedTurn,
                    1e-2f);
        }

        // ⚠️ and the cases are not all the same answer, or agreeing would mean nothing
        MoveState still = new MoveState();
        MoveInput look = new MoveInput();
        look.dt = 0.05f;
        look.controlYaw = 90f;
        look.flags |= com.lowdragmc.entitystudio.core.movement.MoveFlags.LOOK;
        assertTrue(
                helper,
                "a body past the leash is really dragged",
                Math.abs(graphed.getTurn(
                                        0f,
                                        0f,
                                        0f,
                                        still,
                                        look,
                                        env,
                                        settings,
                                        look.dt,
                                        proposed,
                                        new org.joml.Vector3f())
                                .y)
                        > 100f);
        look.controlYaw = 40f;
        assertEq(
                helper,
                "and one inside it is not",
                0f,
                graphed.getTurn(0f, 0f, 0f, still, look, env, settings, look.dt, proposed, new org.joml.Vector3f()).y,
                1e-2f);

        // ⭐⭐⭐ And the values an AUTHOR typed on the generator's own rows beat the graph's
        // defaults — which is the whole difference between a blueprint turn generator and a
        // hard-coded one. Tightening the leash to 10 has to drag a body the 50 left alone.
        graphed.setValue("leash", 0, 1, 10f);
        byHand.leashDegrees = 10f;
        look.controlYaw = 40f;
        float tightened =
                graphed.getTurn(0f, 0f, 0f, still, look, env, settings, look.dt, proposed, new org.joml.Vector3f()).y;
        assertTrue(
                helper,
                "the author's 10 is in force, not the drawing's 50; got " + tightened,
                Math.abs(tightened) > 100f);
        assertEq(
                helper,
                "and it still agrees with the written one at the new setting",
                byHand.getTurn(0f, 0f, 0f, still, look, env, settings, look.dt, proposed, new org.joml.Vector3f()).y,
                tightened,
                1e-2f);
        helper.succeed();
    }
}
