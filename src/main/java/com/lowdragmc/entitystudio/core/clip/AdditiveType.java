package com.lowdragmc.entitystudio.core.clip;

/**
 * What a clip's poses mean — Unreal's {@code EAdditiveAnimationType} ({@code AnimEnums.h:30-46},
 * stored on {@code UAnimSequence::AdditiveAnimType}). Design doc 30 §2.2.
 */
public enum AdditiveType {
    /** An ordinary clip: its poses are the pose. */
    NONE,
    /**
     * The clip's poses are <b>joint-local deltas</b> from its base pose, applied by
     * {@link com.lowdragmc.entitystudio.core.skeleton.LocalPose#accumulateAdditive}. Unreal's
     * {@code AAT_LocalSpaceBase} — the ordinary additive, for a recoil or a lean.
     */
    LOCAL_SPACE,
    /**
     * The clip's poses are <b>mesh-space rotation</b> deltas: "turn the spine 30° right in the
     * character's own frame", which is not the same as 30° around the spine's parent. Unreal's
     * {@code AAT_RotationOffsetMeshSpace} — what an Aim Offset's samples are, and the reason
     * {@code LocalPose.toMeshRotation} exists.
     */
    ROTATION_OFFSET_MESH_SPACE;

    public boolean isAdditive() {
        return this != NONE;
    }

    public boolean isMeshSpaceRotation() {
        return this == ROTATION_OFFSET_MESH_SPACE;
    }
}
