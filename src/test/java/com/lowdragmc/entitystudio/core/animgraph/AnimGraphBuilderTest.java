package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.expr.ExprProgram;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.LoopMode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.junit.jupiter.api.Test;

/**
 * Assembling a compiled graph from Java, with no blueprint, no IR and no compiler.
 *
 * <p><b>What this is actually proving.</b> The compiled graph was always a plain Java object tree —
 * what was missing was the bookkeeping: node constructors take a state slot, a clip slot and a sync
 * group index, and until {@link AnimGraphBuilder} the only code that knew how to issue those was
 * the compiler's private state. So the test that matters is end to end: slots out of the builder,
 * into node constructors, through binding, out as a pose.
 */
class AnimGraphBuilderTest {

    private static final int SPINE = 1;
    private static final float EPS = 1e-4f;

    /** Spine translation-x after one update+evaluate. */
    private static float spineX(AnimGraphInstance instance, float dt) {
        instance.update(dt);
        LocalPose pose = new LocalPose(instance.binding().skeleton().jointCount());
        instance.evaluate(pose);
        return pose.tx(SPINE);
    }

    /**
     * <b>The acceptance test for the whole line: the same graph, authored twice, has to move
     * identically.</b> One side goes editor → IR → {@code AnimGraphCompiler}; the other is
     * assembled straight out of {@link AnimGraphBuilder}. Both are bound to the same skeleton and
     * clips and stepped together, and every joint of every frame is compared.
     *
     * <p>⚠️ <b>The clips animate.</b> Constant clips would make this pass with a frozen playhead on
     * either side — the thing most likely to differ between two assemblies, because the playhead is
     * exactly what a state slot addresses. {@code linearX} moves, so a playhead that stalls, resets
     * or runs at the wrong rate shows up immediately.
     *
     * <p>⚠️ <b>And the whole pose is compared, not the one joint the assertion is about.</b> A
     * blend that is right on the spine and wrong on the arm is a real failure mode, and checking
     * the joint you were thinking about is how it survives.
     */
    @Test
    void aJavaAssembledGraphMovesIdenticallyToTheBlueprintCompiledOne() {
        Clip idleClip = linearX("idle", "spine", 0f, 2f, 1f, true);
        Clip walkClip = linearX("walk", "spine", 4f, 10f, 1f, true);

        TestGraphs.GB g = new TestGraphs.GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode idleIr = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "idle"));
        IRNode walkIr = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "walk"));
        IRNode getAlpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(idleIr, "pose", blend, "a");
        g.wire(walkIr, "pose", blend, "b");
        g.wire(getAlpha, "out", blend, "alpha");
        g.wire(blend, "pose", out, "result");
        g.var("Alpha", VarType.FLOAT, 0f);
        CompiledAnimGraph fromBlueprint = compileOk(g.build());

        AnimGraphBuilder builder = new AnimGraphBuilder();
        int alpha = builder.declareVariable("Alpha", VarType.FLOAT);
        builder.mainRoot(new OutputPoseNode(
                new BlendNode(
                        new SequencePlayerNode(
                                builder.clipSlot("idle"),
                                ValuePin.constant(1f),
                                LoopMode.USE_CLIP,
                                0f,
                                builder.nextStateSlot()),
                        new SequencePlayerNode(
                                builder.clipSlot("walk"),
                                ValuePin.constant(1f),
                                LoopMode.USE_CLIP,
                                0f,
                                builder.nextStateSlot()),
                        ValuePin.param(alpha),
                        builder.nextStateSlot()),
                builder.nextStateSlot()));
        CompiledAnimGraph fromJava = builder.build();

        AnimGraphInstance blueprintSide = AnimGraphBinding.bind(
                        fromBlueprint, skeleton3(), resolver(idleClip, walkClip))
                .newInstance();
        AnimGraphInstance javaSide = AnimGraphBinding.bind(fromJava, skeleton3(), resolver(idleClip, walkClip))
                .newInstance();

        int joints = skeleton3().jointCount();
        LocalPose blueprintPose = new LocalPose(joints);
        LocalPose javaPose = new LocalPose(joints);
        boolean poseMoved = false;
        for (int frame = 0; frame < 40; frame++) {
            // a moving alpha as well as a moving clip, so neither side can be right by standing still
            float a = (frame % 20) / 19f;
            blueprintSide.setFloat(blueprintSide.paramIndex("Alpha"), a);
            javaSide.setFloat(javaSide.paramIndex("Alpha"), a);
            blueprintSide.update(1f / 20f);
            javaSide.update(1f / 20f);
            blueprintSide.evaluate(blueprintPose);
            javaSide.evaluate(javaPose);
            for (int joint = 0; joint < joints; joint++) {
                String where = "frame " + frame + ", joint " + joint;
                assertEquals(blueprintPose.tx(joint), javaPose.tx(joint), EPS, where + " tx");
                assertEquals(blueprintPose.ty(joint), javaPose.ty(joint), EPS, where + " ty");
                assertEquals(blueprintPose.tz(joint), javaPose.tz(joint), EPS, where + " tz");
                assertEquals(blueprintPose.rx(joint), javaPose.rx(joint), EPS, where + " rx");
                assertEquals(blueprintPose.ry(joint), javaPose.ry(joint), EPS, where + " ry");
                assertEquals(blueprintPose.rz(joint), javaPose.rz(joint), EPS, where + " rz");
                assertEquals(blueprintPose.rw(joint), javaPose.rw(joint), EPS, where + " rw");
                assertEquals(blueprintPose.sx(joint), javaPose.sx(joint), EPS, where + " sx");
                assertEquals(blueprintPose.sy(joint), javaPose.sy(joint), EPS, where + " sy");
                assertEquals(blueprintPose.sz(joint), javaPose.sz(joint), EPS, where + " sz");
            }
            if (frame > 0 && Math.abs(blueprintPose.tx(SPINE) - 1f) > 0.5f) {
                poseMoved = true;
            }
        }
        // ⚠️ Two graphs that both produce nothing agree perfectly. This is the gate that says the
        // comparison above was comparing something.
        assertTrue(poseMoved, "the pose has to actually move for the comparison to mean anything");
    }

    /** {@code idle} holds the spine at x=1, {@code walk} at x=3; a variable blends between them. */
    @Test
    void aGraphAssembledInJavaPlaysAndBlends() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        int alpha = builder.declareVariable("Alpha", VarType.FLOAT);

        SequencePlayerNode idle = new SequencePlayerNode(
                builder.clipSlot("idle"), ValuePin.constant(1f), LoopMode.LOOP, 0f, builder.nextStateSlot());
        SequencePlayerNode walk = new SequencePlayerNode(
                builder.clipSlot("walk"), ValuePin.constant(1f), LoopMode.LOOP, 0f, builder.nextStateSlot());
        builder.mainRoot(new OutputPoseNode(
                new BlendNode(idle, walk, ValuePin.param(alpha), builder.nextStateSlot()), builder.nextStateSlot()));

        CompiledAnimGraph graph = builder.build();
        // the binding resolves clip slots by the names the builder interned, so this is also the
        // assertion that clipSlot() and clipName() agree
        assertEquals(2, graph.clipCount());
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        graph,
                        skeleton3(),
                        resolver(constX("idle", "spine", 1f, 1f, true), constX("walk", "spine", 3f, 1f, true)))
                .newInstance();

        instance.setFloat(instance.paramIndex("Alpha"), 0f);
        assertEquals(1f, spineX(instance, 1f / 20f), EPS, "alpha 0 is all idle");
        instance.setFloat(instance.paramIndex("Alpha"), 1f);
        assertEquals(3f, spineX(instance, 1f / 20f), EPS, "alpha 1 is all walk");
        instance.setFloat(instance.paramIndex("Alpha"), 0.5f);
        assertEquals(2f, spineX(instance, 1f / 20f), EPS, "and it blends in between");
    }

    /**
     * ⚠️ The failure this catches is silent at run time: two players sharing one state slot share
     * one playhead, so the graph runs, produces a pose, and is merely wrong. Hand-assembly is the
     * only way to make this mistake — the compiler always calls {@code nextStateSlot()} — which is
     * exactly why the check lives in {@code build()} rather than in the compiler.
     */
    @Test
    void buildRefusesTwoNodesSharingOneStateSlot() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        int shared = builder.nextStateSlot();
        SequencePlayerNode idle =
                new SequencePlayerNode(builder.clipSlot("idle"), ValuePin.constant(1f), LoopMode.LOOP, 0f, shared);
        SequencePlayerNode walk =
                new SequencePlayerNode(builder.clipSlot("walk"), ValuePin.constant(1f), LoopMode.LOOP, 0f, shared);
        builder.mainRoot(new BlendNode(idle, walk, ValuePin.constant(0.5f), builder.nextStateSlot()));

        IllegalStateException thrown = assertThrows(IllegalStateException.class, builder::build);
        assertTrue(thrown.getMessage().contains("shares state slot"), thrown.getMessage());
    }

    /** A slot the builder never issued would read a neighbour's state, or off the end of the array. */
    @Test
    void buildRefusesASlotItNeverIssued() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        builder.mainRoot(new SequencePlayerNode(builder.clipSlot("idle"), ValuePin.constant(1f), LoopMode.LOOP, 0f, 7));

        IllegalStateException thrown = assertThrows(IllegalStateException.class, builder::build);
        assertTrue(thrown.getMessage().contains("never issued"), thrown.getMessage());
    }

    @Test
    void aVectorVariableOccupiesThreeSlotsAndTheNextOneStartsAfterIt() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        assertEquals(0, builder.declareVariable("Speed", VarType.FLOAT));
        assertEquals(1, builder.declareVariable("Facing", VarType.VECTOR));
        assertEquals(
                4,
                builder.declareVariable("Grounded", VarType.BOOL),
                "a vector pushes three slots, so the next variable starts at 4");
        assertThrows(IllegalArgumentException.class, () -> builder.declareVariable("Speed", VarType.FLOAT));
    }

    /**
     * ⚠️ A reference occupies no slot in the float block, so there is no slot to hand back — and
     * the wrong answer here is not an obvious one. A running total would return the slot of the
     * variable declared <i>after</i> it, and a caller would wire a pin to a neighbour's value: a
     * graph that reads a plausible number from the wrong variable, for ever, silently.
     */
    @Test
    void aReferenceVariableHasNoSlotAndSaysSo() {
        VarType movement = VarType.reference("test:mover", "Mover", Object.class, 0);
        AnimGraphBuilder builder = new AnimGraphBuilder();
        assertEquals(0, builder.declareVariable("Speed", VarType.FLOAT));
        assertEquals(-1, builder.declareVariable("Target", movement));
        assertEquals(
                1,
                builder.declareVariable("Alpha", VarType.FLOAT),
                "and it consumed no slot, so the next float still gets 1");

        ParameterTable table = builder.parameterTable();
        assertEquals(-1, table.slotOf("Target"), "the table agrees it has no float slot");
        assertEquals(0, table.refIndexOf("Target"), "it lives in the reference lane instead");
        assertEquals(1, table.slotOf("Alpha"));
    }

    /**
     * The Fast Path's precondition. {@code ValuePin.param} is only equivalent to running the
     * program when the program is <b>exactly</b> one scalar parameter load — so this pins the
     * shape test rather than the pin, because a wrong answer here is a pin that silently reads the
     * wrong slot or drops the rest of an expression.
     */
    @Test
    void onlyASingleScalarParameterLoadIsAFastPath() {
        ExprProgram justAParam =
                new ExprProgram(new short[] {ExprProgram.OP_LOAD_PARAM, 5, 0, 0}, new float[0], 1, 0, 1);
        assertEquals(5, justAParam.singleParamSlot());

        ExprProgram twoInstructions = new ExprProgram(
                new short[] {ExprProgram.OP_LOAD_PARAM, 5, 0, 0, ExprProgram.OP_ABS, 0, 0, 0}, new float[0], 1, 0, 1);
        assertEquals(-1, twoInstructions.singleParamSlot(), "an expression is not a parameter read");

        ExprProgram constantOnly =
                new ExprProgram(new short[] {ExprProgram.OP_LOAD_CONST, 0, 0, 0}, new float[] {2f}, 1, 0, 1);
        assertEquals(-1, constantOnly.singleParamSlot());

        ExprProgram wide = new ExprProgram(new short[] {ExprProgram.OP_LOAD_PARAM, 5, 0, 0}, new float[0], 1, 0, 3);
        assertEquals(
                -1,
                wide.singleParamSlot(),
                "a vector read hands back a span of registers, not the one value a scalar pin wants");
    }

    /**
     * The four pin shapes all answer, and {@code dynamic} sees the instance it is running on.
     *
     * <p>⚠️ The {@code noteExprRegisters} call below is not tidiness — leaving it out is how this
     * test failed when it was first written. The register scratch array is sized once per instance
     * at the maximum over every program in the graph, so a program the builder was never told
     * about indexes past the end of a zero-length array on its first evaluation.
     */
    @Test
    void everyPinShapeEvaluates() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        int speed = builder.declareVariable("Speed", VarType.FLOAT);
        builder.noteExprRegisters(1);
        builder.mainRoot(new OutputPoseNode(null, builder.nextStateSlot()));
        AnimGraphInstance instance =
                AnimGraphBinding.bind(builder.build(), skeleton3(), resolver()).newInstance();
        instance.setFloat(speed, 4f);

        assertEquals(2f, ValuePin.constant(2f).eval(instance), EPS);
        assertEquals(4f, ValuePin.param(speed).eval(instance), EPS);
        assertEquals(8f, ValuePin.dynamic(i -> i.getParam(speed) * 2f).eval(instance), EPS);
        assertEquals(
                4f,
                ValuePin.expression(
                                new ExprProgram(
                                        new short[] {ExprProgram.OP_LOAD_PARAM, (short) speed, 0, 0},
                                        new float[0],
                                        1,
                                        0,
                                        1),
                                0f)
                        .eval(instance),
                EPS);
    }
}
