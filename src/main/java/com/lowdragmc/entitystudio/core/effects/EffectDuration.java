package com.lowdragmc.entitystudio.core.effects;

/**
 * How long an effect lasts — Unreal's {@code EGameplayEffectDurationType}. {@link #INSTANT} changes the base value
 * and then does not exist; the other two hold modifiers on the current value until they end — so damage is instant,
 * or it would be undone when it expired.
 */
public enum EffectDuration {

    /**
     * Applied once to the base value and gone — damage, healing, a resource spent. With its own arithmetic (see
     * {@link EffectApplication#applyToBase}), and the only duration a meta attribute may be modified by (Unreal's
     * {@code GameplayPrediction.h}: "Meta attributes only work on instant effects").
     */
    INSTANT,
    /** Holds its modifiers for a computed length of time, then removes them. */
    HAS_DURATION,
    /** Holds them until something takes it off — a stance, a piece of equipment, a curse. */
    INFINITE;

    /** Unknown reads as {@link #INSTANT}: a one-off change is the least surprising degradation. */
    public static EffectDuration byName(String name) {
        if (name != null) {
            for (EffectDuration duration : values()) {
                if (duration.name().equalsIgnoreCase(name)) {
                    return duration;
                }
            }
        }
        return INSTANT;
    }

    /** Whether this duration holds modifiers on the current value rather than moving the base. */
    public boolean lasts() {
        return this != INSTANT;
    }
}
