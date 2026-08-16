package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;

/**
 * A component that produces a posed skeleton — the single output of the animation side and the
 * single input of everything that consumes a pose (design doc 17 §5).
 *
 * <p><b>The output is a {@link ModelPose}, not a tree of posed bone objects.</b> Joint matrices are
 * derived data recomputed every frame; they are not part of the authored structure, so they never
 * enter the object tree (doc 17 §3'.5, §4). Skinned renderers build their palette from this, and
 * the rig's bone objects read their world matrix out of it ({@link ESObject#bindToJoint}).
 *
 * <p>Consumers find one by walking up from themselves to the nearest ancestor carrying such a
 * component ({@link ESObject#findPoseSource()}). That is what makes a two-skeleton prefab (a mount
 * and its rider) work with no extra concept: each subtree resolves to its own pose.
 */
public interface IPoseSource {

    /** The skeleton the pose is expressed in; null until the assets resolve. */
    @Nullable
    Skeleton poseSkeleton();

    /** Model-space joint matrices for the last evaluated frame; null until the assets resolve. */
    @Nullable
    ModelPose modelPose();

    /**
     * Bumped every time {@link #modelPose()} is re-evaluated.
     *
     * <p>Anything caching a matrix derived from the pose compares this instead of recomputing —
     * and, more importantly, instead of silently serving last frame's matrix.
     */
    int poseVersion();
}
