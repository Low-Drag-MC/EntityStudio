package com.lowdragmc.entitystudio.runtime.input;

/**
 * How a trigger contributes to the action it is on — Unreal's {@code ETriggerType}
 * ({@code InputTriggers.h:69}).
 *
 * <p>Three kinds and one combination rule ({@link TriggerGroup}) is what lets "hold for half a
 * second <i>while</i> crouching, <i>unless</i> the menu is open" be three independent objects rather
 * than one condition somebody has to write out.
 */
public enum TriggerKind {

    /** <b>Any</b> explicit trigger being met is enough. The default, and the common case. */
    EXPLICIT,

    /** <b>All</b> implicit triggers must be met. A qualifier: "…while crouching". */
    IMPLICIT,

    /** Being met <b>forbids</b> the action, whatever anything else says. A veto. */
    BLOCKER
}
