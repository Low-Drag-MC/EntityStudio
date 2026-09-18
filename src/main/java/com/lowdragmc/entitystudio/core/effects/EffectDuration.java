package com.lowdragmc.entitystudio.core.effects;

import com.mojang.serialization.Codec;

/**
 * <b>How long an effect lasts</b> — Unreal's {@code EGameplayEffectDurationType}
 * ({@code GameplayEffect.h:686-694}).
 *
 * <p>⚠️ The three are not three lengths of the same thing. {@link #INSTANT} changes the
 * <b>base</b> value and then does not exist; the other two add <b>modifiers</b> to the current value
 * and hold them until they end. That is why damage is instant and a buff is not: damage that was a
 * modifier would be undone when it expired.
 */
public enum EffectDuration {

    /**
     * Applied once to the base value and gone — damage, healing, a resource spent.
     *
     * <p>⚠️ Instant application uses a different arithmetic from the aggregation every other effect
     * goes through: see {@link EffectApplication#applyToBase}. It is also the only duration a meta
     * attribute may be modified by ({@code GameplayPrediction.h:228-234}).
     */
    INSTANT,
    /** Holds its modifiers for a computed length of time, then removes them. */
    HAS_DURATION,
    /** Holds them until something takes it off — a stance, a piece of equipment, a curse. */
    INFINITE;

    public static final Codec<EffectDuration> CODEC = Codec.STRING.xmap(EffectDuration::byName, EffectDuration::name);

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
