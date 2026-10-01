package com.lowdragmc.entitystudio.runtime.cue;

import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectCue;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/**
 * <b>What a cue is told</b> — Unreal's {@code FGameplayCueParameters} ({@code GameplayEffectTypes.h:839-952}), the part
 * of it a notify here reads.
 *
 * @param normalizedMagnitude the effect's level put through the cue's range ({@link EffectCue#normalizeLevel}) —
 *                            {@code 0..1}, how big to play it
 * @param rawMagnitude        what the effect did to the cue's magnitude attribute, or {@code 0}
 * @param context             where the effect came from — who, what, where it landed; a notify plays at the hit when
 *                            there is one
 * @param location            where to play it, when somebody said — {@link Vec3#ZERO} for "at the target"
 * @param normal              which way the surface there faces
 * @param effectLevel         the effect's level
 * @param abilityLevel        the level of the ability that applied it
 * @param matchedTag          the tag the notify that plays it answers — the cue's own, or the nearest parent with one
 * @param originalTag         the cue's own tag
 */
public record GameplayCueParameters(float normalizedMagnitude, float rawMagnitude, EffectContext context,
                                    Vec3 location, Vec3 normal, int effectLevel, int abilityLevel,
                                    GameplayTag matchedTag, GameplayTag originalTag) {

    public GameplayCueParameters {
        context = context == null ? EffectContext.NONE : context;
        location = location == null ? Vec3.ZERO : location;
        normal = normal == null ? Vec3.ZERO : normal;
        matchedTag = matchedTag == null ? GameplayTag.NONE : matchedTag;
        originalTag = originalTag == null ? GameplayTag.NONE : originalTag;
    }

    /**
     * For one cue of an effect — Unreal's {@code InvokeGameplayCueEvent(Spec, Event)}
     * ({@code AbilitySystemComponent.cpp:1462-1488}): the raw magnitude off what the effect did to the cue's
     * attribute, the normalized one off its level.
     */
    public static GameplayCueParameters of(EffectCue cue, int level, EffectContext context,
                                           Map<String, Float> modified) {
        Float raw = cue.magnitudeAttribute().isEmpty() ? null : modified.get(cue.magnitudeAttribute().id());
        EffectContext from = context == null ? EffectContext.NONE : context;
        return new GameplayCueParameters(cue.normalizeLevel(level), raw == null ? 0f : raw, from, Vec3.ZERO,
                Vec3.ZERO, level, from.abilityLevel(), GameplayTag.NONE, GameplayTag.NONE);
    }

    /** The same, as handed to the notify that answers {@code matched} for the cue {@code original}. */
    public GameplayCueParameters tagged(GameplayTag matched, GameplayTag original) {
        return new GameplayCueParameters(normalizedMagnitude, rawMagnitude, context, location, normal, effectLevel,
                abilityLevel, matched, original);
    }
}
