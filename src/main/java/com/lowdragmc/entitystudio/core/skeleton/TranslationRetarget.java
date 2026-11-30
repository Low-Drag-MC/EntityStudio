package com.lowdragmc.entitystudio.core.skeleton;

/**
 * Per-bone translation retargeting mode when an animation authored on one {@link Skeleton} is evaluated on another
 * (Unreal's {@code EBoneTranslationRetargetingMode}, doc 23 §1.2).
 *
 * <p>Stored per joint on the target {@link Skeleton} (default {@link #ANIMATION}).
 */
public enum TranslationRetarget {
    /** Use the animation track's translation directly (rotated into the target parent's frame if needed). */
    ANIMATION,
    /** Discard the animation track's translation and keep the target skeleton's bind-pose translation. */
    SKELETON,
    /** Scale the animation translation by the ratio of target-to-source bind-pose bone lengths. */
    ANIMATION_SCALED,
    /** Apply the animation translation as a delta relative to the source bind pose onto the target bind pose. */
    ANIMATION_RELATIVE;

    public static TranslationRetarget parse(String raw, TranslationRetarget fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            return valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
