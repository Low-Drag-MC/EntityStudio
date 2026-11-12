package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a FABRIK node is told besides its two bones and its effector pin — Unreal's
 * {@code FAnimNode_Fabrik} ({@code AnimNode_Fabrik.h}), under Unreal's names.
 *
 * <p>The chain itself is on the node body (root bone and tip bone), as Two Bone IK's limb is.
 */
public final class FabrikSettings {

    // ---- End effector ----

    /** Unreal's {@code EffectorTransformSpace}: the frame the effector pin is in. */
    @Configurable(name = "es.fabrik.effector_transform_space", tips = "es.fabrik.effector_transform_space.tips")
    public BoneControlSpace effectorTransformSpace = BoneControlSpace.ComponentSpace;

    /** Unreal's {@code EffectorTarget}: the bone the effector is relative to, for the two bone spaces. */
    @Configurable(name = "es.fabrik.effector_target", tips = "es.fabrik.effector_target.tips")
    public BoneName effectorTarget = BoneName.EMPTY;

    /** Unreal's {@code EffectorRotationSource}: where the tip bone's rotation comes from. */
    @Configurable(name = "es.fabrik.effector_rotation_source", tips = "es.fabrik.effector_rotation_source.tips")
    public BoneRotationSource effectorRotationSource = BoneRotationSource.KeepLocalSpaceRotation;

    // ---- Solver ----

    /**
     * Unreal's {@code Precision}: how near the goal counts as solved, in blocks.
     *
     * <p>⚠️ Must be above zero — Unreal refuses to evaluate the node otherwise, because the loop's
     * exit condition is a comparison against it and zero never passes.
     */
    @Configurable(name = "es.fabrik.precision", tips = "es.fabrik.precision.tips")
    @ConfigNumber(
            range = {0.0001, 1},
            wheel = 0.001)
    public float precision = 0.01f;

    /** Unreal's {@code MaxIterations}: the ceiling on the solve's cost, per frame, per chain. */
    @Configurable(name = "es.fabrik.max_iterations", tips = "es.fabrik.max_iterations.tips")
    @ConfigNumber(range = {1, 100})
    public int maxIterations = 10;
}
