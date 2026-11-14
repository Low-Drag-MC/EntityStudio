package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.AffineInverse;
import org.joml.Matrix4f;

/**
 * The two conversions every space-taking node needs — Unreal's
 * {@code FAnimationRuntime::ConvertCSTransformToBoneSpace} / {@code ConvertBoneSpaceTransformToCS},
 * on our matrices.
 *
 * <p>Column-major throughout: Unreal's {@code SetToRelativeTransform(Parent)} is
 * {@code parent⁻¹ × this} here, and its {@code *= ComponentTransform} is
 * {@code rigToWorld × this}.
 *
 * <p>Both take a scratch matrix so that the affine inverse has somewhere to go without allocating;
 * the caller's per-instance state owns one.
 */
public final class BoneSpaces {

    private BoneSpaces() {}

    /**
     * Rewrites {@code inOut}, a component-space matrix of {@code joint}, into {@code space}.
     *
     * @param rigToWorld the rig's matrix into the level, read only for {@link BoneControlSpace#WorldSpace}
     * @param model      the pose the bone's parent (and the bone itself) is read from
     */
    public static void toBoneSpace(
            Matrix4f rigToWorld,
            Skeleton skeleton,
            ModelPose model,
            Matrix4f inOut,
            int joint,
            BoneControlSpace space,
            Matrix4f scratch) {
        switch (space) {
            case WorldSpace -> rigToWorld.mulAffine(inOut, inOut);
            case ComponentSpace -> {}
            case ParentBoneSpace -> {
                int parent = skeleton.joint(joint).parent();
                if (parent >= 0) {
                    AffineInverse.of(model.matrix(parent), scratch).mulAffine(inOut, inOut);
                }
            }
            case BoneSpace -> AffineInverse.of(model.matrix(joint), scratch).mulAffine(inOut, inOut);
        }
    }

    /** The inverse of {@link #toBoneSpace}: a matrix given in {@code space} becomes component space. */
    public static void toComponentSpace(
            Matrix4f rigToWorld,
            Skeleton skeleton,
            ModelPose model,
            Matrix4f inOut,
            int joint,
            BoneControlSpace space,
            Matrix4f scratch) {
        switch (space) {
            case WorldSpace -> AffineInverse.of(rigToWorld, scratch).mulAffine(inOut, inOut);
            case ComponentSpace -> {}
            case ParentBoneSpace -> {
                int parent = skeleton.joint(joint).parent();
                if (parent >= 0) {
                    model.matrix(parent).mulAffine(inOut, inOut);
                }
            }
            case BoneSpace -> model.matrix(joint).mulAffine(inOut, inOut);
        }
    }
}
