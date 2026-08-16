package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventGraph;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution;
import com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * Where the Event Graph's time goes — measured, one variable at a time.
 *
 * <p><b>Why this exists.</b> The real-client benchmark says the Event Graph costs about ten times
 * what the compiled one did, against a prediction of two. The prediction came from KilaGraph's own
 * benchmark, which reuses <b>one hot executor</b>; a crowd is a thousand cold ones, each touched
 * once a frame. That difference was written down as "never measured" three times and then built on
 * anyway. This decomposes it instead of guessing — the first two guesses (allocation in the nodes,
 * a linear scan on every write) moved the number by nothing.
 *
 * <p><b>Never asserts wall-clock time.</b> Timing assertions are flaky on a busy machine and
 * meaningless on a fast one; these assert only that the graphs computed something, and print the
 * numbers for a human to read. Same rule KilaGraph's {@code KGBench} follows.
 */
@GameTestHolder(EntityStudio.MODID)
public final class EventGraphBenchGameTest {

    private static final int WARMUP = 2_000;
    private static final int RUNS = 20_000;
    private static final int PASSES = 5;
    /** A crowd, matching the figure every other number in the design docs is quoted at. */
    private static final int CROWD = 1510;

    private EventGraphBenchGameTest() {
    }

    @GameTest(template = "empty", timeoutTicks = 2000)
    @PrefixGameTestTemplate(false)
    public static void costBreakdown(GameTestHelper helper) {
        // Only the client runtime registers these, and a Call node with an unknown function defines
        // no ports at all — so on a bare server the graph builds itself wrong rather than loudly.
        com.lowdragmc.entitystudio.core.animgraph.expr.NativeMath.registerAll();
        EntityStudio.LOGGER.info("[EGBench] ---- one hot executor vs a cold crowd ----");

        // Same graph, same work, two access patterns. The ONLY difference is how many executors
        // the updates are spread over — which is exactly the variable the prediction left out.
        Shape locomotion = shape("locomotion", 18, EventGraphBenchGameTest::wireLocomotion);
        report(helper, locomotion, 1);
        report(helper, locomotion, CROWD);

        EntityStudio.LOGGER.info("[EGBench] ---- per-node cost by node kind ----");
        // Straight chains of one node kind, so the slope is that kind's cost. ES's parameter-block
        // nodes and KilaGraph's arithmetic are measured apart: they resolve their inputs through
        // completely different machinery, and only one of them is ours to fix.
        for (int n : new int[] {4, 16}) {
            report(helper, shape("es_get_x" + n, n, g -> chainGets(g, n)), 1);
            report(helper, shape("kg_add_x" + n, n, g -> chainAdds(g, n)), 1);
        }

        EntityStudio.LOGGER.info("[EGBench] ---- frozen vs checked ----");
        // The structural freshness check KilaGraph runs on every top-level entry, which
        // setGraphFrozen skips. A world entity is frozen; an editor preview is not.
        reportFrozen(helper, locomotion, false);
        reportFrozen(helper, locomotion, true);

        helper.succeed();
    }

    // ---- harness

    private record Shape(String label, int nodes, CompiledAnimGraph compiled, CompoundTag eventTag) {
    }

