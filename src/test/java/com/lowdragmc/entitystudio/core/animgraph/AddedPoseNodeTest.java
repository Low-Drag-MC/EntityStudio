package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.*;
import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.compile.PoseNodeCompilers;
import com.lowdragmc.entitystudio.core.animgraph.control.BoneTransforms;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ValuePin;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * A pose node another mod adds (doc 80 §4.9): registered by type id, compiled from what its editor node saved with the
 * pins and links ES's own nodes get, and run like one. A {@code WheelController} in a vehicle mod is this shape.
 */
class AddedPoseNodeTest {

    private static final String LIFT = "testmod:lift";
    private static final float EPS = 1e-4f;

    @AfterEach
    void unregister() {
        PoseNodeCompilers.unregister(LIFT);
    }

    /** Raises one bone by its Height pin, through the skeletal-control base as a mod's control would be. */
    private static final class Lift extends SkeletalControlNode<SkeletalControlNode.State> {
        private final String bone;
        private final ValuePin height;
        private int joint = -1;

        Lift(Links links, String bone, ValuePin height, int slot) {
            super(links, slot);
            this.bone = bone;
            this.height = height;
        }

        @Override
        protected void initializeBoneReferences(Skeleton skeleton, State state) {
            joint = skeleton.indexOf(bone);
        }

        @Override
        protected boolean isValidToEvaluate(Skeleton skeleton, State state) {
            return joint >= 0;
        }

        @Override
        protected void evaluateSkeletalControl(
                AnimGraphInstance instance,
                Skeleton skeleton,
                State state,
                ModelPose model,
                LocalPose local,
                BoneTransforms out) {
            Matrix4f target = out.add(joint).set(model.matrix(joint));
            target.m31(target.m31() + height.eval(instance));
        }
    }

    private static void registerLift() {
        PoseNodeCompilers.register(
                LIFT,
                context -> new Lift(
                        context.skeletalControlLinks(),
                        context.node().stringOption("bone", ""),
                        context.valuePin("height", 0f),
                        context.nextStateSlot()));
    }

    /** {@code Output ← Lift(spine, height ← H) ← clip}. */
    private static IRGraph lifted() {
        GB g = new GB(IRGraph.ANIMGRAPH);
        g.var("H", VarType.FLOAT, 2f);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode lift = g.add(LIFT, opts("bone", "spine"));
        IRNode player = g.add(NodeTypeIds.SEQUENCE_PLAYER, opts("clip", "a"));
        IRNode height = g.add(NodeTypeIds.VAR_GET, opts("var", "H"));
        g.wire(player, "pose", lift, "source");
        g.wire(height, "out", lift, "height");
        g.wire(lift, "pose", out, "result");
        return g.build();
    }

    @Test
    void aPoseNodeAModAddsCompilesAndRuns() {
        registerLift();
        CompileResult result = AnimGraphCompiler.compile(lifted());
        assertTrue(result.success(), () -> "compile failed: " + result.report().messages());
        AnimGraphInstance instance = AnimGraphBinding.bind(
                        result.graph(), skeleton3(), resolver(constX("a", "spine", 1f, 1f, true)))
                .newInstance();
        instance.update(0.1f);
        LocalPose pose = new LocalPose(3);
        instance.evaluate(pose);
        Vector3f spine = pose.getTranslation(1, new Vector3f());
        assertEquals(1f, spine.x, EPS, "the clip's pose came through its source pin");
        assertEquals(2f, spine.y, EPS, "and its height pin read the variable");
        assertEquals(1, instance.nodesOf(Lift.class).size(), "it is a node of the graph like any other");

        instance.setFloat(instance.paramIndex("H"), 0.5f);
        instance.update(0.1f);
        instance.evaluate(pose);
        assertEquals(0.5f, pose.getTranslation(1, new Vector3f()).y, EPS, "the pin follows the variable");
    }

    @Test
    void withNothingRegisteredItIsStillNotAPoseNode() {
        CompileResult result = AnimGraphCompiler.compile(lifted());
        assertFalse(result.success());
        assertTrue(result.report().messages().toString().contains("not a pose node: " + LIFT));
    }

    @Test
    void aCompilerThatThrowsFailsItsBlueprintAndSaysWhy() {
        PoseNodeCompilers.register(LIFT, context -> {
            throw new IllegalStateException("no wheels");
        });
        CompileResult result = AnimGraphCompiler.compile(lifted());
        assertFalse(result.success());
        assertTrue(result.report().messages().toString().contains("no wheels"));
    }

    @Test
    void anIdWithoutANamespaceIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> PoseNodeCompilers.register("anim.lift", c -> null));
        assertThrows(IllegalArgumentException.class, () -> PoseNodeCompilers.register(":lift", c -> null));
        assertThrows(IllegalArgumentException.class, () -> PoseNodeCompilers.register("testmod:", c -> null));
    }
}
