package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ControlRigNode;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigLogic;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import java.util.HashMap;
import java.util.Map;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * The Control Rig anim node: that the pose goes through a rig and comes out, blended by the node's alpha, that a rig
 * which is off or missing or broken leaves the animation alone, and that the rig is told what the host knows.
 *
 * <p>The animation under the node holds the spine one unit along x. The rigs here are written in Java in a few
 * lines each; what the hierarchy does with what they write is {@code RigHierarchyTest}'s business.
 */
class ControlRigNodeTest {

    private static final float EPS = 1e-4f;
    private static final float DT = 0.05f;

    /** Lifts the spine by {@link #lift} over wherever the pose has it, and counts its solves. */
    private static final class Lift implements RigLogic {
        float lift = 2f;
        int constructions;
        int solves;
        float lastDelta;
        float lastWorldX;
        final Trs scratch = new Trs();

        @Override
        public void construction(RigContext context) {
            constructions++;
        }

        @Override
        public void forwardsSolve(RigContext context) {
            solves++;
            lastDelta = context.deltaTime();
            lastWorldX = context.toWorldTransform().translation.x;
            RigBoneElement spine = context.hierarchy().findBone("spine");
            context.hierarchy().getLocalTransform(spine, scratch);
            scratch.translation.y += lift;
            context.hierarchy().setLocalTransform(spine, scratch, true);
        }
    }

