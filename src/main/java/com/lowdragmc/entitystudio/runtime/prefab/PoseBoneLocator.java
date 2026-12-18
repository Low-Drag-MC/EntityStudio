package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Where a joint of a posed skeleton is in the world: what a notify that attaches a sound or an effect to a bone asks
 * ({@code MeshComp->GetSocketTransform}).
 *
 * <p>Two compositions, the same ones the renderer makes. In the tree: {@code rig.world × modelPose.matrix(joint)},
 * exactly {@link ESTransform#localToWorld()} for a driven bone. From the tree to the level:
 * {@link ESObject#levelMatrix}. On an entity that is the entity's position, then the three operations
 * {@code ESMountRenderer.drawMounts} pushes, in that order (the body orientation {@link IESEntity#esOrientation}, the
 * half turn Minecraft's models need, the host scale); for a tree put in the level by itself, where it was put. An
 * editor preview's tree is in no level, and its tree space is the scene's world.
 *
 * <p>Answers off the last evaluated pose. A notify fires after the update that crossed it, so that pose is the one the
 * frame is about to draw; asking mid-update would be asking a worker.
 */
public final class PoseBoneLocator implements BoneLocator {

    private final IPoseSource source;

    public PoseBoneLocator(IPoseSource source) {
        this.source = source;
    }

    /** The pose it answers off. */
    public IPoseSource source() {
        return source;
    }

    @Override
    public boolean boneWorld(String bone, Matrix4f dest) {
        return boneWorld(bone, dest, 1f);
    }

    @Override
    public boolean boneWorld(String bone, Matrix4f dest, float partialTicks) {
        return boneWorld(bone, dest, partialTicks, 0.0, 0.0, 0.0);
    }

    /**
     * Exact: the origin goes into {@link PrefabInstance#hostToWorld} before the host's double position is narrowed,
     * the only place the precision can be kept.
     */
    @Override
    public boolean boneWorld(
            String bone, Matrix4f dest, float partialTicks, double originX, double originY, double originZ) {
        Skeleton skeleton = source.poseSkeleton();
        ModelPose pose = source.modelPose();
        ESObject rig = source.poseRoot();
        if (skeleton == null || pose == null || rig == null) {
            return false;
        }
        int joint = skeleton.indexOf(bone);
        if (joint < 0 || joint >= pose.size()) {
            return false;
        }
        // the rig's own level matrix, then the joint under it: on an entity, in the level by itself, or a
        // preview's own space — one answer for all three
        rig.levelMatrix(dest, partialTicks, originX, originY, originZ).mul(pose.matrix(joint));
        return true;
    }

    /** The rig's {@link ESObject#levelChain}, then each joint from the skeleton's root down to the bone. */
    @Override
    public boolean boneChain(String bone, TransformChain dest, float partialTicks) {
        Skeleton skeleton = source.poseSkeleton();
        ModelPose pose = source.modelPose();
        ESObject rig = source.poseRoot();
        if (skeleton == null || pose == null || rig == null) {
            return false;
        }
        int joint = skeleton.indexOf(bone);
        if (joint < 0 || joint >= pose.size()) {
            return false;
        }
        rig.levelChain(dest, partialTicks);
        Matrix4f rigLevel = dest.matrix(new Matrix4f());
        Matrix4f scratch = new Matrix4f();
        pushAncestors(dest, rigLevel, skeleton, pose, joint, scratch);
        // the same product as boneWorld's, so the chain ends exactly where the bone is
        dest.push(rigLevel.mul(pose.matrix(joint), scratch), jointKey(skeleton, joint));
        return true;
    }

    /** The joints above {@code joint}, root first, each where the level sees it; the joint itself is the caller's. */
    static void pushAncestors(
            TransformChain dest, Matrix4fc rigLevel, Skeleton skeleton, ModelPose pose, int joint, Matrix4f scratch) {
        if (joint < 0 || joint >= skeleton.jointCount()) {
            return;
        }
        int parent = skeleton.joint(joint).parent();
        if (parent < 0 || parent >= pose.size()) {
            return;
        }
        pushAncestors(dest, rigLevel, skeleton, pose, parent, scratch);
        dest.push(rigLevel.mul(pose.matrix(parent), scratch), jointKey(skeleton, parent));
    }

    private static long jointKey(Skeleton skeleton, int joint) {
        return System.identityHashCode(skeleton) * 31L + joint;
    }
}
