package com.lowdragmc.entitystudio.core.effects;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * <b>A change to somebody's attributes, as an authored thing</b> — Unreal's {@code UGameplayEffect}.
 *
 * <p>This is the noun the whole gameplay layer is built out of. Damage is an effect. A poison is an
 * effect. A cooldown is an effect (one that grants a tag and nothing else). The cost of an ability
 * is an effect. Unreal's own best decision here is that last one: rather than three separate
 * mechanisms for "spend mana", "go on cooldown" and "take damage", there is one, and an ability's
 * cost and cooldown are just two more effects it applies to itself.
 *
 * <p>⚠️⚠️ <b>Immutable, and shared.</b> One {@code EffectDef} is the asset; applying it produces a
 * separate runtime thing. Unreal spells the distinction {@code FGameplayEffectSpec} (an application
 * being prepared, with its level and captured numbers) versus {@code FActiveGameplayEffect} (one
 * that is currently on somebody). M1 has neither, because an instant effect is over before either
 * would exist — they arrive with durations in M2.
 *
 * <h2>What an effect will have and does not yet</h2>
 *
 * <p>Unreal's is component-based as of 5.3 — its own header says the monolithic version is
 * deprecated ({@code GameplayEffect.h:40-44}) — with eleven shipped components covering granted
 * tags, application requirements, immunity, chance, removal of other effects, and granting
 * abilities. Plus stacking, periods, and the four magnitude forms. Doc 33 §4.3 has the full table;
 * doc 33 §6.1b puts all of it in M2. This record is the spine those hang off, and is deliberately
 * the smallest thing that makes the sixty-minute loop work: an id, a duration, and some lines.
 *
 * @param id        how an asset, a notify or a script node names it
 * @param duration  ⚠️ only {@link EffectDuration#INSTANT} is honoured today; see {@link EffectApplication}
 * @param modifiers the lines, applied in order
 */
public record EffectDef(String id, EffectDuration duration, List<EffectModifier> modifiers) {

    public static final Codec<EffectDef> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(EffectDef::id),
            EffectDuration.CODEC.optionalFieldOf("duration", EffectDuration.INSTANT).forGetter(EffectDef::duration),
            EffectModifier.CODEC.listOf().optionalFieldOf("modifiers", List.of()).forGetter(EffectDef::modifiers)
    ).apply(instance, EffectDef::new));

    public EffectDef {
        id = id == null ? "" : id.toLowerCase(Locale.ROOT);
        duration = duration == null ? EffectDuration.INSTANT : duration;
        // ⚠️ Empty lines are dropped rather than kept: an editor leaves a blank row behind whenever
        // an author adds one and changes their mind, and a blank row that survived into the runtime
        // would be a modifier on the attribute called "".
        List<EffectModifier> kept = new ArrayList<>();
        if (modifiers != null) {
            for (EffectModifier modifier : modifiers) {
                if (modifier != null && !modifier.isEmpty()) {
                    kept.add(modifier);
                }
            }
        }
        modifiers = List.copyOf(kept);
    }

    public static EffectDef instant(String id, EffectModifier... modifiers) {
        List<EffectModifier> list = new ArrayList<>(modifiers.length);
        Collections.addAll(list, modifiers);
        return new EffectDef(id, EffectDuration.INSTANT, list);
    }
}
