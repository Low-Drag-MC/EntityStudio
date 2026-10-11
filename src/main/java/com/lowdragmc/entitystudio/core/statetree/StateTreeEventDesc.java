package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which events a transition or a state waits for</b> — Unreal's {@code FCompactEventDesc} ({@code StateTreeTypes.h:607-650},
 * matching {@code StateTreeTypes.cpp:249-263}): a tag the event's tag must match (equal or under it) and a payload class the
 * payload must be an instance of; either may be absent, not both.
 *
 * @param tag          the tag, or {@link GameplayTag#NONE} for any
 * @param payloadClass the payload's class, or null for any
 */
public record StateTreeEventDesc(GameplayTag tag, @Nullable Class<?> payloadClass) {

    public static final StateTreeEventDesc NONE = new StateTreeEventDesc(GameplayTag.NONE, null);

    public StateTreeEventDesc {
        tag = tag == null ? GameplayTag.NONE : tag;
    }

    public boolean isValid() {
        return tag.isValid() || payloadClass != null;
    }

    /** Unreal's {@code DoesEventMatchDesc}. */
    public boolean matches(@Nullable StateTreeEvent event) {
        if (event == null) {
            return false;
        }
        if (tag.isValid() && (!event.tag().isValid() || !event.tag().matches(tag))) {
            return false;
        }
        return payloadClass == null || payloadClass.isInstance(event.payload());
    }

    /**
     * Unreal's {@code IsSubsetOfAnotherDesc} ({@code StateTreeTypes.h:629-646}): a target state's required event against the
     * transition's — two set tags must match both ways; of two payload classes, this one must be the other's or under it.
     */
    public boolean isSubsetOf(StateTreeEventDesc other) {
        if (tag.isValid() && other.tag.isValid() && !(tag.matches(other.tag) && other.tag.matches(tag))) {
            return false;
        }
        return payloadClass == null || other.payloadClass == null || other.payloadClass.isAssignableFrom(payloadClass);
    }
}
