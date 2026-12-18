package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * One request to blend out a discontinuity — Unreal's {@code FInertializationRequest}, the parts a layer switch fills
 * in: a duration and, optionally, a blend profile that gives each bone a duration of its own.
 *
 * <p>The profile travels resolved (one number per joint of the requester's skeleton, {@code AnimGraphBinding}'s
 * {@code profileWeights}), which is safe because a request only ever reaches a node of the same graph, or of a graph it
 * is linked into, and linking requires the same joints in the same order.
 */
public final class InertializationRequest {

    private static final float SMALL_NUMBER = 1e-8f;

    private final float duration;

    @Nullable
    private final float[] profile;

    private final BlendProfileMode profileMode;

    public InertializationRequest(float duration, @Nullable float[] profile, @Nullable BlendProfileMode profileMode) {
        this.duration = duration;
        this.profile = profile;
        this.profileMode = profileMode == null ? BlendProfileMode.TIME_FACTOR : profileMode;
    }

    public float duration() {
        return duration;
    }

    public boolean hasProfile() {
        return profile != null;
    }

    /**
     * Fills one duration per joint: Unreal's {@code UBlendProfile::FillSkeletonBoneDurationsArray}
     * ({@code BlendProfile.cpp:336–412}). A time factor multiplies, a weight factor divides (a factor of about 0 leaves
     * the bone at the whole duration); a mask, which is not a timing table, leaves every bone at the whole duration.
     */
    public static void fillDurations(float duration, @Nullable float[] profile, BlendProfileMode mode, float[] out) {
        Arrays.fill(out, duration);
        if (profile == null) {
            return;
        }
        int n = Math.min(out.length, profile.length);
        switch (mode) {
            case TIME_FACTOR -> {
                for (int i = 0; i < n; i++) {
                    out[i] = duration * profile[i];
                }
            }
            case WEIGHT_FACTOR -> {
                for (int i = 0; i < n; i++) {
                    if (profile[i] > SMALL_NUMBER) {
                        out[i] = duration / profile[i];
                    }
                }
            }
            case BLEND_MASK -> {}
        }
    }

    /** This request's per-joint durations at {@code duration} (which may differ from its own, see the callers). */
    public void fillDurations(float duration, float[] out) {
        fillDurations(duration, profile, profileMode, out);
    }

    /** Unreal's {@code AddUnique}: the same duration and the same profile is one request, however often it came. */
    public boolean sameAs(InertializationRequest other) {
        return other != null
                && Float.compare(duration, other.duration) == 0
                && profile == other.profile
                && profileMode == other.profileMode;
    }
}
