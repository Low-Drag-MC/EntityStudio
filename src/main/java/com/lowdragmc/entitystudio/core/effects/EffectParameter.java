package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * One parameter something reads — a Set By Caller number, by its tag — as it declares it: what the number is, and what
 * it is worth when nobody passed one (doc 71). A calculation written in Java declares its own
 * ({@link Executions.Execution#parameters}); what an effect reads is gathered from it and from the effect's own
 * magnitudes, so an attack window can list what the effect it applies needs.
 *
 * @param tag             the tag the number is passed under
 * @param descriptionKey  a lang key saying what the number is, or null to read the tag's own description
 * @param whenMissingKey  a lang key saying what it stands in for when nobody passes it — a fallback, so leaving it unset
 *                        is fine — or null when it reads as 0, so whoever applies the effect has to pass it
 */
public record EffectParameter(GameplayTag tag, @Nullable String descriptionKey, @Nullable String whenMissingKey) {

    public EffectParameter {
        tag = tag == null ? GameplayTag.NONE : tag;
    }

    /** One read as 0 when missing, described by its tag. */
    public static EffectParameter of(GameplayTag tag) {
        return new EffectParameter(tag, null, null);
    }
}
