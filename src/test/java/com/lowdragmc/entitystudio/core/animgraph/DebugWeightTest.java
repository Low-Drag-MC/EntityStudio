package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraphDebug;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Per-node debug weights — what the blueprint editor's data-flow overlay and the debugger read to thicken
 * an active pose wire and light up the running state. Two properties matter: the numbers have to be the
 * real update weights (including inside a state machine crossfade), and an instance nobody is debugging
 * must record nothing at all, because that is every body in the game.
 */
public class DebugWeightTest {

    private static final float EPS = 1e-3f;

    private static Clip[] clips() {
        return new Clip[] {
            constX("a", "spine", 1f, 1f, true), constX("b", "spine", 2f, 1f, true),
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
        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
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
        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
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
        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();

        instance.update(0f);
        assertEquals(1f, weight(instance, graph, idle), EPS, "entry state is fully weighted");
        assertEquals(0f, weight(instance, graph, walk), EPS);

        instance.setBool(instance.paramIndex("Go"), true);
        instance.update(0f); // fires the transition
        instance.update(0.25f); // a quarter through a 1s crossfade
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
        assertTrue(
                graph.debugNodes(player.id()).getFirst() instanceof SequencePlayerNode,
                "and the node it compiled to: " + graph.debugNodes(player.id()));

        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.update(0.1f);
        // ⚠️ that it has nowhere to record, not that it reads 0 — a weight table that is not there reads 0 too
        assertFalse(instance.isDebugEnabled(), "nobody is debugging it, so it keeps no weight table");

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
        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();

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
        IdleWalk body = idleWalk();
        IRNode idle = body.idle();
        IRNode walk = body.walk();
        GB root = new GB(IRGraph.ANIMGRAPH);
        root.var("Go", VarType.BOOL, 0f);
        IRNode out = root.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = root.add(NodeTypeIds.STATE_MACHINE);
        root.wire(machine, "pose", out, "result");
        root.nest(machine.id().toString(), body.graph());

        CompiledAnimGraph graph = compileOk(root.build());
        assertEquals(1, graph.machinesOfState(walk.id()).size(), "one machine");
        StateMachineNode node = graph.machinesOfState(walk.id()).getFirst();
        assertTrue(node == graph.machinesOfState(idle.id()).getFirst(), "both states name the one machine");
        assertTrue(graph.debugNodes(machine.id()).getFirst() == node, "and the machine node is its own editor node's");
        int idleIndex = indexOf(node, idle);
        int walkIndex = indexOf(node, walk);

        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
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
        List<AnimNode> copies = graph.debugNodes(player.id());
        assertTrue(copies.size() >= 2, "every copy is kept, not the first: " + copies.size());

        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();
        instance.update(0.1f);
        instance.update(0.1f);
        long running = copies.stream()
                .filter(copy -> instance.debugWeightOf(copy) > 0.99f)
                .count();
        assertEquals(1, running, "exactly one copy ran: the left call site's");
        var ran = copies.stream()
                .filter(copy -> instance.debugWeightOf(copy) > 0.99f)
                .findFirst()
                .orElseThrow();

        instance.setFloat(instance.paramIndex("Alpha"), 1f);
        instance.update(0.1f);
        var now = copies.stream()
                .filter(copy -> instance.debugWeightOf(copy) > 0.99f)
                .findFirst()
                .orElseThrow();
        assertTrue(now != ran, "the other call site's copy runs now");
        assertEquals(0f, instance.debugWeightOf(ran), EPS, "and the one that stopped says so this frame");
    }

    /**
     * ⭐ <b>What a state's popup and the transition highlight say</b> ({@code AnimGraphDebug}) — Unreal's
     * {@code FStateMachineStateDebugData}: each state's weight within its machine, a time for the current one
     * only, nothing for a state with no weight; and the crossfade in flight by its two states, the right way
     * round — the highlight is drawn on the line from one to the other, and backwards it lights the wrong one.
     */
    @Test
    void thePopupsAndTheHighlightReadWhatTheMachineDoes() {
        IdleWalk body = idleWalk();
        GB root = new GB(IRGraph.ANIMGRAPH);
        root.var("Go", VarType.BOOL, 0f);
        IRNode out = root.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = root.add(NodeTypeIds.STATE_MACHINE);
        root.wire(machine, "pose", out, "result");
        root.nest(machine.id().toString(), body.graph());
        AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(root.build()), skeleton3(), resolver(clips()))
                .newInstance();
        instance.acquireDebug();
        instance.update(0f);
        instance.update(0.5f);

        AnimGraphDebug.LiveState idle =
                AnimGraphDebug.stateOf(instance, body.idle().id());
        assertNotNull(idle);
        assertEquals(1f, idle.weight(), EPS);
        assertEquals(0.5f, idle.seconds(), EPS, "the current state says how long");
        assertTrue(idle.current());
        assertNull(AnimGraphDebug.stateOf(instance, body.walk().id()), "a state with no weight has no popup");
        assertEquals(
                List.of(), AnimGraphDebug.transitionsOf(instance, body.walk().id()));

        instance.setBool(instance.paramIndex("Go"), true);
        instance.update(0f);
        instance.update(0.25f);
        AnimGraphDebug.LiveState walk =
                AnimGraphDebug.stateOf(instance, body.walk().id());
        idle = AnimGraphDebug.stateOf(instance, body.idle().id());
        assertNotNull(walk);
        assertNotNull(idle);
        assertEquals(0.25f, walk.weight(), EPS);
        assertTrue(walk.current(), "the state being gone to is the current one");
        assertEquals(0.75f, idle.weight(), EPS);
        assertEquals(0f, idle.seconds(), EPS, "⭐ and one fading out gets no time, as in Unreal");
        assertFalse(idle.current());
        List<AnimGraphDebug.LiveTransition> flying =
                AnimGraphDebug.transitionsOf(instance, body.idle().id());
        assertEquals(1, flying.size(), "one crossfade in flight");
        assertEquals(body.idle().id(), flying.getFirst().from(), "⭐ from Idle");
        assertEquals(body.walk().id(), flying.getFirst().to(), "⭐ to Walk");
        assertEquals(0.25f, flying.getFirst().alpha(), EPS);
        assertEquals(flying, AnimGraphDebug.transitionsOf(instance, body.walk().id()), "read from either state");
    }

