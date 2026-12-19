package com.lowdragmc.entitystudio.gui.editor.clip;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Where a bone of the clip editor's preview was at a time of the clip that has passed: the clip editor's answer to
 * {@code PreviewFxScrub.Scene#bonesAt}, as {@code MontagePoseAt} is the montage editor's. An effect notify replayed by
 * a scrub is placed, and its copied pose taken, from the moment it fired, not from the playhead.
 *
 * <p>The preview as it showed that moment: the clip's pose then ({@link AnimationComponent#samplePoseAt}), under the
 * preview's root where the viewport's Root Motion setting put it then ({@link RootMotionPreview#place}). Nothing of
 * the preview is moved to ask.
 */
final class ClipPoseAt implements BoneLocator {

    private final Skeleton skeleton;
    private final ModelPose pose;
    private final ESObject rig;
    /** From where the preview's root stands now to where it stood then, in the tree's space. */
    private final Matrix4f moved;

    private ClipPoseAt(Skeleton skeleton, ModelPose pose, ESObject rig, Matrix4f moved) {
        this.skeleton = skeleton;
        this.pose = pose;
        this.rig = rig;
        this.moved = moved;
    }

    /**
     * @param now  where the root's placement stands now ({@link RootMotionPreview#place}'s last answer)
     * @param then where it stood at {@code seconds}
     * @return null while the preview has nothing posed to ask
     */
    @Nullable
    static BoneLocator of(
            AnimationComponent driver,
            RootMotionPreview.Placement now,
            RootMotionPreview.Placement then,
            float seconds) {
        Skeleton skeleton = driver.poseSkeleton();
        ESObject rig = driver.poseRoot();
        if (skeleton == null || rig == null) {
            return null;
        }
        LocalPose local = new LocalPose(skeleton.jointCount());
        if (!driver.samplePoseAt(seconds, local)) {
            return null;
        }
        ModelPose pose = new ModelPose(skeleton.jointCount());
        pose.computeFrom(skeleton, local);
        Matrix4f moved = placed(then).mul(placed(now).invert());
        return new ClipPoseAt(skeleton, pose, rig, moved);
    }

    /** A placement as the preview puts it on its root: moved, then turned about +Y. */
    private static Matrix4f placed(RootMotionPreview.Placement placement) {
        return new Matrix4f().translation(placement.position).rotateY(placement.yaw);
    }

    @Override
    public boolean boneWorld(String bone, Matrix4f dest) {
        return boneWorld(bone, dest, 1f);
    }

    @Override
    public boolean boneWorld(String bone, Matrix4f dest, float partialTicks) {
        return boneWorld(bone, dest, partialTicks, 0.0, 0.0, 0.0);
    }

    /** As {@code PoseBoneLocator} answers the live pose: the rig in the level, then the joint under it. */
    @Override
    public boolean boneWorld(
            String bone, Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        int joint = skeleton.indexOf(bone);
        if (joint < 0 || joint >= pose.size()) {
            return false;
        }
        Matrix4f inTree =
                new Matrix4f(moved).mul(rig.transform().localToWorld()).mul(pose.matrix(joint));
        PrefabInstance tree = rig.tree();
        if (tree == null) {
            dest.set(inTree);
        } else {
            tree.hostToWorld(dest, partialTicks, originX, originY, originZ).mul(inTree);
        }
        return true;
    }
}
