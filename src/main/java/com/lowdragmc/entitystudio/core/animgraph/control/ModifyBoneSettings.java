package com.lowdragmc.entitystudio.core.animgraph.control;

import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * What a Modify Bone node is told besides the bone and the three pins — Unreal's
 * {@code FAnimNode_ModifyBone}'s {@code Translation} / {@code Rotation} / {@code Scale} categories
 * ({@code AnimNode_ModifyBone.h:51-73}): each channel has its own mode and its own space.
 *
 * <p>⚠️ Unreal's header calls the scale "only worldspace"; the code has a {@code ScaleSpace}
 * defaulting to component space like the others, and that is what is copied.
 */
public final class ModifyBoneSettings {

    @Configurable(name = "es.modify_bone.translation_mode", tips = "es.modify_bone.translation_mode.tips")
    public BoneModificationMode translationMode = BoneModificationMode.Ignore;

    @Configurable(name = "es.modify_bone.translation_space", tips = "es.modify_bone.translation_space.tips")
    public BoneControlSpace translationSpace = BoneControlSpace.ComponentSpace;

    @Configurable(name = "es.modify_bone.rotation_mode", tips = "es.modify_bone.rotation_mode.tips")
    public BoneModificationMode rotationMode = BoneModificationMode.Ignore;

    @Configurable(name = "es.modify_bone.rotation_space", tips = "es.modify_bone.rotation_space.tips")
    public BoneControlSpace rotationSpace = BoneControlSpace.ComponentSpace;

    @Configurable(name = "es.modify_bone.scale_mode", tips = "es.modify_bone.scale_mode.tips")
    public BoneModificationMode scaleMode = BoneModificationMode.Ignore;

    @Configurable(name = "es.modify_bone.scale_space", tips = "es.modify_bone.scale_space.tips")
    public BoneControlSpace scaleSpace = BoneControlSpace.ComponentSpace;
}
