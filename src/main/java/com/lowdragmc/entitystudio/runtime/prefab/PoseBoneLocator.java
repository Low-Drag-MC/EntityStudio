package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import org.joml.Matrix4f;

/**
 * Where a joint of a posed skeleton is <b>in the world</b> — what a notify that attaches a sound
 * or an effect to a bone asks ({@code MeshComp->GetSocketTransform}).
 *
 * <p>Two compositions, the same ones the renderer makes. In the tree: {@code rig.world ×
 * modelPose.matrix(joint)}, exactly {@link ESTransform#localToWorld()} for a driven bone. From the
 * tree to the world, when the tree rides an entity: {@link PrefabInstance#hostToWorld} — the
 * entity's position, then the three operations {@code ESMountRenderer.drawMounts} pushes before it
 * draws, in that order (the body orientation {@link IESEntity#esOrientation}, the half turn
 * Minecraft's models need, the host scale); the renderer takes the position from the pose stack it
 * is handed. An editor preview's tree rides nothing, and its tree space is the scene's world.
 *
 * <p>Answers off the <b>last evaluated</b> pose. A notify fires after the update that crossed it,
 * so that pose is the one the frame is about to draw; asking mid-update would be asking a worker.
 */
public final class PoseBoneLocator implements BoneLocator {

    private final IPoseSource source;
    private final Matrix4f hostMatrix = new Matrix4f();

    public PoseBoneLocator(IPoseSource source) {
        this.source = source;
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
     * Exact: the origin goes into {@link PrefabInstance#hostToWorld} <i>before</i> the host's
     * double position is narrowed, which is the only place the precision can be kept.
     */
    @Override
    public boolean boneWorld(String bone, Matrix4f dest, float partialTicks,
                             double originX, double originY, double originZ) {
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
        dest.set(rig.transform().localToWorld()).mul(pose.matrix(joint));
        PrefabInstance tree = rig.tree();
        if (tree != null && tree.host() != null) {
            tree.hostToWorld(hostMatrix, partialTicks, originX, originY, originZ).mul(dest, dest);
        }
        return true;
    }
}
