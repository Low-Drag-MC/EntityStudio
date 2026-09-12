package com.lowdragmc.entitystudio.core.clip;

/**
 * A clip's additive settings — Unreal's four fields on {@code UAnimSequence}
 * ({@code AnimSequence.h:284-298}: {@code AdditiveAnimType}, {@code RefPoseType},
 * {@code RefFrameIndex}, {@code RefPoseSeq}). Design doc 30 §3.2.
 *
 * <p>⚠️ The delta is <b>not baked into the asset</b>: like Unreal, an additive clip stores ordinary
 * absolute poses and the delta is produced when the clip is sampled ({@link AdditiveSampler}). The
 * imported clip is a cache an author may overwrite by re-exporting the model, and additive-ness is a
 * fact about the clip asset, not about the import — the same reason a per-bone table lives on a copy
 * of the rig rather than on the imported one (doc 24 §4.15).
 *
 * @param type        what the poses mean; {@link AdditiveType#NONE} for an ordinary clip
 * @param basePose    what the deltas are measured from
 * @param baseClipRef the base clip's asset reference, for the two modes that need one; empty otherwise
 * @param baseFrame   the base frame, for the two modes that read one; clamped when sampled
 */
public record AdditiveSettings(AdditiveType type, AdditiveBasePose basePose, String baseClipRef, int baseFrame) {

    /** An ordinary, non-additive clip. */
    public static final AdditiveSettings NONE =
            new AdditiveSettings(AdditiveType.NONE, AdditiveBasePose.REF_POSE, "", 0);

    public AdditiveSettings {
        if (type == null || basePose == null) {
            throw new IllegalArgumentException("additive settings need a type and a base pose");
        }
        baseClipRef = baseClipRef == null ? "" : baseClipRef;
        if (baseFrame < 0) {
            throw new IllegalArgumentException("additive base frame must not be negative: " + baseFrame);
        }
    }

    /** A local-space additive against the rig's bind pose — the common case. */
    public static AdditiveSettings againstRefPose() {
        return new AdditiveSettings(AdditiveType.LOCAL_SPACE, AdditiveBasePose.REF_POSE, "", 0);
    }

    /** A mesh-space rotation additive against the rig's bind pose — what an Aim Offset sample is. */
    public static AdditiveSettings rotationOffsetAgainstRefPose() {
        return new AdditiveSettings(AdditiveType.ROTATION_OFFSET_MESH_SPACE, AdditiveBasePose.REF_POSE, "", 0);
    }

    public boolean isAdditive() {
        return type.isAdditive();
    }

    /**
     * Whether this names a base clip it cannot do without. A mode that needs one and has none falls
     * back to the bind pose with a diagnostic rather than refusing to play — see
     * {@link AdditiveSampler#of}.
     */
    public boolean missingBaseClip() {
        return isAdditive() && basePose.needsBaseClip() && baseClipRef.isEmpty();
    }
}
