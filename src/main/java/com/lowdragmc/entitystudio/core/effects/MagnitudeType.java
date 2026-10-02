package com.lowdragmc.entitystudio.core.effects;

import com.mojang.serialization.Codec;

/**
 * <b>Where a modifier's number comes from</b> — Unreal's
 * {@code EGameplayEffectMagnitudeCalculation} ({@code GameplayEffect.h:67}).
 *
 * <p>Four, and the reason there are four rather than one is that a designer wants to say four
 * different kinds of thing: a flat number that scales with level, a number read off somebody's
 * stats, a number the caller worked out, and a number only code can compute.
 */
public enum MagnitudeType {

    /**
     * A constant, optionally scaled by a curve against the spec's level — Unreal's
     * {@code FScalableFloat}. The ordinary case, and the only one an author needs for "this takes 3".
     */
    SCALABLE_FLOAT,
    /**
     * Read off an attribute of the source or the target: {@code coefficient × (preAdd + attribute) +
     * postAdd}. "Heals for half the caster's spell power" is this.
     */
    ATTRIBUTE_BASED,
    /**
     * Computed by registered code — Unreal's {@code CustomCalculationClass} (its "MMC"). For the
     * numbers no table can express: distance falloff, a combo counter, the weather.
     */
    CUSTOM,
    /**
     * Filled in by whoever built the spec, under a tag — Unreal's {@code SetByCaller}. The one that
     * makes a single {@code Damage} effect serve every attack in the game.
     */
    SET_BY_CALLER;

    public static final Codec<MagnitudeType> CODEC = Codec.STRING.xmap(MagnitudeType::byName, MagnitudeType::name);

    /** Unknown reads as {@link #SCALABLE_FLOAT}: a constant is the least surprising degradation. */
    public static MagnitudeType byName(String name) {
        if (name != null) {
            for (MagnitudeType type : values()) {
                if (type.name().equalsIgnoreCase(name)) {
                    return type;
                }
            }
        }
        return SCALABLE_FLOAT;
    }
}
