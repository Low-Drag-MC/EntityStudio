package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.Clip;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Per-node debug weights — what the blueprint editor's data-flow overlay reads to thicken an
 * active pose wire and light up the running state. Two properties matter: the numbers have to be
 * the real update weights (including inside a state machine crossfade), and a graph compiled
 * WITHOUT debug info must record nothing at all, because that is the production path.
 */
public class DebugWeightTest {

    private static final float EPS = 1e-3f;

    private static Clip[] clips() {
        return new Clip[]{
                constX("a", "spine", 1f, 1f, true),
                constX("b", "spine", 2f, 1f, true),
        };
    }

    /** Blend of two players on an Alpha variable, so weights are known exactly. */
    @Test
    void blendWeightsAreReported() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0.25f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode playerA = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode playerB = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(playerA, "pose", blend, "a");
        g.wire(playerB, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        IRGraph ir = g.build();

        CompileResult result = AnimGraphCompiler.compile(ir, true);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        CompiledAnimGraph graph = result.graph();
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.enableDebug();
        instance.update(0.1f);

        assertEquals(1f, weight(instance, graph, blend), EPS, "the blend itself carries full weight");
        assertEquals(0.75f, weight(instance, graph, playerA), EPS, "a gets 1 - alpha");
        assertEquals(0.25f, weight(instance, graph, playerB), EPS, "b gets alpha");
    }

    /** A branch below the relevancy threshold is not updated, so it must report zero, not a stale value. */
    @Test
    void prunedBranchReportsZero() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode playerA = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode playerB = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(playerA, "pose", blend, "a");
        g.wire(playerB, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");

        CompileResult result = AnimGraphCompiler.compile(g.build(), true);
        assertTrue(result.success());
        CompiledAnimGraph graph = result.graph();
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.enableDebug();
        instance.update(0.1f);
        assertEquals(1f, weight(instance, graph, playerB), EPS);
        assertEquals(0f, weight(instance, graph, playerA), EPS, "fully faded-out branch reports nothing");

        // and it comes back once it becomes relevant again
        instance.setFloat(instance.paramIndex("Alpha"), 0f);
        instance.update(0.1f);
        assertEquals(1f, weight(instance, graph, playerA), EPS);
        assertEquals(0f, weight(instance, graph, playerB), EPS);
    }

    /** A state's slot follows the state's own weight — the crossfade is what the canvas draws. */
    @Test
    void stateWeightsFollowTheCrossfade() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        IRNode walk = sm.add(NodeTypeIds.STATE, opts("name", "Walk"));
        sm.wire(entry, "out", idle, "in");
        // ⚠️ LINEAR on purpose: this test is about the weight FOLLOWING the crossfade, and the
        // default blend mode is HermiteCubic (Unreal's), which would make the number a curve
        // reading rather than a statement about the slot
        sm.wire(idle, "out", walk, "in", Map.of("duration", 1f, "blendMode", "LINEAR"), "rule");
        sm.nest(idle.id().toString(), clipBody("a"));
        sm.nest(walk.id().toString(), clipBody("b"));
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode ruleResult = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", "Go"));
        rule.wire(get, "out", ruleResult, "in");
        sm.nest("rule", rule.build());

        GB root = new GB(IRGraph.ANIMGRAPH);
        root.var("Go", VarType.BOOL, 0f);
        IRNode out = root.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = root.add(NodeTypeIds.STATE_MACHINE);
        root.wire(machine, "pose", out, "result");
        root.nest(machine.id().toString(), sm.build());

        CompileResult result = AnimGraphCompiler.compile(root.build(), true);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        CompiledAnimGraph graph = result.graph();
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.enableDebug();

        instance.update(0f);
        assertEquals(1f, weight(instance, graph, idle), EPS, "entry state is fully weighted");
        assertEquals(0f, weight(instance, graph, walk), EPS);

        instance.setBool(instance.paramIndex("Go"), true);
        instance.update(0f);      // fires the transition
        instance.update(0.25f);   // a quarter through a 1s crossfade
        assertEquals(0.75f, weight(instance, graph, idle), EPS);
        assertEquals(0.25f, weight(instance, graph, walk), EPS);
    }

    /** The production path: no debug info compiled in means no slots and no recording. */
    @Test
    void productionCompileRecordsNothing() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", out, "result");

        CompiledAnimGraph graph = compileOk(g.build());
        assertEquals(0, graph.debugSlotCount());
        assertEquals(-1, graph.debugSlot(player.id()));

        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.enableDebug();   // nothing to allocate
        assertFalse(instance.isDebugEnabled());
        instance.update(0.1f);
        assertEquals(0f, instance.debugWeight(0), EPS);
    }

    private static float weight(AnimGraphInstance instance, CompiledAnimGraph graph, IRNode node) {
        return instance.debugWeight(graph.debugSlot(node.id()));
    }
}
