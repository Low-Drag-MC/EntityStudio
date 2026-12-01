package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import org.jetbrains.annotations.Nullable;

/**
 * One line of an effect: which attribute, how, by how much — Unreal's {@code FGameplayModifierInfo}.
 *
 * <p>{@code magnitude} is the multiplier for the multiply operators, not the fraction: a +50% buff is {@code 1.5}.
 * See {@link ModOp#bias()} for why, and for the {@code 50% + 50% = ×2.0} rule that follows from it.
 *
 * @param attribute   which attribute it moves; empty means the line does nothing
 * @param op          how it combines with everything else on that attribute
 * @param magnitude   how much, in one of {@link MagnitudeType}'s four forms
 * @param sourceTags  the modifier only counts if the applier had all of these as the effect was made — Unreal's
 *                    {@code SourceTags}: "this armour only helps against fire" stays a property of the armour
 * @param targetTags  the modifier only counts while whoever has the effect has all of these — Unreal's
 *                    {@code TargetTags}; a lasting effect's row follows them as they move
 *                    ({@code ActiveEffects.requalify}), a periodic one's is asked at each execution
 */
public record EffectModifier(
        AttributeRef attribute,
        ModOp op,
        EffectMagnitude magnitude,
        GameplayTagContainer sourceTags,
        GameplayTagContainer targetTags) {

    public EffectModifier {
        attribute = attribute == null ? AttributeRef.EMPTY : attribute;
        op = op == null ? ModOp.ADD_BASE : op;
        magnitude = magnitude == null ? EffectMagnitude.ZERO : magnitude;
        sourceTags = sourceTags == null ? GameplayTagContainer.EMPTY : sourceTags;
        targetTags = targetTags == null ? GameplayTagContainer.EMPTY : targetTags;
    }

    /** The commonest line: a constant, no filters. */
    public static EffectModifier of(String attributeId, ModOp op, float magnitude) {
        return new EffectModifier(
                AttributeRef.of(attributeId),
                op,
                EffectMagnitude.constant(magnitude),
                GameplayTagContainer.EMPTY,
                GameplayTagContainer.EMPTY);
    }

    public static EffectModifier of(String attributeId, ModOp op, EffectMagnitude magnitude) {
        return new EffectModifier(
                AttributeRef.of(attributeId), op, magnitude, GameplayTagContainer.EMPTY, GameplayTagContainer.EMPTY);
    }

    /** A half-filled row in an editor — skipped rather than treated as an error. */
    public boolean isEmpty() {
        return attribute.isEmpty();
    }

    /** Whether the filters let this line count, given who applied it and who has it. */
    public boolean qualifies(@Nullable GameplayTagContainer source, @Nullable GameplayTagContainer target) {
        if (!sourceTags.isEmpty() && (source == null || !source.hasAll(sourceTags))) {
            return false;
        }
        return targetTags.isEmpty() || (target != null && target.hasAll(targetTags));
    }
}
