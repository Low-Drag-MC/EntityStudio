package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * The settings of a Layered Blend Per Bone besides its layers and its curve blend option — Unreal's
 * {@code FAnimNode_LayeredBoneBlend} ({@code AnimNode_LayeredBoneBlend.h:80–125}) under Unreal's names.
 *
 * <p>Two defaults differ from Unreal's, so that a graph saved before these existed plays as it did: Unreal starts
 * {@code bBlendRootMotionBasedOnRootBone} ticked and {@code bUpdateBasePoseFirst} unticked (design doc 92 §3.10).
 */
public final class LayeredBlendSettings {

    /** Unreal's {@code bMeshSpaceRotationBlend}: layers turn bones to where they point in the model, not by angle. */
    @Configurable(
            name = "es.layered_blend.mesh_space_rotation_blend",
            tips = "es.layered_blend.mesh_space_rotation_blend.tips")
    public boolean meshSpaceRotationBlend = false;

    /** Unreal's {@code bRootSpaceRotationBlend}, read only with the above ({@code EditCondition} there). */
    @Configurable(
            name = "es.layered_blend.root_space_rotation_blend",
            tips = "es.layered_blend.root_space_rotation_blend.tips")
    public boolean rootSpaceRotationBlend = false;

    /** Unreal's {@code bMeshSpaceScaleBlend}. */
    @Configurable(
            name = "es.layered_blend.mesh_space_scale_blend",
            tips = "es.layered_blend.mesh_space_scale_blend.tips")
    public boolean meshSpaceScaleBlend = false;

    /** Unreal's {@code bBlendRootMotionBasedOnRootBone}; ticked there. */
    @Configurable(
            name = "es.layered_blend.blend_root_motion_based_on_root_bone",
            tips = "es.layered_blend.blend_root_motion_based_on_root_bone.tips")
    public boolean blendRootMotionBasedOnRootBone = false;

    /** Unreal's {@code bUpdateBasePoseFirst}; unticked there. */
    @Configurable(
            name = "es.layered_blend.update_base_pose_first",
            tips = "es.layered_blend.update_base_pose_first.tips")
    public boolean updateBasePoseFirst = true;

    /**
     * Unreal's {@code LODThreshold}, the same tier the skeletal controls' is: past it the layers are not updated and
     * the node passes its base pose through.
     */
    @Configurable(name = "es.skeletal_control.lod_threshold", tips = "es.layered_blend.lod_threshold.tips")
    @ConfigNumber(
            range = {-1, 8},
            wheel = 1)
    public int lodThreshold = -1;

    /** Whether every setting is at the value that reproduces the node from before they existed. */
    public boolean isDefault() {
        return !meshSpaceRotationBlend
                && !rootSpaceRotationBlend
                && !meshSpaceScaleBlend
                && !blendRootMotionBasedOnRootBone
                && updateBasePoseFirst
                && lodThreshold < 0;
    }
}
