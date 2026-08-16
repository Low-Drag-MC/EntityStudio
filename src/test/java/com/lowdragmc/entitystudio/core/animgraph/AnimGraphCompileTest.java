package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileMessage;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.StateMachineNode;
import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

/** Compiler back-end: structure of the compiled product plus every validation path (hand-built IR). */
public class AnimGraphCompileTest {

    private static boolean hasError(CompileResult result, String fragment) {
        for (CompileMessage message : result.report().errors()) {
            if (message.text().contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasWarning(CompileResult result, String fragment) {
        for (CompileMessage message : result.report().messages()) {
            if (message.severity() == CompileMessage.Severity.WARNING && message.text().contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void minimalGraphCompiles() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        g.wire(seq, "pose", out, "result");

        CompiledAnimGraph graph = compileOk(g.build());
        assertEquals(1, graph.clipCount());
        assertEquals("walk", graph.clipName(0));
        assertEquals(1, graph.stateSlotCount()); // one sequence player
        assertInstanceOf(OutputPoseNode.class, graph.mainRoot());
    }

    @Test
    void emptyGraphCompilesToBindPose() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        CompiledAnimGraph graph = compileOk(g.build());
        assertEquals(0, graph.clipCount());
    }

    @Test
    void missingOutputFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "no Output Pose"));
    }

    @Test
    void duplicateOutputFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        g.add(NodeTypeIds.OUTPUT_POSE);
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "more than one Output Pose"));
    }

    @Test
    void sequenceWithoutClipFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER);
        g.wire(seq, "pose", out, "result");
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "no clip"));
    }

    @Test
    void multipleWiresIntoPosePortFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode s1 = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode s2 = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        g.wire(s1, "pose", out, "result");
        g.wire(s2, "pose", out, "result");
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "multiple wires"));
    }

    @Test
    void poseCycleFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        g.wire(blend, "pose", out, "result");
        g.wire(blend, "pose", blend, "a"); // self loop
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "pose cycle"));
    }

    @Test
    void expressionCycleFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        g.wire(blend, "pose", out, "result");
        IRNode add1 = g.add(NodeTypeIds.EXPR_ADD);
        IRNode add2 = g.add(NodeTypeIds.EXPR_ADD);
        g.wire(add1, "out", add2, "a");
        g.wire(add2, "out", add1, "a");
        g.wire(add1, "out", blend, "alpha");
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "expression cycle"));
    }

    @Test
    void poseOutputFeedingTwoInputsFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        g.wire(blend, "pose", out, "result");
        g.wire(seq, "pose", blend, "a");
        g.wire(seq, "pose", blend, "b"); // same pose output consumed twice
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "more than one input"));
    }

    @Test
    void unreachableNodeWarns() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode seq = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        g.wire(seq, "pose", out, "result");
        g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "orphan"));
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertTrue(result.success());
        assertTrue(hasWarning(result, "unreachable"));
    }

    @Test
    void unknownVariableFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode get = g.add(NodeTypeIds.VAR_GET, opts("var", "nope"));
        g.wire(blend, "pose", out, "result");
        g.wire(get, "out", blend, "alpha");
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "unknown variable"));
    }

    @Test
    void duplicateVariableFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.add(NodeTypeIds.OUTPUT_POSE);
        g.var("speed", VarType.FLOAT, 0f);
        g.var("speed", VarType.INT, 1f);
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "duplicate variable"));
    }

    @Test
    void clipSlotsAreDeduplicated() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode s1 = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        IRNode s2 = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        g.wire(blend, "pose", out, "result");
        g.wire(s1, "pose", blend, "a");
        g.wire(s2, "pose", blend, "b");
        CompiledAnimGraph graph = compileOk(g.build());
        assertEquals(1, graph.clipCount());
    }

    // ---- state machine validation

    private GB smRoot(GB smBody) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode smNode = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(smNode, "pose", out, "result");
        g.nest(smNode.id().toString(), smBody.build());
        return g;
    }

    @Test
    void stateMachineWithoutEntryFails() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        sm.nest(idle.id().toString(), clipBody("idle"));
        CompileResult result = AnimGraphCompiler.compile(smRoot(sm).build());
        assertFalse(result.success());
        assertTrue(hasError(result, "no Entry"));
    }

    @Test
    void stateWithoutBodyFails() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        sm.wire(entry, "out", idle, "in");
        CompileResult result = AnimGraphCompiler.compile(smRoot(sm).build());
        assertFalse(result.success());
        assertTrue(hasError(result, "has no nested graph"));
    }

    @Test
    void ruleGraphWithoutResultFails() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        IRNode walk = sm.add(NodeTypeIds.STATE, opts("name", "Walk"));
        sm.wire(entry, "out", idle, "in");
        sm.nest(idle.id().toString(), clipBody("idle"));
        sm.nest(walk.id().toString(), clipBody("walk"));
        GB rule = new GB(IRGraph.TRANSITION_RULE); // empty: no Result node
        sm.wire(idle, "out", walk, "in", opts(), "t1");
        sm.nest("t1", rule.build());
        CompileResult result = AnimGraphCompiler.compile(smRoot(sm).build());
        assertFalse(result.success());
        assertTrue(hasError(result, "no Result"));
    }

    @Test
    void transitionWithNoRuleAndNoExitTimeWarns() {
        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode idle = sm.add(NodeTypeIds.STATE, opts("name", "Idle"));
        IRNode walk = sm.add(NodeTypeIds.STATE, opts("name", "Walk"));
        sm.wire(entry, "out", idle, "in");
        sm.wire(idle, "out", walk, "in"); // no rule, no exit time
        sm.nest(idle.id().toString(), clipBody("idle"));
        sm.nest(walk.id().toString(), clipBody("walk"));
        CompileResult result = AnimGraphCompiler.compile(smRoot(sm).build());
        assertTrue(result.success());
        assertTrue(hasWarning(result, "never fire"));
    }

    @Test
    void ruleContextNodeOutsideRuleGraphFails() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode stateTime = g.add(NodeTypeIds.STATE_TIME);
        g.wire(blend, "pose", out, "result");
        g.wire(stateTime, "out", blend, "alpha");
        CompileResult result = AnimGraphCompiler.compile(g.build());
        assertFalse(result.success());
        assertTrue(hasError(result, "only available inside transition rule"));
    }
}
