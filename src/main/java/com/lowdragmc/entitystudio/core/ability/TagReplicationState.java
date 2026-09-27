package com.lowdragmc.entitystudio.core.ability;

/**
 * <b>Who is told about a tag the authority holds, and how much</b> — Unreal 5.8's
 * {@code EGameplayTagReplicationState} ({@code GameplayEffectTypes.h:1045-1057}), declared per use of a tag; a tag
 * held under several takes the highest.
 *
 * <p>A client's own adds carry no state: what it holds of its own is local whatever it asked for, as in Unreal,
 * where the state only matters to the server's serializer.
 */
public enum TagReplicationState {
    /** Nobody — the tag is this copy's, or every copy re-derives it (a tag an effect grants, under Full). */
    NONE,
    /** Whether it is held, to everyone but the owner — a tag an effect grants, under Mixed and Minimal. */
    SIMULATED_TAG_ONLY,
    /** Whether it is held, to everyone. */
    TAG_ONLY,
    /** Whether it is held to everyone, and how many times to the owner — an ability's activation-owned tags. */
    COUNT_TO_OWNER,
    /** How many times it is held, to everyone — a replicated tag. */
    TAG_AND_COUNT_TO_ALL
}
