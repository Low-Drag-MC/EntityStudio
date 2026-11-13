package com.lowdragmc.entitystudio.runtime.input;

/**
 * How a trigger contributes to the action it is on — Unreal's {@code ETriggerType}.
 *
 * <p>Three kinds and one combination rule ({@link TriggerGroup}) let "hold for half a second while crouching, unless
 * the menu is open" be three independent objects rather than one hand-written condition.
 */
public enum TriggerKind {

    /** Any explicit trigger being met is enough. The default. */
    EXPLICIT,

    /** All implicit triggers must be met. A qualifier: "…while crouching". */
    IMPLICIT,

    /** Being met forbids the action, whatever anything else says. */
    BLOCKER
}
