package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.animgraph.CopyablePose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import org.jetbrains.annotations.Nullable;

/**
 * A component that produces a posed skeleton: the single output of the animation side and the single input of
 * everything that consumes a pose (doc 17 §5).
 *
 * <p>The output is a {@link ModelPose}, not a tree of posed bone objects. Joint matrices are derived data recomputed
 * every frame, not authored structure, so they never enter the object tree (doc 17 §3'.5, §4). Skinned renderers build
 * their palette from this, and the rig's bone objects read their world matrix out of it
 * ({@link ESTransform#bindToJoint}).
 *
 * <p>Consumers find one by walking up to the nearest ancestor carrying such a component
 * ({@link ESObject#findPoseSource()}), so a two-skeleton prefab (a mount and its rider) needs no extra concept: each
 * subtree resolves to its own pose.
 */
public interface IPoseSource extends CopyablePose {

    /** The skeleton the pose is expressed in; null until the assets resolve. */
    @Nullable
    @Override
    Skeleton poseSkeleton();

    /** Model-space joint matrices for the last evaluated frame; null until the assets resolve. */
    @Nullable
    @Override
    ModelPose modelPose();

    /**
     * The object the pose's matrices are relative to: the rig, whose world matrix a driven bone composes off. Null when
     * this source is not in a tree, so nothing can be driven by it.
     *
     * <p>Declared here because {@link ESTransform#localToWorld()} needs it. That method used to reach the rig by
     * testing {@code jointSource instanceof ESComponent}, and when the test failed the bone silently fell back to its
     * reference pose, which looks like an animation not playing. No default on purpose: an implementation that forgot
     * to answer would fail the same silent way.
     */
    @Nullable
    ESObject poseRoot();

    /**
     * Bumped every time {@link #modelPose()} is re-evaluated. Anything caching a matrix derived from the pose compares
     * this rather than recomputing, or silently serving last frame's matrix.
     */
    int poseVersion();
}
