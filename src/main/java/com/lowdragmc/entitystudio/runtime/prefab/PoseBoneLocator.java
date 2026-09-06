package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.notify.BoneLocator;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * Where a joint of a posed skeleton is <b>in the world</b> — what a notify that attaches a sound
 * or an effect to a bone asks ({@code MeshComp->GetSocketTransform}).
 *
 * <p>Two compositions, the same ones the renderer makes. In the tree: {@code rig.world ×
 * modelPose.matrix(joint)}, exactly {@link ESTransform#localToWorld()} for a driven bone. From the
 * tree to the world, when the tree rides an entity: the entity's position, its body orientation
 * ({@link IESEntity#esOrientation}), the half turn Minecraft's models need and the host scale —
 * the four operations {@code ESMountRenderer.drawMounts} pushes before it draws, in that order.
 * An editor preview's tree rides nothing, and its tree space is the scene's world.
 *
 * <p>Answers off the <b>last evaluated</b> pose. A notify fires after the update that crossed it,
 * so that pose is the one the frame is about to draw; asking mid-update would be asking a worker.
 */
public final class PoseBoneLocator implements BoneLocator {

    private final IPoseSource source;

    public PoseBoneLocator(IPoseSource source) {
        this.source = source;
    }

    @Override
    public boolean boneWorld(String bone, Matrix4f dest) {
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
        Entity host = tree == null ? null : tree.host();
        if (host != null) {
            hostToWorld(tree, host).mul(dest, dest);
        }
        return true;
    }

    /** The matrix the renderer draws a mount through: position, body orientation, the model's half turn, the host scale. */
    static Matrix4f hostToWorld(PrefabInstance tree, Entity host) {
        Matrix4f world = new Matrix4f().translation(
                (float) host.getX(), (float) host.getY(), (float) host.getZ());
        world.rotate(IESEntity.of(host).esOrientation(1f, new Quaternionf()));
        world.rotateY((float) Math.toRadians(PrefabInstance.MODEL_HALF_TURN));
        float scale = tree.hostScale();
        if (scale != 1f) {
            world.scale(scale);
        }
        return world;
    }
}
