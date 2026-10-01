package com.lowdragmc.entitystudio.core.effects;

/**
 * <b>What happened to a cue</b> — Unreal's {@code EGameplayCueEvent} ({@code GameplayEffectTypes.h:964-982}). A cue is
 * the cosmetic half of an effect: the sound, the particles, the trail. Several can arrive at once — an effect going on
 * is {@link #ON_ACTIVE} and then {@link #WHILE_ACTIVE}.
 */
public enum GameplayCueEvent {

    /** It went on, and this copy saw it go on — not a body that came into view with it already on. */
    ON_ACTIVE,

    /** It is on — whether it just went on or this copy has only now found out (a player who walked into view). */
    WHILE_ACTIVE,

    /** It happened once: an instant effect, or one tick of a periodic one. */
    EXECUTED,

    /** It came off. */
    REMOVED;

    /** Unknown reads as {@link #EXECUTED}, the one-off: nothing is left running by a name nobody knows. */
    public static GameplayCueEvent byName(String name) {
        if (name != null) {
            for (GameplayCueEvent event : values()) {
                if (event.name().equalsIgnoreCase(name)) {
                    return event;
                }
            }
        }
        return EXECUTED;
    }
}