    /**
     * ⭐ <b>A machine in a layer called from both sides of a blend is two machines</b>, both running — and its
     * popups read the one carrying more weight, the rule the playhead follows. Reading whichever was compiled
     * first put the lighter side's time on screen whenever the heavier one was the other.
     */
    @Test
    void aMachineCalledTwiceIsReadFromTheHeavierCopy() {
        IdleWalk body = idleWalk();
        GB layer = new GB(IRGraph.LAYER);
        IRNode layerOut = layer.add(NodeTypeIds.OUTPUT_POSE);
        IRNode layerMachine = layer.add(NodeTypeIds.STATE_MACHINE);
        layer.wire(layerMachine, "pose", layerOut, "result");
        layer.nest(layerMachine.id().toString(), body.graph());

        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Go", VarType.BOOL, 0f);
        g.var("Alpha", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode left = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Moves"));
        IRNode right = g.add(NodeTypeIds.LINKED_ANIM_LAYER, opts("layer", "Moves"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(left, "pose", blend, "a");
        g.wire(right, "pose", blend, "b");
        g.wire(alpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        g.layer("Moves", layer.build());

        CompiledAnimGraph graph = compileOk(g.build());
        assertTrue(graph.machinesOfState(body.idle().id()).size() >= 2, "two copies of the machine");
        AnimGraphInstance instance =
                AnimGraphBinding.bind(graph, skeleton3(), resolver(clips())).newInstance();
        instance.acquireDebug();
        instance.update(0f);
        instance.update(1f); // the left side alone: its machine a second into Idle, the right one not started

        instance.setFloat(instance.paramIndex("Alpha"), 0.3f);
        instance.update(0.1f);
        AnimGraphDebug.LiveState heavierLeft =
                AnimGraphDebug.stateOf(instance, body.idle().id());
        assertNotNull(heavierLeft);
        assertTrue(heavierLeft.seconds() > 0.9f, "the left side carries 0.7: its time, " + heavierLeft.seconds());

        instance.setFloat(instance.paramIndex("Alpha"), 0.7f);
        instance.update(0.1f);
        AnimGraphDebug.LiveState heavierRight =
                AnimGraphDebug.stateOf(instance, body.idle().id());
        assertNotNull(heavierRight);
        assertTrue(heavierRight.seconds() < 0.5f, "now the right carries 0.7: its time, " + heavierRight.seconds());
    }

    /**
     * A player's playhead ({@code AnimGraphDebug.playheadOf}, Unreal's {@code SGraphNodeSequencePlayer} bar): a
     * fraction of its length that moves as it plays — and nothing while no tool is debugging the instance.
     */
    @Test
    void aPlayheadIsAFractionThatMovesAndOnlyWhileDebugged() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", out, "result");
        AnimGraphInstance instance = AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(clips()))
                .newInstance();
        instance.update(0.1f);
        assertEquals(-1f, AnimGraphDebug.playheadOf(instance, player.id()), EPS, "nobody debugging: no playhead");

        instance.acquireDebug();
        instance.update(0.1f);
        float first = AnimGraphDebug.playheadOf(instance, player.id());
        instance.update(0.1f);
        float second = AnimGraphDebug.playheadOf(instance, player.id());
        assertTrue(first >= 0f && first <= 1f && second >= 0f && second <= 1f, first + ", " + second);
        assertNotEquals(first, second, "and it moves");
    }

    /** Idle → Walk on the bool Go, a one-second linear crossfade: a state machine's body and its two states. */
    private record IdleWalk(IRGraph graph, IRNode idle, IRNode walk) {}

    private static IdleWalk idleWalk() {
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
        return new IdleWalk(sm.build(), idle, walk);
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
