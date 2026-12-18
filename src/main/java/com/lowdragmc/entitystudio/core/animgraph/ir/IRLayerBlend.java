package com.lowdragmc.entitystudio.core.animgraph.ir;

/**
 * How one blueprint's implementation of a layer fades in and out when a call site switches to it or away from it —
 * Unreal's {@code FAnimGraphBlendOptions} ({@code AnimClassInterface.h:127–165}), set on the layer's graph.
 *
 * <p>A time below zero is unset, Unreal's −1: "whatever the other side says". When a call site switches, the old
 * implementation's blend-out and the new one's blend-in each become an inertialization request if set; both unset is
 * a hard cut. The profile is a blend profile of the skeleton, by name, {@code ""} for none.
 *
 * <p>Kept apart from the signature ({@link IRLayer#matches} ignores it): two blueprints with different fades still
 * implement the same layer.
 */
public record IRLayerBlend(float blendInTime, String blendInProfile, float blendOutTime, String blendOutProfile) {

    /** Nothing set: a hard cut on both sides, what every layer did before these settings existed. */
    public static final IRLayerBlend NONE = new IRLayerBlend(-1f, "", -1f, "");

    public IRLayerBlend {
        blendInTime = blendInTime < 0f || !Float.isFinite(blendInTime) ? -1f : blendInTime;
        blendOutTime = blendOutTime < 0f || !Float.isFinite(blendOutTime) ? -1f : blendOutTime;
        blendInProfile = blendInProfile == null ? "" : blendInProfile;
        blendOutProfile = blendOutProfile == null ? "" : blendOutProfile;
    }

    public boolean isNone() {
        return equals(NONE);
    }

    public boolean hasBlendIn() {
        return blendInTime >= 0f;
    }

    public boolean hasBlendOut() {
        return blendOutTime >= 0f;
    }

    public IRLayerBlend withBlendIn(float time, String profile) {
        return new IRLayerBlend(time, profile, blendOutTime, blendOutProfile);
    }

    public IRLayerBlend withBlendOut(float time, String profile) {
        return new IRLayerBlend(blendInTime, blendInProfile, time, profile);
    }
}
