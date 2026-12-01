package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * One parameter something reads — a number passed by its tag — as it declares it: what the number is, and what it is
 * worth when nobody passed one (es-builtin-res sheet). A calculation written in Java declares its own
 * ({@link Executions.Execution#parameters}); what an effect reads is gathered from it and from the effect's own
 * magnitudes, so an attack window can list what the effect it applies needs.
 *
 * @param tag              the tag the number is passed under
 * @param descriptionKey   a lang key saying what the number is, or null to read the tag's own description
 * @param whenMissingKey   a lang key saying what it stands in for when nobody passes it — a fallback, so leaving it
 *                         unset is fine — or null when it reads as 0, so whoever applies the effect has to pass it
 * @param whenMissingValue the number it stands in for, NaN for none: said in place of {@code whenMissingKey}'s text, so
 *                         the text cannot go out of step with the number
 */
public record EffectParameter(
        GameplayTag tag, @Nullable String descriptionKey, @Nullable String whenMissingKey, float whenMissingValue) {

    public EffectParameter {
        tag = tag == null ? GameplayTag.NONE : tag;
    }

    public EffectParameter(GameplayTag tag, @Nullable String descriptionKey, @Nullable String whenMissingKey) {
        this(tag, descriptionKey, whenMissingKey, Float.NaN);
    }

    /** One read as 0 when missing, described by its tag. */
    public static EffectParameter of(GameplayTag tag) {
        return new EffectParameter(tag, null, null);
    }

    /** One that stands in {@code value} when nobody passes it. */
    public static EffectParameter fallingBackTo(GameplayTag tag, float value) {
        return new EffectParameter(tag, null, "es.parameter.missing.value", value);
    }

    /** Whether nobody passing it is fine — it has something to stand in for it. */
    public boolean fallsBack() {
        return whenMissingKey != null;
    }

    /** What it is worth when nobody passes it, said: its fallback, or that it reads as 0. */
    public Component whenMissing() {
        if (!fallsBack()) {
            return Component.translatable("es.parameter.missing.zero_quiet");
        }
        if (Float.isNaN(whenMissingValue)) {
            return Component.translatable(whenMissingKey);
        }
        String value = whenMissingValue == (int) whenMissingValue
                ? Integer.toString((int) whenMissingValue)
                : Float.toString(whenMissingValue);
        return Component.translatable(whenMissingKey, value);
    }
}
