package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * How an ability starts without anybody calling it — Unreal's {@code FAbilityTriggerData} (doc 33 §27). The ability
 * declares what it answers to, and the system starts it when that happens.
 *
 * @param tag    the tag this ability answers to
 * @param source what kind of happening — see {@link Source}
 */
public record AbilityTrigger(GameplayTag tag, Source source) {

    /** Unreal's {@code EGameplayAbilityTriggerSource}, the same three. */
    public enum Source {
        /**
         * An event was sent to this body with the tag — Unreal's {@code GameplayEvent}. The
         * activation receives the event's payload.
         */
        GAMEPLAY_EVENT,
        /** The body gained the tag. ⚠️ Not cancelled when the tag goes away — unlike {@link #OWNED_TAG_PRESENT}. */
        OWNED_TAG_ADDED,
        /** The body has the tag, and the ability is cancelled when it stops having it. */
        OWNED_TAG_PRESENT
    }

    public AbilityTrigger {
        if (tag == null) {
            tag = GameplayTag.NONE;
        }
        if (source == null) {
            source = Source.GAMEPLAY_EVENT;
        }
    }

    /** The ordinary one: an ability that answers an event. */
    public static AbilityTrigger onEvent(String tag) {
        return new AbilityTrigger(GameplayTag.of(tag), Source.GAMEPLAY_EVENT);
    }

    public static AbilityTrigger onTagAdded(String tag) {
        return new AbilityTrigger(GameplayTag.of(tag), Source.OWNED_TAG_ADDED);
    }

    public static AbilityTrigger whileTagPresent(String tag) {
        return new AbilityTrigger(GameplayTag.of(tag), Source.OWNED_TAG_PRESENT);
    }

    /** Whether this trigger names anything at all — an unset row in an editor list does not. */
    public boolean isSet() {
        return !tag.isNone();
    }
}