    private static ControlRigDefinition lifting() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(Lift::new)
                .build();
    }

    /** A player holding the spine at x = 1, a Control Rig node on it, and the output. */
    private static AnimGraphInstance graph(Map<String, Object> rigOptions) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 1f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig = g.add(NodeTypeIds.CONTROL_RIG, rigOptions);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(player, "pose", rig, "source");
        g.wire(alpha, "out", rig, "alpha");
        g.wire(rig, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(constX("a", "spine", 1f, 4f, true)))
                .newInstance();
    }

    private static ControlRigNode node(AnimGraphInstance instance) {
        return instance.nodesOf(ControlRigNode.class).get(0);
    }

    private static Lift logic(AnimGraphInstance instance) {
        return (Lift) node(instance).rig(instance).logic();
    }

    /** One frame as the host runs it: what the game thread knows, then the update, then the pose. */
    private static LocalPose frame(AnimGraphInstance instance, ControlRigDefinition definition) {
        node(instance).preUpdate(instance, definition, new Matrix4f(), RigWorld.NONE);
        instance.update(DT);
        LocalPose out = new LocalPose(3);
        instance.evaluate(out);
        return out;
    }

    @Test
    void thePoseGoesThroughTheRigAndComesOut() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:lift"));
        assertEquals("test:lift", node(instance).rigRef(instance));
        ControlRigDefinition definition = lifting();
        LocalPose out = frame(instance, definition);
        assertEquals(1f, out.tx(1), EPS, "the animation went in: the rig lifted the spine from where it was");
        assertEquals(2f, out.ty(1), EPS, "and the rig's work came out");
        assertTrue(node(instance).hasEvaluated(instance));
        // the bones are the animation's again each frame, so the lift does not pile up
        out = frame(instance, definition);
        assertEquals(2f, out.ty(1), EPS);
        assertEquals(2, logic(instance).solves);
        assertEquals(1, logic(instance).constructions, "constructed once, before the first pose went in");
    }

    @Test
    void anAlphaBelowOneBlendsTheRigsResultWithWhatCameIn() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:lift"));
        instance.setFloat(instance.paramIndex("Alpha"), 0.25f);
        LocalPose out = frame(instance, lifting());
        assertEquals(0.25f, node(instance).actualAlpha(instance), EPS);
        assertEquals(1f, out.tx(1), EPS);
        assertEquals(0.5f, out.ty(1), EPS, "a quarter of the way from the animation to the rig");
    }

    @Test
    void atAnAlphaOfNothingAndPastItsLodTheRigDoesNotRun() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:lift", "lodThreshold", 0));
        ControlRigDefinition definition = lifting();
        frame(instance, definition);
        assertEquals(1, logic(instance).solves);

        instance.setFloat(instance.paramIndex("Alpha"), 0f);
        LocalPose out = frame(instance, definition);
        assertEquals(0f, out.ty(1), EPS, "the animation alone");
        assertEquals(1f, out.tx(1), EPS);
        assertEquals(1, logic(instance).solves, "and the rig stood still");
        assertFalse(node(instance).hasEvaluated(instance));

        instance.setFloat(instance.paramIndex("Alpha"), 1f);
        instance.setLodLevel(1);
        out = frame(instance, definition);
        assertEquals(0f, out.ty(1), EPS, "too far away to bother");
        assertEquals(1, logic(instance).solves);

        instance.setLodLevel(0);
        out = frame(instance, definition);
        assertEquals(2f, out.ty(1), EPS);
        assertEquals(2, logic(instance).solves);
    }

    @Test
    void withNoRigTheAnimationPassesThrough() {
        AnimGraphInstance instance = graph(opts("controlRig", ""));
        // never told anything by a host
        instance.update(DT);
        LocalPose out = new LocalPose(3);
        instance.evaluate(out);
        assertEquals(1f, out.tx(1), EPS);
        assertEquals(0f, out.ty(1), EPS);
        // told there is none
        out = frame(instance, null);
        assertEquals(1f, out.tx(1), EPS);
        assertEquals(0f, out.ty(1), EPS);
        assertNull(node(instance).rig(instance));
        assertFalse(node(instance).hasEvaluated(instance));
    }

    @Test
    void theSameRigKeepsItsInstanceAndAnotherMakesANewOne() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:lift"));
        ControlRigDefinition first = lifting();
        frame(instance, first);
        ControlRig rig = node(instance).rig(instance);
        logic(instance).lift = 5f;
        LocalPose out = frame(instance, first);
        assertSame(rig, node(instance).rig(instance), "what the rig remembers lasts from frame to frame");
        assertEquals(5f, out.ty(1), EPS);

        out = frame(instance, lifting());
        assertNotSame(rig, node(instance).rig(instance));
        assertEquals(2f, out.ty(1), EPS, "a different rig starts from its own beginning");
        out = frame(instance, null);
        assertNull(node(instance).rig(instance));
        assertEquals(0f, out.ty(1), EPS);
    }

    @Test
    void theRigIsToldHowLongPassedAndWhereItStands() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:lift"));
        ControlRigDefinition definition = lifting();
        node(instance).preUpdate(instance, definition, new Matrix4f().translation(40f, 0f, 0f), RigWorld.flat(64f));
        instance.update(DT);
        instance.evaluate(new LocalPose(3));
        assertEquals(DT, logic(instance).lastDelta, EPS);
        assertEquals(40f, logic(instance).lastWorldX, EPS);
        assertNotSame(RigWorld.NONE, node(instance).rig(instance).context().world());
    }

    @Test
    void aRigThatBreaksLeavesTheAnimationAloneAndSaysSoOnce() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:broken"));
        int[] solves = {0};
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        solves[0]++;
                        RigBoneElement spine = context.hierarchy().findBone("spine");
                        Trs moved = new Trs();
                        moved.translation.set(9f, 9f, 9f);
                        context.hierarchy().setLocalTransform(spine, moved, true);
                        throw new IllegalStateException("a rig with a mistake in it");
                    }
                })
                .build();
        LocalPose out = frame(instance, definition);
        assertEquals(1f, out.tx(1), EPS, "not the bone the rig had half moved");
        assertEquals(0f, out.ty(1), EPS);
        assertFalse(node(instance).hasEvaluated(instance));
        out = frame(instance, definition);
        assertEquals(1f, out.tx(1), EPS);
        assertEquals(1, solves[0], "and it is not run again to break again");

        RigContext.Message said = node(instance).nextMessage(instance);
        assertNotNull(said);
        assertEquals(RigContext.Severity.ERROR, said.severity());
        assertTrue(said.text().contains("a rig with a mistake in it"), said.text());
        assertNull(node(instance).nextMessage(instance), "each thing handed out once");

        // a reset starts it over, and it is given another go
        instance.resetToInitial();
        frame(instance, definition);
        assertEquals(2, solves[0]);
    }

    @Test
    void withTheInputPoseNotTransferredTheRigWorksOnItsOwnPose() {
        Map<String, Object> options = new HashMap<>(opts("controlRig", "test:lift", "transferInputPose", false));
        AnimGraphInstance instance = graph(options);
        LocalPose out = frame(instance, lifting());
        assertEquals(0f, out.tx(1), EPS, "the rig's own initial pose, not the animation's");
        assertEquals(2f, out.ty(1), EPS);
        // bones are still put back each frame, so the lift does not pile up
        out = frame(instance, lifting());
        assertEquals(2f, out.ty(1), EPS);
    }

    @Test
    void whatIsNotABoneOfTheRigLastsFromFrameToFrame() {
        // a control's value is set once from outside and stays, where a bone starts each frame from the animation
        AnimGraphInstance instance = graph(opts("controlRig", "test:control"));
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addControl(
                        "height", null, new RigControlSettings(RigControlType.FLOAT), null, null, null))
                .logic(() -> new RigLogic() {
                    private final Trs scratch = new Trs();

                    @Override
                    public void forwardsSolve(RigContext context) {
                        RigBoneElement spine = context.hierarchy().findBone("spine");
                        context.hierarchy().getLocalTransform(spine, scratch);
                        scratch.translation.y = context.rig().getControlFloat("height", 0f);
                        context.hierarchy().setLocalTransform(spine, scratch, true);
                    }
                })
                .build();
        LocalPose out = frame(instance, definition);
        assertEquals(0f, out.ty(1), EPS);
        assertTrue(node(instance).rig(instance).setControlFloat("height", 3f));
        out = frame(instance, definition);
        assertEquals(3f, out.ty(1), EPS);
        out = frame(instance, definition);
        assertEquals(3f, out.ty(1), EPS, "still set a frame later");
        assertEquals(1f, out.tx(1), EPS);
    }

    @Test
    void aRigVariableWiredToThePinNamesTheRig() {
        VarType rigType = VarType.reference("test:control_rig", "Control Rig", String.class, 0xFFD9A55B);
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.varRef("Which", rigType);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig = g.add(NodeTypeIds.CONTROL_RIG, opts("controlRig", "test:ignored"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode which = g.add(NodeTypeIds.VAR_GET, opts("var", "Which"));
        g.wire(player, "pose", rig, "source");
        g.wire(which, "out", rig, "controlRig");
        g.wire(rig, "pose", out, "result");
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()), skeleton3(), resolver(constX("a", "spine", 1f, 4f, true)))
                .newInstance();
        assertEquals("", node(instance).rigRef(instance), "the variable's, which holds nothing yet; not the setting's");
        instance.setRef(instance.refIndex("Which"), "test:lift");
        assertEquals("test:lift", node(instance).rigRef(instance));
        instance.setRef(instance.refIndex("Which"), "test:other");
        assertEquals("test:other", node(instance).rigRef(instance), "and whatever it is set to while running");
    }

    // ------------------------------------------------------- pins, curves and the queue: what else crosses

    /** A rig with one of each thing a pin can drive, that puts them where the pose shows them. */
    private static final class Driven implements RigLogic {
        int forwards;
        int backwards;
        float lift;
        boolean on;
        int steps;
        final org.joml.Vector3f offset = new org.joml.Vector3f();
        float height;
        final org.joml.Vector3f aim = new org.joml.Vector3f();
        final Trs scratch = new Trs();
        final com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue value =
                new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue();

        @Override
        public void forwardsSolve(RigContext context) {
            forwards++;
            var variables = context.variables();
            lift = variables.getFloat(variables.index("Lift"));
            on = variables.getBool(variables.index("On"));
            steps = variables.getInt(variables.index("Steps"));
            offset.set(variables.<org.joml.Vector3f>get(variables.index("Offset")));
            height = context.rig().getControlFloat("height", 0f);
            var aimControl = context.hierarchy().findControl("aim");
            context.rig().getControlValue(aimControl, value);
            aim.set(value.values[0], value.values[1], value.values[2]);
            variables.setFloat(variables.index("Done"), lift * 2f);

            RigBoneElement spine = context.hierarchy().findBone("spine");
            context.hierarchy().getLocalTransform(spine, scratch);
            scratch.translation.y += (on ? lift : 0f) + height;
            context.hierarchy().setLocalTransform(spine, scratch, true);
        }

        @Override
        public void backwardsSolve(RigContext context) {
            backwards++;
        }
    }

    private static ControlRigDefinition driven() {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input("Lift", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT, 0f)
                        .input("On", com.lowdragmc.entitystudio.core.rigvm.RigType.BOOL, true)
                        .input("Steps", com.lowdragmc.entitystudio.core.rigvm.RigType.INT, 0)
                        .input("Offset", com.lowdragmc.entitystudio.core.rigvm.RigType.VECTOR3, null)
                        .input("Plain", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT, 0f)
                        .output("Done", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT))
                .hierarchy(controller -> {
                    controller.addControl(
                            "height", null, new RigControlSettings(RigControlType.FLOAT), null, null, null);
                    controller.addControl(
                            "aim", null, new RigControlSettings(RigControlType.POSITION), null, null, null);
                })
                .logic(Driven::new)
                .build();
    }

    private static Driven drivenLogic(AnimGraphInstance instance) {
        return (Driven) node(instance).rig(instance).logic();
    }

    @Test
    void pinsSetTheRigsVariablesAndControls() {
        AnimGraphInstance instance = graph(opts(
                "controlRig",
                "test:driven",
                "rigPins",
                "variable,number,Lift;variable,number,On;variable,number,Steps;variable,vector,Offset;"
                        + "control,number,height;control,vector,aim;variable,number,Nowhere;variable,vector,Plain",
                // none of them wired here (a wired one is the next test): each has what was typed on the pin, and
                // the first had nothing typed
                "pin.rigVariable_On",
                1f,
                "pin.rigVariable_Steps",
                2.6f,
                "pin.rigVariable_Offset",
                new float[] {1f, 2f, 3f},
                "pin.rigControl_height",
                0.5f,
                "pin.rigControl_aim",
                new float[] {7f, 8f, 9f}));
        ControlRigDefinition definition = driven();
        LocalPose out = frame(instance, definition);
        Driven rig = drivenLogic(instance);
        assertEquals(0f, rig.lift, EPS, "a pin with nothing typed and nothing wired is zero");
        assertTrue(rig.on);
        assertEquals(3, rig.steps, "a whole number rounds");
        assertEquals(new org.joml.Vector3f(1f, 2f, 3f), rig.offset);
        assertEquals(0.5f, rig.height, EPS);
        assertEquals(new org.joml.Vector3f(7f, 8f, 9f), rig.aim);
        assertEquals(0.5f, out.ty(1), EPS, "and the pose shows it");

        // names the rig does not have, and a vector pin on a number, are said once each and nothing else minds
        int complaints = 0;
        for (RigContext.Message said = node(instance).nextMessage(instance);
                said != null;
                said = node(instance).nextMessage(instance)) {
            assertEquals(RigContext.Severity.WARNING, said.severity());
            complaints++;
        }
        assertEquals(2, complaints);
        frame(instance, definition);
        assertNull(node(instance).nextMessage(instance), "not said again a frame later");
    }

    @Test
    void aWiredPinFollowsTheGraphFrameByFrame() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Height", VarType.FLOAT, 0.25f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig =
                g.add(NodeTypeIds.CONTROL_RIG, opts("controlRig", "test:driven", "rigPins", "variable,number,Lift"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode height = g.add(NodeTypeIds.VAR_GET, opts("var", "Height"));
        g.wire(player, "pose", rig, "source");
        g.wire(height, "out", rig, "rigVariable_Lift");
        g.wire(rig, "pose", out, "result");
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()), skeleton3(), resolver(constX("a", "spine", 1f, 4f, true)))
                .newInstance();
        ControlRigDefinition definition = driven();
        LocalPose pose = frame(instance, definition);
        assertEquals(0.25f, pose.ty(1), EPS);
        instance.setFloat(instance.paramIndex("Height"), 1.5f);
        pose = frame(instance, definition);
        assertEquals(1.5f, pose.ty(1), EPS, "the same frame the variable changed");
        assertEquals(1.5f, drivenLogic(instance).lift, EPS);
    }

    /** A graph whose variable Height is wired to one pin of a Control Rig node. */
    private static AnimGraphInstance wiredGraph(String rigPins, String port) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Height", VarType.FLOAT, 0.25f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig = g.add(NodeTypeIds.CONTROL_RIG, opts("controlRig", "test:wired", "rigPins", rigPins));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode height = g.add(NodeTypeIds.VAR_GET, opts("var", "Height"));
        g.wire(player, "pose", rig, "source");
        g.wire(height, "out", rig, port);
        g.wire(rig, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(constX("a", "spine", 1f, 4f, true)))
                .newInstance();
    }

    /**
     * A construction may build the rig by its inputs, so it has them as the pins give them: the first one, on a rig
     * just made, and every one after the node starts over.
     */
    @Test
    void aConstructionReadsWhatThePinsGiveTheRigsVariables() {
        float[] built = {Float.NaN};
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input("Lift", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT, 9f))
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        built[0] =
                                context.variables().getFloat(context.variables().index("Lift"));
                    }
                })
                .build();
        AnimGraphInstance instance = wiredGraph("variable,number,Lift", "rigVariable_Lift");
        frame(instance, definition);
        assertEquals(0.25f, built[0], EPS, "the pin's, not the variable's own nine");
        instance.setFloat(instance.paramIndex("Height"), 1.5f);
        frame(instance, definition);
        assertEquals(0.25f, built[0], EPS, "built once");
        instance.resetToInitial();
        instance.setFloat(instance.paramIndex("Height"), 1.5f);
        frame(instance, definition);
        assertEquals(1.5f, built[0], EPS, "and built again as the pin has it then");
    }

    /**
     * A bone the rig hangs under a control is put where the animation has it, whatever a pin is doing to the control
     * that frame: the control is set first and the pose goes in after.
     */
    @Test
    void aBoneUnderAControlAPinMovesIsStillWhereTheAnimationHasIt() {
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .logic(() -> new RigLogic() {
                    @Override
                    public void construction(RigContext context) {
                        var grip = context.controller()
                                .addControl(
                                        "grip", null, new RigControlSettings(RigControlType.FLOAT), null, null, null);
                        context.controller().setParent(context.hierarchy().findBone("spine"), grip, true);
                    }
                })
                .build();
        AnimGraphInstance instance = wiredGraph("control,number,grip", "rigControl_grip");
        for (float height : new float[] {0.25f, 3f, -2f, -2f}) {
            instance.setFloat(instance.paramIndex("Height"), height);
            LocalPose pose = frame(instance, definition);
            assertEquals(height, node(instance).rig(instance).getControlFloat("grip", 0f), EPS, "the pin set it");
            assertEquals(1f, pose.tx(1), EPS, "with the control at " + height);
            assertEquals(0f, pose.ty(1), EPS, "with the control at " + height);
            assertEquals(0f, pose.tz(1), EPS, "with the control at " + height);
        }
    }

    /**
     * A variable or a control set once from outside stays set when the node starts over, as it does whenever the
     * state it is in is entered again: starting over is the rig's own memory, not what it was told.
     */
    @Test
    void whatWasSetOnTheRigFromOutsideLastsThroughTheNodeStartingOver() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:driven"));
        ControlRigDefinition definition = driven();
        frame(instance, definition);
        ControlRig rig = node(instance).rig(instance);
        rig.variables().setFloat(rig.variables().index("Lift"), 2f);
        assertTrue(rig.setControlFloat("height", 0.5f));
        LocalPose pose = frame(instance, definition);
        assertEquals(2.5f, pose.ty(1), EPS);
        Driven before = drivenLogic(instance);

        instance.resetToInitial();
        pose = frame(instance, definition);
        assertNotSame(before, drivenLogic(instance), "the rig did start over");
        assertEquals(2.5f, pose.ty(1), EPS, "with what it had been told");
    }

    private static com.lowdragmc.entitystudio.core.clip.Clip clipWithCurve(String name, String curveName, float value) {
        return new com.lowdragmc.entitystudio.core.clip.Clip(
                name,
                1f,
                true,
                new com.lowdragmc.entitystudio.core.clip.Track[] {linearXTrack("spine", 1f, 1f, 1f)},
                com.lowdragmc.entitystudio.core.clip.Clip.NO_NOTIFIES,
                new com.lowdragmc.entitystudio.core.clip.ClipCurve[] {
                    new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                            curveName,
                            com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                            new float[] {0f, 1f},
                            new float[] {value, value})
                },
                null);
    }

    private static AnimGraphInstance curveGraph(Map<String, Object> rigOptions) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig = g.add(NodeTypeIds.CONTROL_RIG, rigOptions);
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", rig, "source");
        g.wire(rig, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton3(), resolver(clipWithCurve("a", "Reach", 0.7f)))
                .newInstance();
    }

    @Test
    void aCurveOfTheGraphSetsAVariableAndAVariableComesOutAsACurve() {
        AnimGraphInstance instance = curveGraph(opts(
                "controlRig", "test:driven", "curveInputs", "Reach>Lift", "curveOutputs", "Done>Result;Nowhere>Lost"));
        ControlRigDefinition definition = driven();
        LocalPose pose = frame(instance, definition);
        assertEquals(0.7f, drivenLogic(instance).lift, EPS, "the curve this frame's animation carries");
        assertEquals(0.7f, pose.ty(1), EPS);
        assertEquals(1.4f, instance.curveValue("Result"), EPS, "there once the pose is out, the same frame");
        frame(instance, definition);
        assertEquals(1.4f, instance.curveValue("Result"), EPS, "and steady: what the rig says, not that piled up");
        assertEquals(0.7f, instance.curveValue("Reach"), EPS, "the curve it read is as it was");

        // Between one pose and the next the curve is held where the rig left it: an update sums the players afresh,
        // and what reads curves during it, or after it on a frame that makes no pose, still finds the rig's
        node(instance).preUpdate(instance, definition, new Matrix4f(), RigWorld.NONE);
        instance.update(DT);
        assertEquals(1.4f, instance.curveValue("Result"), EPS, "held through an update");
        instance.update(DT);
        assertEquals(1.4f, instance.curveValue("Result"), EPS, "and another, with no pose made between");
        frame(instance, definition);
        assertEquals(1.4f, instance.curveValue("Result"), EPS);
    }

    /** A rig with curves of its own: reads one the graph has, changes it, and makes another. */
    private static ControlRigDefinition curved(boolean[] sawReach, float[] reachSeen) {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> {
                    controller.addCurve("Reach", 0f);
                    controller.addCurve("Made", 0f);
                    controller.addCurve("Untouched", 0f);
                })
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        var h = context.hierarchy();
                        var reach = h.findCurve("Reach");
                        sawReach[0] = h.isCurveValueSet(reach);
                        reachSeen[0] = h.getCurveValue(reach);
                        h.setCurveValue(reach, h.getCurveValue(reach) * 2f);
                        h.setCurveValue(h.findCurve("Made"), 3f);
                    }
                })
                .build();
    }

    @Test
    void theRigsOwnCurvesTakeTheGraphsValuesAndGiveBackWhatTheRigWrote() {
        boolean[] saw = {false};
        float[] seen = {0f};
        AnimGraphInstance instance = curveGraph(opts("controlRig", "test:curved"));
        ControlRigDefinition definition = curved(saw, seen);
        frame(instance, definition);
        assertTrue(saw[0], "the graph's curve of that name came in");
        assertEquals(0.7f, seen[0], EPS);
        assertEquals(1.4f, instance.curveValue("Reach"), EPS, "what the rig made of it, once the pose is out");
        assertEquals(3f, instance.curveValue("Made"), EPS, "and a curve only the rig has");
        assertEquals(0f, instance.curveValue("Untouched"), EPS);
        for (int i = 0; i < 3; i++) {
            frame(instance, definition);
            assertEquals(0.7f, seen[0], EPS, "the rig is handed the animation's value each frame, not its own back");
            assertEquals(1.4f, instance.curveValue("Reach"), EPS, "steady");
            assertEquals(3f, instance.curveValue("Made"), EPS);
        }

        // with the curves not handed in, the rig's start each frame with no value
        AnimGraphInstance closed = curveGraph(opts("controlRig", "test:curved", "transferInputCurves", false));
        frame(closed, definition);
        assertFalse(saw[0]);
        assertEquals(0f, seen[0], EPS);
        assertEquals(3f, closed.curveValue("Made"), EPS, "what it writes still goes on");
        assertEquals(0f, closed.curveValue("Reach"), EPS, "and what it wrote over is the rig's: twice nothing");
    }

    /**
     * At an alpha of a half the curves go halfway from what the animation has to what the rig made of them, as the
     * bones do; at none the rig does not run and they are the animation's.
     */
    @Test
    void anAlphaBelowOneTakesTheCurvesPartOfTheWay() {
        boolean[] saw = {false};
        float[] seen = {0f};
        ControlRigDefinition definition = curved(saw, seen);
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Alpha", VarType.FLOAT, 0.5f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig = g.add(NodeTypeIds.CONTROL_RIG, opts("controlRig", "test:curved"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode alpha = g.add(NodeTypeIds.VAR_GET, opts("var", "Alpha"));
        g.wire(player, "pose", rig, "source");
        g.wire(alpha, "out", rig, "alpha");
        g.wire(rig, "pose", out, "result");
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()), skeleton3(), resolver(clipWithCurve("a", "Reach", 0.7f)))
                .newInstance();
        for (int i = 0; i < 3; i++) {
            frame(instance, definition);
            assertEquals(0.7f, seen[0], EPS, "frame " + i + ": the rig is handed the animation's value whole");
            assertEquals(1.05f, instance.curveValue("Reach"), EPS, "frame " + i + ": halfway from 0.7 to 1.4");
            assertEquals(1.5f, instance.curveValue("Made"), EPS, "frame " + i + ": halfway from nothing to 3");
        }
        instance.setFloat(instance.paramIndex("Alpha"), 0f);
        frame(instance, definition);
        assertEquals(0.7f, instance.curveValue("Reach"), EPS, "off, the curves are the animation's");
        assertEquals(0f, instance.curveValue("Made"), EPS);
    }

    /**
     * Two rigs one after the other on the same pose, both writing the same curve: the second is handed what the first
     * made of it, and what the graph ends the frame with is the second's. Every frame the same.
     */
    @Test
    void ofTwoRigsWritingOneCurveTheLaterHasItAndReadsTheEarliers() {
        float[] firstSaw = {0f};
        float[] secondSaw = {0f};
        ControlRigDefinition first = settingReach(firstSaw, 1f);
        ControlRigDefinition second = settingReach(secondSaw, 2f);
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode later = g.add(NodeTypeIds.CONTROL_RIG, opts("controlRig", "test:second"));
        IRNode earlier = g.add(NodeTypeIds.CONTROL_RIG, opts("controlRig", "test:first"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        g.wire(player, "pose", earlier, "source");
        g.wire(earlier, "pose", later, "source");
        g.wire(later, "pose", out, "result");
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        compileOk(g.build()), skeleton3(), resolver(clipWithCurve("a", "Reach", 0.7f)))
                .newInstance();
        LocalPose pose = new LocalPose(3);
        for (int i = 0; i < 4; i++) {
            for (ControlRigNode node : instance.nodesOf(ControlRigNode.class)) {
                boolean isFirst = node.rigRef(instance).equals("test:first");
                node.preUpdate(instance, isFirst ? first : second, new Matrix4f(), RigWorld.NONE);
            }
            instance.update(DT);
            instance.evaluate(pose);
            assertEquals(0.7f, firstSaw[0], EPS, "frame " + i + ": the earlier is handed the animation's");
            assertEquals(1f, secondSaw[0], EPS, "frame " + i + ": the later what the earlier made of it");
            assertEquals(2f, instance.curveValue("Reach"), EPS, "frame " + i + ": and the graph has the later's");
        }
    }

    /** A rig with the curve Reach that notes what it was handed for it and sets it to {@code value}. */
    private static ControlRigDefinition settingReach(float[] saw, float value) {
        return ControlRigDefinition.builder()
                .importBonesOnBind()
                .hierarchy(controller -> controller.addCurve("Reach", 0f))
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        var reach = context.hierarchy().findCurve("Reach");
                        saw[0] = context.hierarchy().getCurveValue(reach);
                        context.hierarchy().setCurveValue(reach, value);
                    }
                })
                .build();
    }

    @Test
    void aNodesOwnEventQueueIsWhatItsRigRuns() {
        AnimGraphInstance instance = graph(opts("controlRig", "test:driven", "eventQueue", "Backwards Solve"));
        ControlRigDefinition definition = driven();
        frame(instance, definition);
        frame(instance, definition);
        assertEquals(2, drivenLogic(instance).backwards);
        assertEquals(0, drivenLogic(instance).forwards);

        // a queue that constructs every frame: the rig's elements are new ones each time, and the pose still
        // comes out of the ones that are there
        AnimGraphInstance rebuilt = graph(opts("controlRig", "test:lift", "eventQueue", "Construction;Forwards Solve"));
        ControlRigDefinition lifting = lifting();
        for (int i = 0; i < 3; i++) {
            LocalPose pose = frame(rebuilt, lifting);
            assertEquals(2f, pose.ty(1), EPS, "frame " + i);
            assertEquals(1f, pose.tx(1), EPS);
        }
        assertEquals(4, logic(rebuilt).constructions, "once before the first pose went in, then once a frame");
    }

    /**
     * Two players blended by the variable Mix into a Control Rig node. The first plays the curve Reach at
     * {@code reach}, the second has no curves; at a Mix of one the first is not updated, so nothing plays Reach.
     */
    private static AnimGraphInstance mixedCurveGraph(float reach, Map<String, Object> rigOptions) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("Mix", VarType.FLOAT, 0f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode rig = g.add(NodeTypeIds.CONTROL_RIG, rigOptions);
        IRNode blend = g.add(NodeTypeIds.BLEND);
        IRNode a = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode b = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "b"));
        IRNode mix = g.add(NodeTypeIds.VAR_GET, opts("var", "Mix"));
        g.wire(a, "pose", blend, "a");
        g.wire(b, "pose", blend, "b");
        g.wire(mix, "out", blend, "alpha");
        g.wire(blend, "pose", rig, "source");
        g.wire(rig, "pose", out, "result");
        return AnimGraphBinding.bind(
                        compileOk(g.build()),
                        skeleton3(),
                        resolver(clipWithCurve("a", "Reach", reach), constX("b", "spine", 1f, 4f, true)))
                .newInstance();
    }

    /**
     * Which of its curves the animation supplies is something a rig can ask, and the answer is this frame's: a curve
     * played at nothing has a value, one that nothing is playing has none, and the rig having written the curve
     * itself the frame before does not make it played.
     */
    @Test
    void aCurveHasAValueForTheRigOnlyWhileSomethingPlaysIt() {
        boolean[] saw = {false};
        float[] seen = {0f};
        ControlRigDefinition definition = curved(saw, seen);
        AnimGraphInstance instance = mixedCurveGraph(0.7f, opts("controlRig", "test:curved"));
        frame(instance, definition);
        frame(instance, definition);
        assertTrue(saw[0]);
        assertEquals(0.7f, seen[0], EPS);
        assertEquals(1.4f, instance.curveValue("Reach"), EPS, "the rig doubles it and gives it back");

        instance.setFloat(instance.paramIndex("Mix"), 1f);
        frame(instance, definition);
        assertFalse(saw[0], "nothing plays it now; what the rig itself gave it last frame does not count");
        assertEquals(0f, seen[0], EPS);
        frame(instance, definition);
        assertFalse(saw[0], "and it stays that way, though the rig goes on writing the curve");

        instance.setFloat(instance.paramIndex("Mix"), 0f);
        frame(instance, definition);
        assertTrue(saw[0], "played again, it has a value again");
        assertEquals(0.7f, seen[0], EPS);

        AnimGraphInstance still = mixedCurveGraph(0f, opts("controlRig", "test:curved"));
        frame(still, definition);
        assertTrue(saw[0], "a curve played at nothing is played");
        assertEquals(0f, seen[0], EPS);
    }

    /** A curve read into a variable that nothing is playing leaves the variable where it was. */
    @Test
    void aCurveNothingPlaysLeavesItsVariableAsItWas() {
        AnimGraphInstance instance =
                mixedCurveGraph(0.7f, opts("controlRig", "test:driven", "curveInputs", "Reach>Lift"));
        ControlRigDefinition definition = driven();
        frame(instance, definition);
        assertEquals(0.7f, drivenLogic(instance).lift, EPS);
        instance.setFloat(instance.paramIndex("Mix"), 1f);
        frame(instance, definition);
        frame(instance, definition);
        assertEquals(0.7f, drivenLogic(instance).lift, EPS, "there is no value to hand over, which is not zero");
    }

    /** A rig that is taken away has no say in the curves any more: they are the animation's again. */
    @Test
    void aRigThatIsGoneStopsGivingToTheCurves() {
        boolean[] saw = {false};
        float[] seen = {0f};
        ControlRigDefinition definition = curved(saw, seen);
        AnimGraphInstance instance = curveGraph(opts("controlRig", "test:curved"));
        frame(instance, definition);
        frame(instance, definition);
        assertEquals(1.4f, instance.curveValue("Reach"), EPS);
        assertEquals(3f, instance.curveValue("Made"), EPS);
        frame(instance, null);
        assertEquals(0.7f, instance.curveValue("Reach"), EPS, "the very frame it went");
        assertEquals(0f, instance.curveValue("Made"), EPS);
        frame(instance, definition);
        frame(instance, definition);
        assertEquals(1.4f, instance.curveValue("Reach"), EPS, "and back with it");
        assertEquals(0.7f, seen[0], EPS, "handed the animation's value, not what it gave before it went");
    }

    /**
     * One curve of the graph written twice over by the same node, as a curve of the rig's own and from a variable:
     * it is the variable's, and it is read back as the animation has it, not as either wrote it.
     */
    @Test
    void aCurveBothTheRigAndAVariableWriteIsTheVariables() {
        float[] plain = {0f};
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input("Plain", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT, 0f)
                        .output("Done", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT))
                .hierarchy(controller -> controller.addCurve("Reach", 0f))
                .logic(() -> new RigLogic() {
                    @Override
                    public void forwardsSolve(RigContext context) {
                        var variables = context.variables();
                        plain[0] = variables.getFloat(variables.index("Plain"));
                        variables.setFloat(variables.index("Done"), 4f);
                        context.hierarchy().setCurveValue(context.hierarchy().findCurve("Reach"), 5f);
                    }
                })
                .build();
        AnimGraphInstance instance =
                curveGraph(opts("controlRig", "test:both", "curveInputs", "Reach>Plain", "curveOutputs", "Done>Reach"));
        for (int i = 0; i < 4; i++) {
            frame(instance, definition);
            assertEquals(0.7f, plain[0], EPS, "frame " + i + ": the curve as the animation plays it");
        }
        assertEquals(4f, instance.curveValue("Reach"), EPS, "the variable's, written after the rig's own curves");
    }

    /**
     * A rig that looks nothing up by name while it solves, so that what a frame of it allocates is the node's doing:
     * it finds what it works on once and keeps it.
     */
    private static final class Quiet implements RigLogic {
        RigBoneElement spine;
        com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement reach;
        com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement made;
        com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement height;
        int lift;
        int done;
        int solves;
        final Trs scratch = new Trs();
        final com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue value =
                new com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue();

        @Override
        public void forwardsSolve(RigContext context) {
            var h = context.hierarchy();
            var variables = context.variables();
            if (spine == null) {
                spine = h.findBone("spine");
                reach = h.findCurve("Reach");
                made = h.findCurve("Made");
                height = h.findControl("height");
                lift = variables.index("Lift");
                done = variables.index("Done");
            }
            solves++;
            float by = variables.getFloat(lift);
            variables.setFloat(done, by * 2f);
            h.setCurveValue(reach, h.getCurveValue(reach) * 2f);
            h.setCurveValue(made, 3f);
            context.rig().getControlValue(height, value);
            h.getLocalTransform(spine, scratch);
            scratch.translation.y += by + value.values[0];
            h.setLocalTransform(spine, scratch, true);
        }
    }

    /**
     * The node runs for every character on every frame, with whatever its author has crossing. With a pin of each
     * kind, a curve each way and curves of the rig's own, a frame of it makes no garbage.
     */
    @Test
    void aFrameWithPinsAndCurvesCrossingAllocatesNothing() {
        var threads = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(threads instanceof com.sun.management.ThreadMXBean);
        var bean = (com.sun.management.ThreadMXBean) threads;
        org.junit.jupiter.api.Assumptions.assumeTrue(bean.isThreadAllocatedMemorySupported());
        ControlRigDefinition definition = ControlRigDefinition.builder()
                .importBonesOnBind()
                .variables(v -> v.input("Lift", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT, 0f)
                        .input("On", com.lowdragmc.entitystudio.core.rigvm.RigType.BOOL, false)
                        .input("Steps", com.lowdragmc.entitystudio.core.rigvm.RigType.INT, 0)
                        .input("Offset", com.lowdragmc.entitystudio.core.rigvm.RigType.VECTOR3, null)
                        .input("Plain", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT, 0f)
                        .output("Done", com.lowdragmc.entitystudio.core.rigvm.RigType.FLOAT))
                .hierarchy(controller -> {
                    controller.addControl(
                            "height", null, new RigControlSettings(RigControlType.FLOAT), null, null, null);
                    controller.addControl(
                            "aim", null, new RigControlSettings(RigControlType.POSITION), null, null, null);
                    controller.addCurve("Reach", 0f);
                    controller.addCurve("Made", 0f);
                })
                .logic(Quiet::new)
                .build();
        AnimGraphInstance instance = curveGraph(opts(
                "controlRig",
                "test:quiet",
                "rigPins",
                "variable,number,Lift;variable,number,On;variable,number,Steps;variable,vector,Offset;"
                        + "control,number,height;control,vector,aim",
                "pin.rigVariable_Lift",
                0.5f,
                "pin.rigVariable_On",
                1f,
                "pin.rigVariable_Steps",
                2f,
                "pin.rigVariable_Offset",
                new float[] {1f, 2f, 3f},
                "pin.rigControl_height",
                0.25f,
                "pin.rigControl_aim",
                new float[] {7f, 8f, 9f},
                "curveInputs",
                "Reach>Plain",
                "curveOutputs",
                "Done>Result"));
        // The same animation with no Control Rig node on it, to take off what a graph allocates by itself. The two
        // are run turn and turn about, so that neither is measured on code the other has warmed up.
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.wire(g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a")), "pose", g.add(NodeTypeIds.OUTPUT_POSE), "result");
        AnimGraphInstance bare = AnimGraphBinding.bind(
                        compileOk(g.build()), skeleton3(), resolver(clipWithCurve("a", "Reach", 0.7f)))
                .newInstance();
        ControlRigNode node = node(instance);
        Matrix4f stands = new Matrix4f();
        LocalPose out = new LocalPose(3);
        LocalPose bareOut = new LocalPose(3);
        // the first frames make the rig and match it to the skeleton and the graph: not what is measured
        for (int frame = 0; frame < 10; frame++) {
            bare.update(DT);
            bare.evaluate(bareOut);
            node.preUpdate(instance, definition, stands, RigWorld.NONE);
            instance.update(DT);
            instance.evaluate(out);
        }
        long id = Thread.currentThread().getId();
        long crossing = 0;
        long alone = 0;
        for (int round = 0; round < 20; round++) {
            long before = bean.getThreadAllocatedBytes(id);
            for (int frame = 0; frame < 100; frame++) {
                bare.update(DT);
                bare.evaluate(bareOut);
            }
            long between = bean.getThreadAllocatedBytes(id);
            for (int frame = 0; frame < 100; frame++) {
                node.preUpdate(instance, definition, stands, RigWorld.NONE);
                instance.update(DT);
                instance.evaluate(out);
            }
            alone += between - before;
            crossing += bean.getThreadAllocatedBytes(id) - between;
        }
        long allocated = crossing - alone;

        // it was all crossing while that was measured, or the number says nothing
        Quiet rig = (Quiet) node.rig(instance).logic();
        assertEquals(2010, rig.solves);
        assertEquals(0.75f, out.ty(1), EPS, "the number pin and the control's");
        assertEquals(1f, instance.curveValue("Result"), EPS, "a variable out as a curve");
        assertEquals(1.4f, instance.curveValue("Reach"), EPS, "a curve of the rig's own, in and back out");
        assertEquals(3f, instance.curveValue("Made"), EPS);
        var variables = node.rig(instance).variables();
        assertEquals(0.7f, variables.getFloat(variables.index("Plain")), EPS, "a curve into a variable");
        assertNull(node.nextMessage(instance), "and nothing was complained of");
        // measured from the eleventh frame, with nothing compiled yet to hide a temporary; one iterator or boxed
        // number a frame would be 32 to 64 kB here
        System.out.printf(
                "[control rig node] pins and curves crossing: %d bytes/2000 frames over a graph's own %d%n",
                allocated, alone);
        assertTrue(allocated < 8_000, "allocated " + allocated + " bytes over 2000 frames, more than the graph alone");
    }
}
