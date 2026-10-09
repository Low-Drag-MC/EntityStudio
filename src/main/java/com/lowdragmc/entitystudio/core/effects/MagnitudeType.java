package com.lowdragmc.entitystudio.core.effects;


/** Where a modifier's number comes from — Unreal's {@code EGameplayEffectMagnitudeCalculation} ({@code GameplayEffect.h:67}). */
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
