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
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import org.junit.jupiter.api.Test;

/**
 * Assembling a compiled graph from Java, with no blueprint, no IR and no compiler.
 *
 * <p>The compiled graph is a plain Java object tree; what the builder adds is the bookkeeping. Node constructors
 * take a state slot, a clip slot and a sync group index, and until {@link AnimGraphBuilder} only the compiler's
 * private state could issue those. So the test that matters is end to end: slots out of the builder, into node
 * constructors, through binding, out as a pose.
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
     * The acceptance test: the same graph, authored twice, has to move identically. One side goes editor → IR →
     * {@code AnimGraphCompiler}; the other is assembled straight out of {@link AnimGraphBuilder}. Both are bound to
     * the same skeleton and clips and stepped together, and every joint of every frame is compared.
     *
     * <p>The clips animate. Constant clips would make this pass with a frozen playhead on either side — the thing
     * most likely to differ between two assemblies, because the playhead is exactly what a state slot addresses.
     *
     * <p>And the whole pose is compared, not one joint: a blend that is right on the spine and wrong on the arm is a
     * real failure mode, and checking only the joint you were thinking about is how it survives.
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
        // Two graphs that both produce nothing agree perfectly. This is the gate that says the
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
     * The failure this catches is silent at run time: two players sharing one state slot share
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
     * A reference occupies no slot in the float block, so there is no slot to hand back — and
     * the wrong answer here is not an obvious one. A running total would return the slot of the
     * variable declared after it, and a caller would wire a pin to a neighbour's value: a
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
     * program when the program is exactly one scalar parameter load — so this pins the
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
     * <p>The {@code noteExprRegisters} call below is needed, not tidiness: the register scratch array is sized once
     * per instance at the maximum over every program in the graph, so a program the builder was never told about
     * indexes past the end of a zero-length array on its first evaluation.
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

    // ---- what Java writes a graph with: slots left to the builder, typed variables, state machines

    private static SequencePlayerNode player(AnimGraphBuilder builder, String clip) {
        return new SequencePlayerNode(
                builder.clipSlot(clip), ValuePin.constant(1f), LoopMode.USE_CLIP, 0f, AnimGraphBuilder.AUTO);
    }

    private static IRGraph ruleReading(String variable) {
        GB rule = new GB(IRGraph.TRANSITION_RULE);
        IRNode result = rule.add(NodeTypeIds.RESULT);
        IRNode get = rule.add(NodeTypeIds.VAR_GET, opts("var", variable));
        rule.wire(get, "out", result, "in");
        return rule.build();
    }

    private static void assertSamePose(LocalPose expected, LocalPose actual, String where) {
        for (int joint = 0; joint < expected.size(); joint++) {
            String at = where + ", joint " + joint;
            assertEquals(expected.tx(joint), actual.tx(joint), EPS, at + " tx");
            assertEquals(expected.ty(joint), actual.ty(joint), EPS, at + " ty");
            assertEquals(expected.tz(joint), actual.tz(joint), EPS, at + " tz");
            assertEquals(expected.rx(joint), actual.rx(joint), EPS, at + " rx");
            assertEquals(expected.ry(joint), actual.ry(joint), EPS, at + " ry");
            assertEquals(expected.rz(joint), actual.rz(joint), EPS, at + " rz");
            assertEquals(expected.rw(joint), actual.rw(joint), EPS, at + " rw");
        }
    }

    /**
     * A state machine assembled in Java crosses as the compiled one does: two states, a rule on a bool variable each
     * way, linear crossfades of different lengths, both stepped together and compared joint by joint on every frame
     * while the variables flip.
     */
    @Test
    void aJavaStateMachineMovesIdenticallyToTheCompiledOne() {
        Clip aClip = linearX("a", "spine", 0f, 2f, 1f, true);
        Clip bClip = linearX("b", "spine", 4f, 10f, 1f, true);

        GB sm = new GB(IRGraph.STATE_MACHINE);
        IRNode entry = sm.add(NodeTypeIds.ENTRY);
        IRNode a = sm.add(NodeTypeIds.STATE, opts("name", "A"));
        IRNode b = sm.add(NodeTypeIds.STATE, opts("name", "B"));
        sm.wire(entry, "out", a, "in");
        sm.nest(a.id().toString(), clipBody("a"));
        sm.nest(b.id().toString(), clipBody("b"));
        sm.nest("rule-ab", ruleReading("go"));
        sm.nest("rule-ba", ruleReading("back"));
        sm.wire(a, "out", b, "in", opts("duration", 0.25f, "blendMode", "LINEAR"), "rule-ab");
        sm.wire(b, "out", a, "in", opts("duration", 0.15f, "blendMode", "LINEAR"), "rule-ba");
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode machine = g.add(NodeTypeIds.STATE_MACHINE);
        g.wire(machine, "pose", out, "result");
        g.nest(machine.id().toString(), sm.build());
        g.var("go", VarType.BOOL, 0f);
        g.var("back", VarType.BOOL, 0f);
        CompiledAnimGraph compiled = compileOk(g.build());

        AnimGraphBuilder builder = new AnimGraphBuilder();
        AnimVar.Bool go = builder.boolVar("go", false);
        AnimVar.Bool back = builder.boolVar("back", false);
        StateMachineBuilder java =
                builder.stateMachine("Machine").state("A", player(builder, "a")).state("B", player(builder, "b"));
        java.transition("A", "B").rule(go.pin()).duration(0.25f).blendMode(AlphaBlendOption.LINEAR);
        java.transition("B", "A").rule(back.pin()).duration(0.15f).blendMode(AlphaBlendOption.LINEAR);
        builder.mainRoot(new OutputPoseNode(java.build(), AnimGraphBuilder.AUTO));
        CompiledAnimGraph fromJava = builder.build();

        AnimGraphInstance compiledSide = AnimGraphBinding.bind(compiled, skeleton3(), resolver(aClip, bClip))
                .newInstance();
        AnimGraphInstance javaSide = AnimGraphBinding.bind(fromJava, skeleton3(), resolver(aClip, bClip))
                .newInstance();
        LocalPose compiledPose = new LocalPose(skeleton3().jointCount());
        LocalPose javaPose = new LocalPose(skeleton3().jointCount());
        boolean crossed = false;
        for (int frame = 0; frame < 60; frame++) {
            // to B, back to A mid-crossfade, then to B again
            boolean toB = frame >= 10 && frame < 22 || frame >= 40;
            boolean toA = frame >= 22 && frame < 40;
            compiledSide.setBool(compiledSide.paramIndex("go"), toB);
            compiledSide.setBool(compiledSide.paramIndex("back"), toA);
            go.set(javaSide, toB);
            back.set(javaSide, toA);
            compiledSide.update(1f / 20f);
            javaSide.update(1f / 20f);
            compiledSide.evaluate(compiledPose);
            javaSide.evaluate(javaPose);
            assertSamePose(compiledPose, javaPose, "frame " + frame);
            crossed |= compiledPose.tx(SPINE) > 4f;
        }
        assertTrue(crossed, "the machine has to reach B for the comparison to mean anything");
    }

    @Test
    void nodesLeftToTheBuilderAreEachIssuedASlotOfTheirOwn() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        BlendNode blend = new BlendNode(
                player(builder, "idle"), player(builder, "walk"), ValuePin.constant(0.5f), AnimGraphBuilder.AUTO);
        OutputPoseNode output = new OutputPoseNode(blend, AnimGraphBuilder.AUTO);
        builder.mainRoot(output);
        CompiledAnimGraph graph = builder.build();

        java.util.Set<Integer> slots = new java.util.HashSet<>();
        output.visitSubtree(node -> assertTrue(slots.add(node.stateSlot()), "slot " + node.stateSlot() + " twice"));
        assertFalse(slots.contains(AnimGraphBuilder.AUTO));
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        graph,
                        skeleton3(),
                        resolver(constX("idle", "spine", 1f, 1f, true), constX("walk", "spine", 3f, 1f, true)))
                .newInstance();
        assertEquals(2f, spineX(instance, 0.05f), EPS, "half of each");
    }

    @Test
    void oneNodeLeftToTheBuilderInTwoPlacesIsRefused() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        SequencePlayerNode shared = player(builder, "idle");
        builder.mainRoot(new OutputPoseNode(
                new BlendNode(shared, shared, ValuePin.constant(0.5f), AnimGraphBuilder.AUTO), AnimGraphBuilder.AUTO));
        assertThrows(IllegalStateException.class, builder::build);
    }

    @Test
    void aTypedVariableStartsAtItsInitialValueAndReadsAndWritesItsSlot() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        AnimVar.Float speed = builder.floatVar("Speed", 2.5f);
        AnimVar.Vector aim = builder.vectorVar("Aim", 1f, 2f, 3f);
        AnimVar.Int gait = builder.intVar("Gait", 3);
        AnimVar.Bool armed = builder.boolVar("Armed", true);
        builder.mainRoot(new OutputPoseNode(null, AnimGraphBuilder.AUTO));
        AnimGraphInstance instance =
                AnimGraphBinding.bind(builder.build(), skeleton3(), resolver()).newInstance();

        assertEquals(instance.paramIndex("Gait"), gait.slot(), "after the vector's three slots");
        assertEquals(2.5f, speed.get(instance), EPS);
        assertEquals(new org.joml.Vector3f(1f, 2f, 3f), aim.get(instance, new org.joml.Vector3f()));
        assertEquals(3, gait.get(instance));
        assertTrue(armed.get(instance));

        speed.set(instance, 7f);
        aim.set(instance, 4f, 5f, 6f);
        armed.set(instance, false);
        assertEquals(7f, speed.pin().eval(instance), EPS);
        assertEquals(new org.joml.Vector3f(4f, 5f, 6f), aim.pin().eval(instance, new org.joml.Vector3f()));
        assertEquals(0f, armed.pin().eval(instance), EPS);
        // what the nodes read is the vector they passed in, so a Java pin writes into it
        org.joml.Vector3f dest = new org.joml.Vector3f();
        com.lowdragmc.entitystudio.core.animgraph.nodes.VectorPin.dynamic((i, d) -> d.set(speed.get(i), 0f, 1f))
                .eval(instance, dest);
        assertEquals(new org.joml.Vector3f(7f, 0f, 1f), dest);
    }

    /** A rule written in Java reads what a rule graph's State Time node reads. */
    @Test
    void aJavaRuleReadsHowLongTheMachineHasBeenInItsState() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        StateMachineBuilder machine = builder.stateMachine("Machine")
                .state("A", player(builder, "idle"))
                .state("B", player(builder, "walk"));
        machine.transition("A", "B")
                .rule(ValuePin.condition(i -> i.ruleStateTime() >= 0.5f))
                .duration(0f);
        builder.mainRoot(new OutputPoseNode(machine.build(), AnimGraphBuilder.AUTO));
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        builder.build(),
                        skeleton3(),
                        resolver(constX("idle", "spine", 1f, 1f, true), constX("walk", "spine", 3f, 1f, true)))
                .newInstance();

        assertEquals(1f, spineX(instance, 0.1f), EPS, "A, a tenth of a second in");
        for (int frame = 0; frame < 9; frame++) {
            spineX(instance, 0.1f);
        }
        assertEquals(3f, spineX(instance, 0.1f), EPS, "B, a second in");
    }

    @Test
    void aStateMachineRefusesWhatCouldNeverRun() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        assertThrows(
                IllegalStateException.class, () -> builder.stateMachine("Empty").build());
        StateMachineBuilder twice = builder.stateMachine("Twice").state("A", player(builder, "idle"));
        assertThrows(IllegalArgumentException.class, () -> twice.state("A", player(builder, "idle")));

        StateMachineBuilder nowhere = builder.stateMachine("Nowhere").state("A", player(builder, "idle"));
        nowhere.transition("A", "Missing").rule(ValuePin.constant(1f));
        assertThrows(IllegalStateException.class, nowhere::build);

        StateMachineBuilder never = builder.stateMachine("Never")
                .state("A", player(builder, "idle"))
                .state("B", player(builder, "walk"));
        never.transition("A", "B");
        assertThrows(IllegalStateException.class, never::build);
    }
}
