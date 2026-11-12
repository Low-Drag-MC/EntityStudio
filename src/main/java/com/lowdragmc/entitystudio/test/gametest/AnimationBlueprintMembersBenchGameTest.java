package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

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
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * <b>What a script member costs in an Animation Blueprint's Event Graph</b> (doc 47 §12) — which runs every frame for
 * every entity, so it is where a member read has to cost what the hand-written node it replaced did.
 *
 * <p>Each blueprint's update is a chain of {@value #CHAIN} Set Variables, each pulling its own node of one kind; every
 * figure is per node after the same chain setting a constant is taken off. The mover reads are wired the way the
 * examples wire them, from one {@code Get Owning Movement} each Target shares — a pure node, so it is asked again for
 * every Set that pulls a read. The hand-written Get Variable is the reference a read is held to. Measured as
 * {@code ScriptMembersBenchGameTest} measures: warmed together, timed in turns, allocation in a pass of its own.
 *
 * <p>⚠️ Time is logged, never asserted. Allocation is: a read of a number allocates nothing beyond what setting a
 * constant does, and a read of a vector no more than the hand-written Get Variable of a vector and the one vector the
 * member hands over — its own result, which a {@code Vector3f} is by value, as Unreal's {@code FVector} is, before the
 * wire copies it. Its own batch, so nothing runs beside it.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AnimationBlueprintMembersBenchGameTest {

    private static final int CHAIN = 40;
    private static final int WARMUP_RUNS = 4000;
    private static final int TIMED_RUNS = 2000;
    private static final int ALLOC_RUNS = 500;
    private static final float SPEED = 3.75f;
    /**
     * What a vector read may allocate beyond the hand-written Get Variable of a vector: one {@code Vector3f}, 24 bytes —
     * the member's own result, which the wire then copies as the hand-written read makes its one. Asserted against
     * that read rather than as a number, since both go through the same Set.
     */
    private static final double VECTOR_BYTES = 24.5;

    private AnimationBlueprintMembersBenchGameTest() {}

    /**
     * One chain: what it is called, the variable it sets, the node each Set pulls ({@code null}: a constant), and the
     * bytes a node of it may allocate.
     */
    private record Chain(String label, String variable, Pull pull, double bytesAllowed) {}

    @FunctionalInterface
    private interface Pull {
        /** @param mover the chain's one Get Owning Movement */
        @Nullable
        Pulled make(CustomGraphModelImpl model, NodeModel mover, int i);
    }

    /** A node to pull, and the port its value comes out of. */
    private record Pulled(NodeModel node, String port) {}

    private static final Chain[] CHAINS = {
        new Chain("constant", "Speed", (model, mover, i) -> null, 0),
        new Chain(
                "Get Variable",
                "Speed",
                (model, mover, i) -> {
                    NodeModel get = addNode(model, EsEventNodes.GetVariable.class, new Vector2f(-400, i * 120));
                    setOption(get, "var", "Facing");
                    return new Pulled(get, "out");
                },
                0.5),
        new Chain(
                "Get Ground Speed",
                "Speed",
                (model, mover, i) -> moverRead(model, mover, MovementComponent.class, "getGroundSpeed", i),
                0.5),
        new Chain(
                "Is Falling",
                "Flag",
                (model, mover, i) -> moverRead(model, mover, CharacterMovementComponent.class, "isFalling", i),
                0.5),
        new Chain(
                "Sin (Degrees)",
                "Speed",
                (model, mover, i) -> {
                    NodeModel sin =
                            GraphAuthoring.addFunction(model, MathLibrary.class, "degSin", new Vector2f(-400, i * 120));
                    setInputConstant(sin, "degrees", 30f);
                    return new Pulled(sin, MemberNodes.RESULT);
                },
                0.5),
        new Chain(
                "Calculate Direction",
                "Speed",
                (model, mover, i) -> {
                    NodeModel direction = GraphAuthoring.addFunction(
                            model, AnimationLibrary.class, "calculateDirection", new Vector2f(-400, i * 120));
                    setInputConstant(direction, "velocity", new Vector3f(1f, 0f, 2f));
                    setInputConstant(direction, "facing", 30f);
                    return new Pulled(direction, MemberNodes.RESULT);
                },
                0.5),
        new Chain(
                "Get Curve Value",
                "Speed",
                (model, mover, i) -> {
                    NodeModel curve = GraphAuthoring.addFunction(
                            model, AnimationBlueprintRun.class, "getCurveValue", new Vector2f(-400, i * 120));
                    setInputConstant(curve, "curveName", "Lean");
                    return new Pulled(curve, MemberNodes.RESULT);
                },
                0.5),
        // the hand-written read of a vector — the reference a member's vector read is held to
        new Chain(
                "Get Variable (vector)",
                "Velocity",
                (model, mover, i) -> {
                    NodeModel get = addNode(model, EsEventNodes.GetVariable.class, new Vector2f(-400, i * 120));
                    setOption(get, "var", "Push");
                    return new Pulled(get, "out");
                },
                Double.MAX_VALUE),
        new Chain(
                "Get Velocity",
                "Velocity",
                (model, mover, i) -> moverRead(model, mover, MovementComponent.class, "getVelocity", i),
                VECTOR_BYTES)
    };

    private static Pulled moverRead(CustomGraphModelImpl model, NodeModel mover, Class<?> owner, String member, int i) {
        NodeModel read = GraphAuthoring.addFunction(model, owner, member, new Vector2f(-400, i * 120));
        wire(model, mover, MemberNodes.RESULT, read, ScriptTargets.PORT);
        return new Pulled(read, MemberNodes.RESULT);
    }

    @GameTest(template = "empty", batch = "abp_members_bench", timeoutTicks = 1200)
    @PrefixGameTestTemplate(false)
    public static void reportsWhatAnAnimationBlueprintMemberCosts(GameTestHelper helper) {
        String[] labels = new String[CHAINS.length];
        Runnable[] bodies = new Runnable[CHAINS.length];
        for (int c = 0; c < CHAINS.length; c++) {
            Chain chain = CHAINS[c];
            ESObject root = new ESObject();
            CharacterMovementComponent mover = MovementNodesGameTest.moverAt(SPEED);
            root.addComponent(mover);
            AnimationBlueprintComponent component =
                    MovementNodesGameTest.installOnTree(root, chainBlueprint(chain), null);
            // one frame the way the component runs it, which is what points the graph at the tree's mover
            component.advance(1f / 60f);
            AnimGraphInstance instance = component.instance();
            assertTrue(helper, chain.label() + "'s graph built", instance != null && instance.eventGraph() != null);
            // the curve table a character's clips make, so the name is looked for among others and found
            for (String curve : new String[] {"FootL", "FootR", "Lean"}) {
                instance.internCurve(curve);
            }
            EventGraphRunner runner = instance.eventGraph();
            // ⚠️ every mover chain really reads the mover before anything is measured, with an answer that is not its
            // type's zero: a read that found nothing allocates nothing either, and would pass the check below
            runner.run(instance, 1f / 60f);
            float read = instance.getParam(instance.paramIndex(chain.variable()));
            switch (chain.label()) {
                case "Get Ground Speed" -> assertEq(helper, "Get Ground Speed read the mover", SPEED, read, 1e-5f);
                case "Is Falling" ->
                    assertTrue(helper, "Is Falling read the mover, which is falling", mover.isFalling() && read == 1f);
                case "Get Velocity" ->
                    assertEq(
                            helper,
                            "Get Velocity read the mover",
                            SPEED,
                            instance.getParam(instance.paramIndex(chain.variable()) + 2),
                            1e-5f);
                default -> {}
            }
            labels[c] = chain.label();
            bodies[c] = () -> runner.run(instance, 1f / 60f);
        }

        Result[] results = ScriptMembersBenchGameTest.inTurns(labels, bodies, WARMUP_RUNS, TIMED_RUNS, ALLOC_RUNS);
        Result constant = results[0];
        assertTrue(
                helper,
                "this JVM counts what a thread allocates, which is what the check below reads",
                constant.bytesPerRun() >= 0);
        EntityStudio.LOGGER.info(
                "[es bench] ===== Animation Blueprint members, per node, a constant's cost taken off =====");
        StringBuilder allocating = new StringBuilder();
        double vectorReference = 0;
        for (int i = 1; i < results.length; i++) {
            Result result = results[i];
            double ns = (result.nsPerRun() - constant.nsPerRun()) / CHAIN;
            double bytes = (result.bytesPerRun() - constant.bytesPerRun()) / CHAIN;
            EntityStudio.LOGGER.info(
                    "[es bench] {}",
                    String.format(
                            "%-20s %7.1f ns/node  %7.1f B/node   " + "(update: %.0f ns, %.0f B)",
                            result.label(), ns, bytes, result.nsPerRun(), result.bytesPerRun()));
            if (CHAINS[i].label().equals("Get Variable (vector)")) {
                vectorReference = bytes;
            }
            // a vector read is held to the hand-written one before it in the list; every other read to nothing
            double allowed = CHAINS[i].bytesAllowed() == VECTOR_BYTES
                    ? vectorReference + VECTOR_BYTES
                    : CHAINS[i].bytesAllowed();
            if (bytes > allowed) {
                allocating.append(' ').append(result.label()).append(String.format("=%.1fB", bytes));
            }
        }
        assertTrue(helper, "no read allocates beyond what it hands over:" + allocating, allocating.isEmpty());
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
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Flag");
        blueprint.renameVariable(blueprint.addVariable(VarType.VECTOR), "Velocity");
        blueprint.renameVariable(blueprint.addVariable(VarType.VECTOR), "Push");
        blueprint.refreshVariableTypedNodes();

        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel mover = GraphAuthoring.addFunction(
                event, AnimationBlueprintRun.class, "getOwningMovement", new Vector2f(-800, 0));
        NodeModel last = blueprint.eventGraph().entryNode();
        for (int i = 0; i < CHAIN; i++) {
            NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(0, i * 120));
            setOption(set, "var", chain.variable());
            Pulled pulled = chain.pull().make(event, mover, i);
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
