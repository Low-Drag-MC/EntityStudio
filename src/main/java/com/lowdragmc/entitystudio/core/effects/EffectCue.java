package com.lowdragmc.entitystudio.core.effects;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;

/**
 * <b>One cue an effect plays</b> — Unreal's {@code FGameplayEffectCue} ({@code GameplayEffect.h:600-649}): the cue tags,
 * and how the effect's level maps onto the {@code 0..1} a cue is handed as its magnitude.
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
 */
public record EffectCue(GameplayTagContainer tags, AttributeRef magnitudeAttribute, float minLevel, float maxLevel) {

    public EffectCue {
        tags = tags == null ? GameplayTagContainer.EMPTY : tags;
        magnitudeAttribute = magnitudeAttribute == null ? AttributeRef.EMPTY : magnitudeAttribute;
    }

    /** Just the tags, every level the same. */
    public static EffectCue of(GameplayTagContainer tags) {
        return new EffectCue(tags, AttributeRef.EMPTY, 0f, 0f);
    }

    /** A half-filled row in an editor — dropped rather than played as nothing. */
    public boolean isEmpty() {
        return tags.isEmpty();
    }

    /** Unreal's {@code NormalizeLevel} ({@code GameplayEffect.h:639-648}). */
    public float normalizeLevel(float level) {
        float range = maxLevel - minLevel;
        if (range <= 1.e-4f) {
            return 1f;
        }
        return Math.clamp((level - minLevel) / range, 0f, 1f);
    }
}
