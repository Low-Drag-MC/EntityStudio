package com.lowdragmc.entitystudio.core.skeleton;

import org.joml.Matrix4f;

/**
 * Model-space joint transforms, computed from a {@link LocalPose} by a single forward pass over the topologically
 * ordered skeleton. Skeletal controls (IK and the rest) each compose one and write back into the local pose (doc 36).
 * Skin palettes are built per mesh from its bone objects' world matrices and its inverse binds ({@code SkinPalette}).
 */
public final class ModelPose {
    private final Matrix4f[] matrices;

    public ModelPose(int size) {
        matrices = new Matrix4f[size];
        for (int i = 0; i < size; i++) {
            matrices[i] = new Matrix4f();
        }
    }

    public int size() {
        return matrices.length;
    }

    /** Model-space matrix of the given joint. Mutable — IK passes rewrite these in place. */
    public Matrix4f matrix(int joint) {
        return matrices[joint];
    }

    public void computeFrom(Skeleton skeleton, LocalPose pose) {
        int n = matrices.length;
        if (skeleton.jointCount() != n || pose.size() != n) {
            throw new IllegalArgumentException(
                    "size mismatch: skeleton=" + skeleton.jointCount() + " pose=" + pose.size() + " modelPose=" + n);
        }
        for (int i = 0; i < n; i++) {
            Matrix4f m = matrices[i].translationRotateScale(
                    pose.tx(i),
                    pose.ty(i),
                    pose.tz(i),
                    pose.rx(i),
                    pose.ry(i),
                    pose.rz(i),
                    pose.rw(i),
                    pose.sx(i),
                    pose.sy(i),
                    pose.sz(i));
            int parent = skeleton.joint(i).parent();
            if (parent >= 0) {
                matrices[parent].mulAffine(m, m);
            }
        }
    }
}
