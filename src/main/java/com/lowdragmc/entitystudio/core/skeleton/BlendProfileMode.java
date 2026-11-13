package com.lowdragmc.entitystudio.core.skeleton;

/**
 * What a {@link BlendProfile}'s per-bone number means — Unreal's {@code EBlendProfileMode}, all three values, with its
 * wording kept because the three are easy to confuse and differ only in interpretation:
 *
 * <ul>
 *   <li>{@link #BLEND_MASK} — <i>"Used for blend masks. Per bone alpha"</i>. The number is the weight; what a Layered
 *       Blend Per Bone layer reads.</li>
 *   <li>{@link #TIME_FACTOR} — <i>"The bone's transition time is a factor based on the transition time. For example
 *       0.5 means it takes half the time of the transition."</i> A bone at 0 arrives instantly.</li>
 *   <li>{@link #WEIGHT_FACTOR} — <i>"The bone's transition weight is multiplied by this factor."</i></li>
 * </ul>
 *
 * <p>The default matters as much as the mode. A profile is a sparse list of bones; every bone it does not mention
 * takes {@link #defaultScale()}, which in Unreal ({@code UBlendProfile::GetDefaultBlendScale}) is
 * {@code IsBlendMask() ? 0.0f : 1.0f}. The asymmetry is why one type can serve both jobs: a mask names what to
 * include, so an unmentioned bone contributes nothing (0); a transition profile names what to make differ, so an
 * unmentioned bone follows the transition as with no profile at all (1). Backwards, a blend mask silently blends the
 * whole skeleton, or a transition profile silently freezes every bone the author did not list. Neither throws.
 */
public enum BlendProfileMode {

    /** Per-bone alpha, 0..1. Unmentioned bones are excluded. */
    BLEND_MASK(0f, "es.blendprofile.mode.blend_mask"),
    /** Per-bone share of the transition's duration. Unmentioned bones use the whole of it. */
    TIME_FACTOR(1f, "es.blendprofile.mode.time_factor"),
    /** Per-bone multiplier on the transition's weight. Unmentioned bones are unscaled. */
    WEIGHT_FACTOR(1f, "es.blendprofile.mode.weight_factor");

    private final float defaultScale;
    private final String translationKey;

    BlendProfileMode(float defaultScale, String translationKey) {
        this.defaultScale = defaultScale;
        this.translationKey = translationKey;
    }

    /** What a bone the profile does not mention is worth. See the class comment. */
    public float defaultScale() {
        return defaultScale;
    }

    public String translationKey() {
        return translationKey;
    }

    /** Whether this profile describes weights directly rather than modifying a transition. */
    public boolean isMask() {
        return this == BLEND_MASK;
    }

    /**
     * Parses a stored name, falling back rather than throwing.
     *
     * <p>An asset written by a newer build can name a mode this one does not have, and a per-bone table nobody can
     * interpret should be neutral: {@link #BLEND_MASK}, whose default of 0 means "this profile does nothing" rather
     * than "something arbitrary to every bone".
     */
    public static BlendProfileMode parse(String name, BlendProfileMode fallback) {
        for (BlendProfileMode mode : values()) {
            if (mode.name().equalsIgnoreCase(name)) {
                return mode;
            }
        }
        return fallback;
    }
}
