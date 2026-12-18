package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

/**
 * One cue an effect plays — Unreal's {@code FGameplayEffectCue}: the cue tags, and how the effect's level maps onto
 * the {@code 0..1} a cue is handed as its magnitude.
 *
 * <p>An effect names what it looks like by tag, never by asset: a poison says {@code GameplayCue.Poison} and whatever
 * notify answers that tag — or its nearest parent — plays it. The effect does not care whether that is a burst of
 * particles, a looping trail, or nothing at all on a server.
 *
 * @param tags               the cue tags, each handled on its own
 * @param magnitudeAttribute the attribute whose change this application made is the cue's raw magnitude — "how much
 *                           damage did it do", for a hit cue that scales with the hit; empty for none
 * @param minLevel           the level that maps to {@code 0}
 * @param maxLevel           the level that maps to {@code 1}; a range of nothing maps every level to {@code 1}
 * @param atHit              whether the cue is told where the effect landed, when it landed by a hit: the hit's point
 *                           and the surface's normal there, as the cue's location — so a spark plays where the blade
 *                           met the body rather than on the body. Off, a cue plays at the hit only when the hit blocked
 *                           (a shield), as before the switch existed
 * @implNote {@code atHit} is ours. Unreal's cue parameters from an effect carry no location
 *     ({@code UAbilitySystemGlobals::InitGameplayCueParameters_GESpec} copies the context alone), and its placement plays
 *     at the context's hit only when that hit was blocking ({@code FGameplayCueNotify_PlacementInfo::FindSpawnTransform});
 *     a project that wants every hit's point overrides {@code InitGameplayCueParameters}. A melee sweep's hits do not
 *     block, so without this there was no way to put a hit's FX where the hit was.
 */
public record EffectCue(
        GameplayTagContainer tags, AttributeRef magnitudeAttribute, float minLevel, float maxLevel, boolean atHit) {

    public EffectCue {
        tags = tags == null ? GameplayTagContainer.EMPTY : tags;
        magnitudeAttribute = magnitudeAttribute == null ? AttributeRef.EMPTY : magnitudeAttribute;
    }

    /** Played on the body, as every cue was before {@link #atHit} existed. */
    public EffectCue(GameplayTagContainer tags, AttributeRef magnitudeAttribute, float minLevel, float maxLevel) {
        this(tags, magnitudeAttribute, minLevel, maxLevel, false);
    }

    /** Just the tags, every level the same. */
    public static EffectCue of(GameplayTagContainer tags) {
        return new EffectCue(tags, AttributeRef.EMPTY, 0f, 0f, false);
    }

    /** Just the tags, played where the effect's hit landed — see {@link #atHit}. */
    public static EffectCue atHit(GameplayTagContainer tags) {
        return new EffectCue(tags, AttributeRef.EMPTY, 0f, 0f, true);
    }

    /** A half-filled row in an editor — dropped rather than played as nothing. */
    public boolean isEmpty() {
        return tags.isEmpty();
    }

    /** Unreal's {@code NormalizeLevel}. */
    public float normalizeLevel(float level) {
        float range = maxLevel - minLevel;
        if (range <= 1.e-4f) {
            return 1f;
        }
        return Math.clamp((level - minLevel) / range, 0f, 1f);
    }
}
