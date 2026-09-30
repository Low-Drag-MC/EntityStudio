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
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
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
 * <b>A real locomotion Event Graph, and a crowd of instances over it</b> — the fixture
 * {@code EventGraphParallelGameTest} measures parallel evaluation against.
 *
 * <p>⚠️ Not a test: it holds no {@code @GameTest}. It used to, as {@code EventGraphBenchGameTest} —
 * a benchmark that answered "where does the Event Graph's time go" (the answer: a crowd is a
 * thousand <b>cold</b> executors where KilaGraph's own benchmark reused one hot one). That question
 * is answered and written up; what was left was eight runs of 102,000 updates on every
 * {@code runGameTestServer}, under a single assertion — {@code !isNaN(params[i])} — that a fresh
 * instance satisfies with the graph never executing at all.
 *
 * <p>The graph shapes are worth keeping: hand-rolling a stand-in would exercise none of the node
 * kinds a real one does.
 */
public final class EventGraphShapes {

    private EventGraphShapes() {
    }

    // ---- harness

    record Shape(String label, int nodes, CompiledAnimGraph compiled, CompoundTag eventTag) {
    }

    static Shape shape(String label, int nodes, Consumer<AnimationBlueprint> wiring) {
        AnimationBlueprint blueprint = bareBlueprint();
        wiring.accept(blueprint);
        CompiledAnimGraph compiled = com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler
                .compile(com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphFrontend.translate(blueprint))
                .graph();
        return new Shape(label, nodes, compiled,
                blueprint.eventGraph().graphModel.serializeNBT(com.lowdragmc.lowdraglib2.Platform.getFrozenRegistry()));
    }

    /** Builds {@code count} instances, each with its own executor over one shared graph. */
    static List<AnimGraphInstance> crowd(Shape shape, int count, boolean frozen) {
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

    // ---- graph shapes

    static AnimationBlueprint bareBlueprint() {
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
    static void wireLocomotion(AnimationBlueprint blueprint) {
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
        NodeModel sin = GraphAuthoring.addFunction(event, MathLibrary.class, "degSin", new Vector2f(-980, 300));
        wire(event, getFacing, "out", sin, "degrees");
        NodeModel cos = GraphAuthoring.addFunction(event, MathLibrary.class, "degCos", new Vector2f(-980, 360));
        wire(event, getFacing, "out", cos, "degrees");
        NodeModel make = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Make.class, new Vector2f(-900, 220));
        wire(event, sin, MemberNodes.RESULT, make, "x");
        wire(event, cos, MemberNodes.RESULT, make, "z");
        NodeModel yaw = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.YawBetween.class, new Vector2f(-700, 220));
        wire(event, make, "out", yaw, "from");
        wire(event, flatten, "out", yaw, "to");
        NodeModel wrap = GraphAuthoring.addFunction(event, MathLibrary.class, "normalizeAxis", new Vector2f(-520, 220));
        wire(event, yaw, "out", wrap, "angle");
        NodeModel setDir = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(-140, 220));
        setOption(setDir, "var", "Direction");
        wire(event, wrap, MemberNodes.RESULT, setDir, "value");
        wire(event, setSpeed, "next", setDir, "trigger");

        NodeModel getGround = addNode(event, EsEventNodes.GetVariable.class, new Vector2f(-520, 440));
        setOption(getGround, "var", "Grounded");
        NodeModel branch = addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class,
                new Vector2f(-340, 440));
        wire(event, getGround, "out", branch, "cond");
        wire(event, setDir, "next", branch, "in");
        NodeModel lean = addNode(event, EsEventNodes.InterpTo.class, new Vector2f(-140, 400));
        wire(event, wrap, MemberNodes.RESULT, lean, "target");
        NodeModel setLean = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(60, 400));
        setOption(setLean, "var", "Lean");
        wire(event, lean, "out", setLean, "value");
        wire(event, branch, "trueExec", setLean, "trigger");
        NodeModel setLeanAir = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(60, 500));
        setOption(setLeanAir, "var", "Lean");
        wire(event, branch, "falseExec", setLeanAir, "trigger");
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
