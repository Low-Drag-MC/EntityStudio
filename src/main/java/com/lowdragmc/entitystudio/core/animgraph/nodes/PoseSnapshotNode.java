package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.PoseSnapshot;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;

/**
 * <b>The pose a snapshot kept</b> — Unreal's {@code FAnimNode_PoseSnapshot} in its Named Snapshot mode: the reference pose,
 * with every joint the snapshot saved under its name has put as it was — what a body getting up blends out of after lying
 * as a ragdoll. A name nothing was saved under is the reference pose.
 */
public final class PoseSnapshotNode extends AnimNode {

    private final String snapshotName;

    public PoseSnapshotNode(String snapshotName) {
        super(-1);
        this.snapshotName = snapshotName;
    }

    public String snapshotName() {
        return snapshotName;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        Skeleton skeleton = instance.binding().skeleton();
        skeleton.copyBindPoseTo(out);
        PoseSnapshot snapshot = instance.poseSnapshot(snapshotName);
        if (snapshot != null) {
            snapshot.applyTo(skeleton, out);
        }
    }
}
