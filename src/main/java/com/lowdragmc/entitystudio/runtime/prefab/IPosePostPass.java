package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;

/**
 * <b>Something that edits the pose after the animation has produced it</b> — Unreal's
 * {@code FAnimNode_SkeletalControlBase}, which every bone controller derives from: the physics-bone
 * chains today, and inverse kinematics, look-at and foot placement when they arrive.
 *
 * <h2>Why a hook here rather than a component of its own</h2>
 *
 * <p>⚠️ {@link ESComponent#evaluateFrame()} runs components <b>concurrently with each other</b>. A
 * pose modifier that declared one would be racing the very component that computes the pose it is
 * about to edit — sometimes reading last frame's, sometimes half of this one's, and never the same
 * way twice. So a modifier is not an independent piece of frame work: it is something the pose source
 * runs, in order, inside its own evaluation. That is Unreal's arrangement too, where bone controllers
 * are nodes <i>in</i> the animation graph rather than actors that tick beside it.
 *
 * <h2>⚠️ Model space, and mutated in place</h2>
 *
 * <p>The pose handed over is fully composed: every joint's matrix already has its parents multiplied
 * in. So a modifier that moves a joint has to put back <b>every descendant of it</b> as well, which
 * is why the local pose comes along — it is the only place the untouched parent-relative transforms
 * still exist. {@code ModelPose}'s own note has said so since it was written: <i>"IK runs as a
 * post-pass on these matrices"</i>.
 *
 * <h2>⚠️ The worker thread</h2>
 *
 * <p>This is called from {@code evaluateFrame}, which may be on a worker. It may read the entity and
 * the world; it may write <b>nothing</b> outside its own component's tree. Anything that needs the
 * world — a trace for a foot, the position of a sphere bound to another rig — is measured in
 * {@code updateFrame}, on the render thread, and handed across in a field. Unreal splits in exactly
 * the same place, and calls the two halves {@code PreUpdate} and {@code Evaluate_AnyThread}.
 */
public interface IPosePostPass {

    /**
     * Edits {@code model} in place.
     *
     * @param deltaSeconds the frame this pose was produced for
     * @param skeleton     the rig the pose belongs to
     * @param model        model-space joint matrices, freshly composed from {@code local}
     * @param local        the parent-relative transforms {@code model} was built from, unmodified —
     *                     for re-deriving whatever hangs off a joint that was moved
     */
    void applyToPose(float deltaSeconds, Skeleton skeleton, ModelPose model, LocalPose local);

    /**
     * Lower runs first, so that a chain hanging off an arm sees the arm's inverse kinematics already
     * applied. Unreal orders by where the node sits in the graph; an order number is the same thing
     * without a graph to sit in.
     */
    default int posePassOrder() {
        return 0;
    }
}
