package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.EventGraphRunner;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.runtime.animation.AnimationLibrary;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.test.gametest.ScriptMembersBenchGameTest.Result;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.function.BiFunction;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>What a script member costs in an Animation Blueprint's Event Graph</b> (doc 47 §12) — which runs every frame for
 * every entity, so it is where a member read has to cost what the hand-written node it replaced did.
 *
 * <p>Each blueprint's update is a chain of {@value #CHAIN} Set Variables, each pulling its own node of one kind; every
 * figure is per node after the same chain setting a constant is taken off. The hand-written Get Variable is the
 * reference a read is held to. Measured as {@code ScriptMembersBenchGameTest} measures: warmed together, timed in
 * turns, allocation in a pass of its own.
 *
 * <p>⚠️ Time is logged, never asserted. Allocation is: a member read allocates nothing beyond what setting a constant
 * does. Its own batch, so nothing runs beside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimationBlueprintMembersBenchGameTest {

    private static final int CHAIN = 40;
    private static final int WARMUP_RUNS = 4000;
    private static final int TIMED_RUNS = 2000;
    private static final int ALLOC_RUNS = 500;
    private static final float SPEED = 3.75f;

    private AnimationBlueprintMembersBenchGameTest() {
    }

    /** One chain: what it is called, the variable it sets, and the node each Set pulls ({@code null}: a constant). */
    private record Chain(String label, String variable, BiFunction<CustomGraphModelImpl, Integer, Pulled> pull) {
    }

    /** A node to pull, and the port its value comes out of. */
    private record Pulled(NodeModel node, String port) {
    }

    private static final Chain[] CHAINS = {
            new Chain("constant", "Speed", (model, i) -> null),
            new Chain("Get Variable", "Speed", (model, i) -> {
                NodeModel get = addNode(model, EsEventNodes.GetVariable.class, new Vector2f(-400, i * 120));
                setOption(get, "var", "Facing");
                return new Pulled(get, "out");
            }),
            new Chain("Get Ground Speed", "Speed", (model, i) -> new Pulled(
                    GraphAuthoring.addFunction(model, MovementComponent.class, "getGroundSpeed",
                            new Vector2f(-400, i * 120)), MemberNodes.RESULT)),
            new Chain("... Target wired", "Speed", (model, i) -> {
                NodeModel owning = GraphAuthoring.addFunction(model, AnimationBlueprintRun.class, "getOwningMovement",
                        new Vector2f(-700, i * 120));
                NodeModel speed = GraphAuthoring.addFunction(model, MovementComponent.class, "getGroundSpeed",
                        new Vector2f(-400, i * 120));
                wire(model, owning, MemberNodes.RESULT, speed, ScriptTargets.PORT);
                return new Pulled(speed, MemberNodes.RESULT);
            }),
            new Chain("Is Grounded", "Grounded", (model, i) -> new Pulled(
                    GraphAuthoring.addFunction(model, CharacterMovementComponent.class, "isGrounded",
                            new Vector2f(-400, i * 120)), MemberNodes.RESULT)),
            new Chain("Deg Sin", "Speed", (model, i) -> {
                NodeModel sin = GraphAuthoring.addFunction(model, MathLibrary.class, "degSin",
                        new Vector2f(-400, i * 120));
                setInputConstant(sin, "degrees", 30f);
                return new Pulled(sin, MemberNodes.RESULT);
            }),
            new Chain("Calculate Direction", "Speed", (model, i) -> {
                NodeModel direction = GraphAuthoring.addFunction(model, AnimationLibrary.class, "calculateDirection",
                        new Vector2f(-400, i * 120));
                setInputConstant(direction, "velocity", new Vector3f(1f, 0f, 2f));
                setInputConstant(direction, "facing", 30f);
                return new Pulled(direction, MemberNodes.RESULT);
            }),
            new Chain("Get Curve Value", "Speed", (model, i) -> {
                NodeModel curve = GraphAuthoring.addFunction(model, AnimationBlueprintRun.class, "getCurveValue",
                        new Vector2f(-400, i * 120));
                setInputConstant(curve, "curveName", "Lean");
                return new Pulled(curve, MemberNodes.RESULT);
            })};

    @GameTest(template = "empty", batch = "abp_members_bench", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatAnAnimationBlueprintMemberCosts(GameTestHelper helper) {
        String[] labels = new String[CHAINS.length];
        Runnable[] bodies = new Runnable[CHAINS.length];
        for (int c = 0; c < CHAINS.length; c++) {
            Chain chain = CHAINS[c];
            ESObject root = new ESObject();
            root.addComponent(MovementNodesGameTest.moverAt(SPEED));
            AnimationBlueprintComponent component = MovementNodesGameTest.installOnTree(root, chainBlueprint(chain),
                    null);
            // one frame the way the component runs it, which is what points the graph at the tree's mover
            component.advance(1f / 60f);
            AnimGraphInstance instance = component.instance();
            assertTrue(helper, chain.label() + "'s graph built", instance != null && instance.eventGraph() != null);
            EventGraphRunner runner = instance.eventGraph();
            // ⚠️ every chain really reads what it names before anything is measured: a read that found no mover
            // allocates nothing either, and would pass the check below for the wrong reason
            runner.run(instance, 1f / 60f);
            if (chain.label().startsWith("Get Ground Speed") || chain.label().startsWith("...")) {
                assertEq(helper, chain.label() + " read the mover", SPEED,
                        instance.getParam(instance.paramIndex(chain.variable())), 1e-5f);
            }
            labels[c] = chain.label();
            bodies[c] = () -> runner.run(instance, 1f / 60f);
        }

        Result[] results = ScriptMembersBenchGameTest.inTurns(labels, bodies, WARMUP_RUNS, TIMED_RUNS, ALLOC_RUNS);
        Result constant = results[0];
        assertTrue(helper, "this JVM counts what a thread allocates, which is what the check below reads",
                constant.bytesPerRun() >= 0);
        EntityStudio.LOGGER.info("[es bench] ===== Animation Blueprint members, per node, a constant's cost taken off =====");
        StringBuilder allocating = new StringBuilder();
        for (int i = 1; i < results.length; i++) {
            Result result = results[i];
            double ns = (result.nsPerRun() - constant.nsPerRun()) / CHAIN;
            double bytes = (result.bytesPerRun() - constant.bytesPerRun()) / CHAIN;
            EntityStudio.LOGGER.info("[es bench] {}", String.format("%-20s %7.1f ns/node  %7.1f B/node   "
                    + "(update: %.0f ns, %.0f B)", result.label(), ns, bytes, result.nsPerRun(), result.bytesPerRun()));
            if (bytes > 0.5) {
                allocating.append(' ').append(result.label()).append(String.format("=%.1fB", bytes));
            }
        }
        assertTrue(helper, "no read allocates beyond what setting a constant does:" + allocating,
                allocating.isEmpty());
        helper.succeed();
    }

    /** A blueprint whose update is {@code chain}: {@value #CHAIN} Set Variables, one pulled node each. */
    private static AnimationBlueprint chainBlueprint(Chain chain) {
        AnimGraph main = new AnimGraph(true);
        CustomGraphModelImpl pose = main.graphModel;
        NodeModel output = MovementNodesGameTest.findCustom(pose, OutputPoseEditorNode.class);
        NodeModel sequence = addNode(pose, SequencePlayerEditorNode.class);
        setOption(sequence, "clip", "a");
        wire(pose, sequence, "pose", output, "result");

        AnimationBlueprint blueprint = blueprint(main);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Facing");
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Grounded");
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel last = blueprint.eventGraph().entryNode();
        for (int i = 0; i < CHAIN; i++) {
            NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(0, i * 120));
            setOption(set, "var", chain.variable());
            Pulled pulled = chain.pull().apply(event, i);
            if (pulled == null) {
                setInputConstant(set, "value", 1.5f);
            } else {
                wire(event, pulled.node(), pulled.port(), set, "value");
            }
            wire(event, last, "next", set, "trigger");
            last = set;
        }
        return blueprint;
    }
}
