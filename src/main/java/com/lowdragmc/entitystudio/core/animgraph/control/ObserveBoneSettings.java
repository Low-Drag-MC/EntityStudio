package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What an Observe Bone node is told besides the bone — Unreal's {@code FAnimNode_ObserveBone}'s
 * {@code SkeletalControl} category ({@code AnimNode_ObserveBone.h:26-32}), under Unreal's names.
 */
public final class ObserveBoneSettings {

    /** Unreal's {@code DisplaySpace}: which frame the readout is in. */
    @Configurable(name = "es.observe_bone.display_space", tips = "es.observe_bone.display_space.tips")
    public BoneControlSpace displaySpace = BoneControlSpace.ComponentSpace;

    /** Unreal's {@code bRelativeToRefPose}: the difference from the bind pose rather than the value. */
    @Configurable(name = "es.observe_bone.relative_to_ref_pose", tips = "es.observe_bone.relative_to_ref_pose.tips")
    public boolean relativeToRefPose = false;
}
