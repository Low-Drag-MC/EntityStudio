package com.lowdragmc.entitystudio.core.skeleton;

import com.lowdragmc.entitystudio.core.util.AffineInverse;
import com.lowdragmc.entitystudio.core.util.Rotations;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One skeleton's pose taken onto another by joint name: what a follower and a Copy Pose node share. */
public final class PoseCopy {

    private PoseCopy() {}

    /** For each joint of {@code to}, the joint of {@code from} with its name, or -1. */
    public static int[] byName(Skeleton to, Skeleton from) {
        int[] map = new int[to.jointCount()];
        for (int i = 0; i < map.length; i++) {
            map[i] = from.indexOf(to.joint(i).name());
        }
        return map;
    }

    /**
     * For each joint of {@code to} at or under {@code rootBone} (all when blank or not found), the joint of
     * {@code from} with its name, or -1.
     */
    public static int[] byName(Skeleton to, Skeleton from, String rootBone) {
        int[] map = byName(to, from);
        int split = rootBone.isEmpty() ? -1 : to.indexOf(rootBone);
        if (split < 0) {
            return map;
        }
        for (int i = 0; i < map.length; i++) {
            if (!isAtOrUnder(to, i, split)) {
                map[i] = -1;
            }
        }
        return map;
    }

    private static boolean isAtOrUnder(Skeleton skeleton, int joint, int ancestor) {
        for (int at = joint; at >= 0; at = skeleton.joint(at).parent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** {@code from}'s matrices into {@code into}, made or remade to its size; for reading a pose another thread writes. */
    public static ModelPose snapshot(ModelPose from, @Nullable ModelPose into) {
        ModelPose dest = into != null && into.size() == from.size() ? into : new ModelPose(from.size());
        for (int i = 0; i < from.size(); i++) {
            dest.matrix(i).set(from.matrix(i));
        }
        return dest;
    }

    /** What {@link #setLocal} works in, so it allocates nothing. */
    public static final class Scratch {
        final Matrix4f matrix = new Matrix4f();
        final Vector3f vector = new Vector3f();
        final Quaternionf rotation = new Quaternionf();
    }

    /**
     * Writes into {@code dest} the transform that puts {@code joint} at {@code model} under a parent at {@code parent}
     * — null for a joint with none, whose local is its model matrix.
     */
    public static void setLocal(
            LocalPose dest, int joint, @Nullable Matrix4fc parent, Matrix4fc model, Scratch scratch) {
        Matrix4f local = parent == null
                ? scratch.matrix.set(model)
                : AffineInverse.of(parent, scratch.matrix).mul(model);
        local.getTranslation(scratch.vector);
        dest.setTranslation(joint, scratch.vector.x, scratch.vector.y, scratch.vector.z);
        Rotations.of(local, scratch.rotation).normalize();
        dest.setRotation(joint, scratch.rotation.x, scratch.rotation.y, scratch.rotation.z, scratch.rotation.w);
        local.getScale(scratch.vector);
        dest.setScale(joint, scratch.vector.x, scratch.vector.y, scratch.vector.z);
    }

    /** {@code dest} = {@code parent} (null for none) × the joint's local transform in {@code pose}. */
    public static Matrix4f compose(LocalPose pose, int joint, @Nullable Matrix4fc parent, Matrix4f dest) {
        dest.translationRotateScale(
                pose.tx(joint),
                pose.ty(joint),
                pose.tz(joint),
                pose.rx(joint),
                pose.ry(joint),
                pose.rz(joint),
                pose.rw(joint),
                pose.sx(joint),
                pose.sy(joint),
                pose.sz(joint));
        return parent == null ? dest : parent.mulAffine(dest, dest);
    }
}
