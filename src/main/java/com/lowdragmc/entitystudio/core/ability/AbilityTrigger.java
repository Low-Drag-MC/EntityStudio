package com.lowdragmc.entitystudio.core.ability;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;

/**
 * <b>How an ability starts without anybody calling it</b> — Unreal's {@code FAbilityTriggerData}
 * (doc 33 §27).
 *
 * <p>An ability is normally activated by name: something reaches the ability system and asks. A
 * trigger is the other direction — the ability declares what it answers to, and the system starts
 * it when that happens. That is what makes an ability an <i>asset a designer can add to a body</i>
 * rather than a thing the character's script has to know about: a parry that answers
 * {@code event.blocked} is installed by granting it, and the script that blocks does not have to be
 * edited to know a parry exists.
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
        /**
         * The body gained the tag. ⚠️ <b>Not cancelled when the tag goes away again</b>, which is
         * the whole difference from {@link #OWNED_TAG_PRESENT}: "when I am set on fire, scream" is
         * a thing that happens once and finishes on its own.
         */
        OWNED_TAG_ADDED,
        /**
         * The body has the tag, and the ability is <b>cancelled when it stops having it</b>. For an
         * ability that is a state rather than an act: while stunned, play the stunned loop.
         */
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