    private static Shape shape(String label, int nodes, Consumer<AnimationBlueprint> wiring) {
        AnimationBlueprint blueprint = bareBlueprint();
        wiring.accept(blueprint);
        CompiledAnimGraph compiled = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler
                .compile(com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint))
                .graph();
        return new Shape(label, nodes, compiled,
                blueprint.eventGraph().graphModel.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry()));
    }

    /** Builds {@code count} instances, each with its own executor over one shared graph. */
    private static List<AnimGraphInstance> crowd(Shape shape, int count, boolean frozen) {
        EsEventGraph graph = SharedEventGraphs.deserializeStandalone(shape.eventTag(), shape.compiled().params());
        List<AnimGraphInstance> instances = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            AnimGraphInstance instance = instantiate(shape.compiled(),
                    constX("a", "spine", 1f, 1f, true), constX("b", "spine", 3f, 1f, true));
            instance.setEventGraph(EventGraphExecution.create(graph, frozen));
            int velocity = instance.paramIndex("Velocity");
            if (velocity >= 0) {
                instance.setFloat(velocity, 3f);
                instance.setFloat(velocity + 2, 4f);
            }
            instances.add(instance);
        }
        return instances;
    }

    private static void report(GameTestHelper helper, Shape shape, int executors) {
        reportInner(helper, shape, executors, true, shape.label() + " x" + executors);
    }

    private static void reportFrozen(GameTestHelper helper, Shape shape, boolean frozen) {
        reportInner(helper, shape, CROWD, frozen,
                shape.label() + " x" + CROWD + (frozen ? " frozen" : " checked"));
    }

    private static void reportInner(GameTestHelper helper, Shape shape, int executors,
                                    boolean frozen, String label) {
        List<AnimGraphInstance> instances = crowd(shape, executors, frozen);
        // Round-robin, so with a crowd every update lands on a different executor's cold state —
        // the access pattern a real frame has, and the one a single reused executor hides.
        Runnable body = new Runnable() {
            private int at;

            @Override
            public void run() {
                instances.get(at++ % instances.size()).update(1f / 60f);
            }
        };
        for (int i = 0; i < WARMUP; i++) {
            body.run();
        }
        long best = Long.MAX_VALUE;
        for (int pass = 0; pass < PASSES; pass++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < RUNS; i++) {
                body.run();
            }
            best = Math.min(best, System.nanoTime() - t0);
        }
        double perRun = best / (double) RUNS;
        EntityStudio.LOGGER.info(String.format(
                "[EGBench] %-28s %8.1f ns/update  %6.1f ns/node  -> %.3f ms/frame @%d",
                label, perRun, perRun / shape.nodes(), perRun * CROWD / 1_000_000.0, CROWD));
        // the only assertion: it actually computed something
        assertTrue(helper, label + " produced a value",
                !Float.isNaN(instances.get(0).getParam(instances.get(0).paramIndex("Speed"))));
    }

    // ---- graph shapes

    private static AnimationBlueprint bareBlueprint() {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel seq = addNode(model, SequencePlayerEditorNode.class);
        setOption(seq, "clip", "a");
        wire(model, seq, "pose", findOutput(model), "result");
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        declare(blueprint, VarType.FLOAT, "Speed");
        declare(blueprint, VarType.FLOAT, "Facing");
        declare(blueprint, VarType.BOOL, "Grounded");
        declare(blueprint, VarType.VECTOR, "Velocity");
        declare(blueprint, VarType.FLOAT, "Direction");
        declare(blueprint, VarType.FLOAT, "Lean");
        return blueprint;
    }

    /** The shape a real locomotion graph has — the same one the client benchmark runs. */
    private static void wireLocomotion(AnimationBlueprint blueprint) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();

        NodeModel getVel = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-900, 0));
        setOption(getVel, "var", "Velocity");
        NodeModel flatten = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Flatten.class, new Vector2f(-700, 0));
        wire(event, getVel, "out", flatten, "in");
        NodeModel length = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class, new Vector2f(-520, 0));
        wire(event, flatten, "out", length, "in");
        NodeModel interp = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-340, 0));
        wire(event, length, "out", interp, "target");
        NodeModel setSpeed = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 0));
        setOption(setSpeed, "var", "Speed");
        wire(event, interp, "out", setSpeed, "value");
        wire(event, entry, "next", setSpeed, "trigger");

        NodeModel getFacing = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1080, 220));
        setOption(getFacing, "var", "Facing");
        NodeModel sin = addNode(event, EsEventNodes.Sin.class, new Vector2f(-980, 300));
        wire(event, getFacing, "out", sin, "degrees");
        NodeModel cos = addNode(event, EsEventNodes.Cos.class, new Vector2f(-980, 360));
        wire(event, getFacing, "out", cos, "degrees");
        NodeModel make = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Make.class, new Vector2f(-900, 220));
        wire(event, sin, "out", make, "x");
        wire(event, cos, "out", make, "z");
        NodeModel yaw = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.YawBetween.class, new Vector2f(-700, 220));
        wire(event, make, "out", yaw, "from");
        wire(event, flatten, "out", yaw, "to");
        NodeModel wrap = addNode(event, EsEventNodes.WrapDegrees.class, new Vector2f(-520, 220));
        wire(event, yaw, "out", wrap, "degrees");
        NodeModel setDir = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 220));
        setOption(setDir, "var", "Direction");
        wire(event, wrap, "out", setDir, "value");
        wire(event, setSpeed, "next", setDir, "trigger");

        NodeModel getGround = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-520, 440));
        setOption(getGround, "var", "Grounded");
        NodeModel branch = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class,
                new Vector2f(-340, 440));
        wire(event, getGround, "out", branch, "cond");
        wire(event, setDir, "next", branch, "in");
        NodeModel lean = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-140, 400));
        wire(event, wrap, "out", lean, "target");
        NodeModel setLean = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(60, 400));
        setOption(setLean, "var", "Lean");
        wire(event, lean, "out", setLean, "value");
        wire(event, branch, "trueExec", setLean, "trigger");
        NodeModel setLeanAir = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(60, 500));
        setOption(setLeanAir, "var", "Lean");
        wire(event, branch, "falseExec", setLeanAir, "trigger");
    }

    /** N chained ES Get nodes, each feeding the next through a Set — the parameter-block path. */
    private static void chainGets(AnimationBlueprint blueprint, int n) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel previous = blueprint.eventGraph().entryNode();
        for (int i = 0; i < n; i++) {
            NodeModel get = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-600, i * 90));
            setOption(get, "var", "Facing");
            NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-300, i * 90));
            setOption(set, "var", "Speed");
            wire(event, get, "out", set, "value");
            wire(event, previous, previous == blueprint.eventGraph().entryNode() ? "next" : "next",
                    set, "trigger");
            previous = set;
        }
    }

    /** N chained KilaGraph Add nodes — arithmetic that never touches the parameter block. */
    private static void chainAdds(AnimationBlueprint blueprint, int n) {
        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = blueprint.eventGraph().entryNode();
        NodeModel source = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-1200, 0));
        setOption(source, "var", "Facing");
        NodeModel tail = source;
        String tailPort = "out";
        for (int i = 0; i < n; i++) {
            NodeModel add = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.math.AddNode.class,
                    new Vector2f(-1000 + i * 60, 0));
            wire(event, tail, tailPort, add, "in1");
            wire(event, source, "out", add, "in2");
            tail = add;
            tailPort = "out";
        }
        NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(400, 0));
        setOption(set, "var", "Speed");
        wire(event, tail, tailPort, set, "value");
        wire(event, entry, "next", set, "trigger");
    }

    private static NodeModel findOutput(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel
                    && node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && custom.getNode() instanceof OutputPoseEditorNode) {
                return nodeModel;
            }
        }
        return null;
    }

    private static void declare(AnimationBlueprint blueprint, VarType type, String name) {
        blueprint.renameVariable(blueprint.addVariable(type), name);
    }
}
