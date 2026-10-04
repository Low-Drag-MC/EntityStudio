package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import org.junit.jupiter.api.Test;

import java.util.List;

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

        CompileResult result = AnimGraphCompiler.compile(ir);
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        CompiledAnimGraph graph = result.graph();
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();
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

        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertTrue(result.success());
        CompiledAnimGraph graph = result.graph();
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();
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

        CompileResult result = AnimGraphCompiler.compile(root.build());
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        CompiledAnimGraph graph = result.graph();
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();

        instance.update(0f);
        assertEquals(1f, weight(instance, graph, idle), EPS, "entry state is fully weighted");
        assertEquals(0f, weight(instance, graph, walk), EPS);

        instance.setBool(instance.paramIndex("Go"), true);
        instance.update(0f);      // fires the transition
        instance.update(0.25f);   // a quarter through a 1s crossfade
        assertEquals(0.75f, weight(instance, graph, idle), EPS);
        assertEquals(0.25f, weight(instance, graph, walk), EPS);
    }

    /**
     * ⭐ <b>Every compile can be debugged; nothing records until something does</b> — Unreal's split: the
     * tables on every generated class, the recording only for the instance being debugged. An instance in
     * the world (the production path) has its slots and costs nothing until a debugger looks.
     */
    @Test
    void everyCompileHasItsSlotsButOnlyADebuggedInstanceRecords() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", out, "result");

        CompiledAnimGraph graph = compileOk(g.build());
        int slot = graph.debugSlot(player.id());
        assertTrue(slot >= 0, "a plain compile carries the map back to the editor graph");
        assertTrue(graph.debugNodes(player.id()).getFirst() instanceof SequencePlayerNode,
                "and the node it compiled to: " + graph.debugNodes(player.id()));

        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.update(0.1f);
        assertFalse(instance.isDebugEnabled(), "nobody is debugging it");
        assertEquals(0f, instance.debugWeight(slot), EPS, "so nothing is recorded");

        instance.acquireDebug();
        instance.update(0.1f);
        assertEquals(1f, instance.debugWeight(slot), EPS, "a debugger looking: recorded");
    }

    /** Two tools on one instance: the first to stop must not switch the other off. */
    @Test
    void recordingIsCountedAndStopsWithTheLastTool() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", out, "result");
        CompiledAnimGraph graph = compileOk(g.build());
        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();

        instance.acquireDebug();
        instance.acquireDebug();
        instance.releaseDebug();
        assertTrue(instance.isDebugEnabled(), "one window closed, the other is still looking");
        instance.update(0.1f);
        assertEquals(1f, weight(instance, graph, player), EPS);

        instance.releaseDebug();
        assertFalse(instance.isDebugEnabled(), "the last one closed: recording stops");
        instance.releaseDebug();
        instance.acquireDebug();
        assertTrue(instance.isDebugEnabled(), "and a release too many does not leave it stuck off");
    }

    /**
     * ⭐ <b>A state machine, read the way the canvas reads it</b>: which machine a state belongs to, its
     * states by index, the crossfades in flight with their progress, how long a state has run.
     */
    @Test
    void aStateMachineCanBeReadFromAnyOfItsStates() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        IRNode walk = sm.add(NodeTypeIds.STATE, opts("name", "Walk"));
        sm.wire(entry, "out", idle, "in");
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

        CompiledAnimGraph graph = compileOk(root.build());
        assertEquals(1, graph.machinesOfState(walk.id()).size(), "one machine");
        StateMachineNode node = graph.machinesOfState(walk.id()).getFirst();
        assertTrue(node == graph.machinesOfState(idle.id()).getFirst(), "both states name the one machine");
        assertTrue(graph.debugNodes(machine.id()).getFirst() == node, "and the machine node is its own editor node's");
        int idleIndex = indexOf(node, idle);
        int walkIndex = indexOf(node, walk);

        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.update(0f);
        instance.update(0.5f);
        assertEquals(idleIndex, node.currentState(instance));
        assertEquals(0.5f, node.stateTime(instance, idleIndex), EPS, "half a second in Idle");
        assertEquals(List.of(), node.activeTransitions(instance), "nothing in flight");

        instance.setBool(instance.paramIndex("Go"), true);
        instance.update(0f);
        instance.update(0.25f);
        assertEquals(walkIndex, node.currentState(instance), "going to Walk");
        List<StateMachineNode.ActiveTransition> active = node.activeTransitions(instance);
        assertEquals(1, active.size());
        assertEquals(idleIndex, active.getFirst().from());
        assertEquals(walkIndex, active.getFirst().to());
        assertEquals(0.25f, active.getFirst().alpha(), EPS, "a quarter of the way");
        assertEquals(0.75f, node.stateWeight(instance, idleIndex), EPS);
    }

    /**
     * ⭐ <b>A layer called from two places is two players</b>, and the debugger reads the one that ran: the
     * map keeps every copy, and the per-copy weight says which copy this frame's update reached. Reading
     * the first copy — what the map kept before — showed a frozen playhead whenever the other call site was
     * the one playing.
     */
    @Test
    void aLayerCalledTwiceIsReadFromTheCopyThatRan() {
        GB layer = new GB(IRGraph.LAYER);
        IRNode layerOut = layer.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = layer.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        layer.wire(player, "pose", layerOut, "result");

        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode left = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Ramp"));
        IRNode right = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Ramp"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(left, "pose", blend, "a");
        g.wire(right, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        g.var("Alpha", VarType.FLOAT, 0f);
        g.layer("Ramp", layer.build());

        CompiledAnimGraph graph = compileOk(g.build());
        List<com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode> copies = graph.debugNodes(player.id());
        assertTrue(copies.size() >= 2, "every copy is kept, not the first: " + copies.size());

        AnimGraphInstance instance = AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();
        instance.update(0.1f);
        instance.update(0.1f);
        long running = copies.stream().filter(copy -> instance.debugWeightOf(copy) > 0.99f).count();
        assertEquals(1, running, "exactly one copy ran: the left call site's");
        var ran = copies.stream().filter(copy -> instance.debugWeightOf(copy) > 0.99f).findFirst().orElseThrow();

        instance.setFloat(instance.paramIndex("Alpha"), 1f);
        instance.update(0.1f);
        var now = copies.stream().filter(copy -> instance.debugWeightOf(copy) > 0.99f).findFirst().orElseThrow();
        assertTrue(now != ran, "the other call site's copy runs now");
        assertEquals(0f, instance.debugWeightOf(ran), EPS, "and the one that stopped says so this frame");
    }

    private static int indexOf(StateMachineNode node, IRNode state) {
        for (int i = 0; i < node.machine().stateCount(); i++) {
            if (state.id().equals(node.machine().state(i).uid())) {
                return i;
            }
        }
        throw new AssertionError("no state compiled from " + state.id());
    }

    private static float weight(AnimGraphInstance instance, CompiledAnimGraph graph, IRNode node) {
        return instance.debugWeight(graph.debugSlot(node.id()));
    }
}
