package com.lowdragmc.entitystudio.core.animgraph;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.GB;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.compileOk;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.opts;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.resolver;
import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.compile.NodeTypeIds;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.skeleton.Joint;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

/**
 * UE's pose snapshot (doc 56 §20): a pose drawn taken apart into each joint's transform relative to its parent, kept under a
 * name, and put back by the Pose Snapshot node — joint for joint on its own rig, by name on another; a name nothing was saved
 * under is the reference pose.
 */
class PoseSnapshotNodeTest {

    private static final float EPS = 1e-5f;

    /** {@code PoseSnapshot(name) → Output}. */
    private static AnimGraphInstance instance(Skeleton skeleton, String name) {
        GB g = new GB(IRGraph.ANIMGRAPH);
        IRNode out = g.add(NodeTypeIds.OUTPUT_POSE);
        IRNode snapshot = g.add(NodeTypeIds.POSE_SNAPSHOT, opts("snapshotName", name));
        g.wire(snapshot, "pose", out, "result");
        return AnimGraphBinding.bind(compileOk(g.build()), skeleton, resolver()).newInstance();
    }

    /** A bent pose of {@code skeleton}: every joint moved and turned off its bind pose. */
    private static ModelPose bent(Skeleton skeleton) {
        LocalPose local = new LocalPose(skeleton.jointCount());
        for (int i = 0; i < skeleton.jointCount(); i++) {
            Quaternionf turn = new Quaternionf().rotateXYZ(0.3f * (i + 1), -0.2f * i, 0.1f);
            local.setTranslation(i, i, 2 * i + 1, -i);
            local.setRotation(i, turn.x, turn.y, turn.z, turn.w);
        }
        ModelPose pose = new ModelPose(skeleton.jointCount());
        pose.computeFrom(skeleton, local);
        return pose;
    }

    private static void assertSame(
            LocalPose expected, int expectedJoint, LocalPose actual, int actualJoint, String what) {
        assertEquals(expected.tx(expectedJoint), actual.tx(actualJoint), EPS, what + " tx");
        assertEquals(expected.ty(expectedJoint), actual.ty(actualJoint), EPS, what + " ty");
        assertEquals(expected.tz(expectedJoint), actual.tz(actualJoint), EPS, what + " tz");
        float dot = expected.rx(expectedJoint) * actual.rx(actualJoint)
                + expected.ry(expectedJoint) * actual.ry(actualJoint)
                + expected.rz(expectedJoint) * actual.rz(actualJoint)
                + expected.rw(expectedJoint) * actual.rw(actualJoint);
        assertEquals(1, Math.abs(dot), EPS, what + " turn");
    }

    /** ⭐ Saved under a name, the node of that name draws the pose that was taken, joint for joint. */
    @Test
    void theNodeDrawsThePoseSavedUnderItsName() {
        Skeleton skeleton = skeleton3();
        ModelPose taken = bent(skeleton);
        AnimGraphInstance instance = instance(skeleton, "Ragdoll");
        instance.savePoseSnapshot(PoseSnapshot.of("", skeleton, taken).named("Ragdoll"));
        instance.update(0.05f);
        LocalPose out = new LocalPose(skeleton.jointCount());
        instance.evaluate(out);
        ModelPose drawn = new ModelPose(skeleton.jointCount());
        drawn.computeFrom(skeleton, out);
        for (int i = 0; i < skeleton.jointCount(); i++) {
            for (int c = 0; c < 16; c++) {
                assertEquals(
                        taken.matrix(i).get(c / 4, c % 4),
                        drawn.matrix(i).get(c / 4, c % 4),
                        1e-4f,
                        "joint " + i + " drawn where it was taken");
            }
        }
    }

    /** A name nothing was saved under, or a snapshot of nothing, is the reference pose. */
    @Test
    void aNameNothingWasSavedUnderIsTheReferencePose() {
        Skeleton skeleton = skeleton3();
        AnimGraphInstance instance = instance(skeleton, "Ragdoll");
        instance.savePoseSnapshot(PoseSnapshot.of("", skeleton, bent(skeleton)).named("Other"));
        instance.savePoseSnapshot(PoseSnapshot.INVALID.named("Ragdoll"));
        instance.update(0.05f);
        LocalPose out = new LocalPose(skeleton.jointCount());
        instance.evaluate(out);
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        for (int i = 0; i < skeleton.jointCount(); i++) {
            assertSame(bind, i, out, i, "joint " + i);
        }
        assertFalse(PoseSnapshot.INVALID.isValid());
    }

    /** On another rig the joints are matched by name: the ones it shares take the snapshot, the rest their bind pose. */
    @Test
    void onAnotherRigTheJointsAreMatchedByName() {
        Skeleton taken = skeleton3();
        PoseSnapshot snapshot = PoseSnapshot.of("Ragdoll", taken, bent(taken));
        // reordered, one renamed, one more
        Skeleton other = new Skeleton(
                new Joint[] {new Joint("root", -1), new Joint("arm", 0), new Joint("tail", 0), new Joint("spine", 0)},
                new LocalPose(4));
        LocalPose out = new LocalPose(other.jointCount());
        other.copyBindPoseTo(out);
        snapshot.applyTo(other, out);
        LocalPose kept = snapshot.localTransforms();
        assertSame(kept, 0, out, 0, "root");
        assertSame(kept, 2, out, 1, "arm, by name");
        assertSame(kept, 1, out, 3, "spine, by name");
        assertEquals(0, out.tx(2), EPS, "the tail it does not have keeps its bind pose");
        assertEquals(1, out.rw(2), EPS, "the tail unturned");
        assertTrue(snapshot.isValid());
        assertEquals("Ragdoll", snapshot.snapshotName());
        assertEquals(3, snapshot.boneCount());
    }
}
