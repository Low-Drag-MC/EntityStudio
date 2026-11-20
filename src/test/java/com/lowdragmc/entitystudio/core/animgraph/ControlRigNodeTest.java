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
}
