package com.lowdragmc.entitystudio.core.ability;

/**
 * How much of a body's effect list reaches clients — Unreal's {@code EGameplayEffectReplicationMode}, Full by default.
 * Not replicated: both copies load it from the same prefab, and they must agree.
 */
public enum EffectReplicationMode {
    /** Every effect to every client — each re-derives the tags and modifiers it gives. */
    FULL,
    /** Every effect to the owner; the others are told only which tags the effects give. */
    MIXED,
    /** No effect to anyone; the others are told the tags. Not for a body a player owns: the owner is told nothing. */
    MINIMAL
}
