package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * <b>One line of an effect</b>: which attribute, how, by how much — Unreal's
 * {@code FGameplayModifierInfo} ({@code GameplayEffect.h:565}).
 *
 * <p>⚠️ {@code magnitude} is the <b>multiplier</b> for the multiply operators, not the fraction: a
 * +50% buff is {@code 1.5}. See {@link ModOp#bias()} for why, and for the {@code 50% + 50% = ×2.0}
 * rule that follows from it.
 *
 * <p>What is not here yet, and what its absence means today: Unreal's magnitude is one of four
 * things ({@code FGameplayEffectModifierMagnitude}) — a constant scaled by a curve against level, a
 * value read off another attribute, a custom calculation, or a number the caller passes in by name.
 * This is the first of those with the curve left out. The other three arrive with M2 (doc 33
 * §6.1b); until then an effect's numbers are fixed at authoring time, which is enough for "this
 * attack takes 3 health" and not enough for "this attack takes as much as my attack power".
 *
 * <p>Also not here: the source and target tag filters that decide whether a modifier
 * <i>qualifies</i>. {@link com.lowdragmc.entitystudio.core.attributes.Aggregator.Mod#qualifies()} is
 * the hook they will hang on.
 *
 * @param attribute which attribute it moves; empty means the line does nothing
 * @param op        how it combines with everything else on that attribute
 * @param magnitude how much
 */
public record EffectModifier(AttributeRef attribute, ModOp op, float magnitude) {

    public static final Codec<EffectModifier> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            AttributeRef.CODEC.optionalFieldOf("attribute", AttributeRef.EMPTY).forGetter(EffectModifier::attribute),
            ModOp.CODEC.optionalFieldOf("op", ModOp.ADD_BASE).forGetter(EffectModifier::op),
            Codec.FLOAT.optionalFieldOf("magnitude", 0f).forGetter(EffectModifier::magnitude)
    ).apply(instance, EffectModifier::new));

    public EffectModifier {
        attribute = attribute == null ? AttributeRef.EMPTY : attribute;
        op = op == null ? ModOp.ADD_BASE : op;
    }

    public static EffectModifier of(String attributeId, ModOp op, float magnitude) {
        return new EffectModifier(AttributeRef.of(attributeId), op, magnitude);
    }

    /** A half-filled row in an editor — skipped rather than treated as an error. */
    public boolean isEmpty() {
        return attribute.isEmpty();
    }
}
