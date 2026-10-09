package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Something sent to a running tree</b> — Unreal's {@code FStateTreeEvent} ({@code StateTreeEvents.h:48-95}): a gameplay tag,
 * a payload (any object — its class is its "struct", matched with {@code isInstance} as Unreal's {@code IsChildOf}), and where
 * it came from (for the debugger only).
 *
 * <p>Events are compared by <i>identity</i> in the queue, as Unreal's shared events are ({@code StateTreeEvents.h:154-157}): two
 * events with the same tag and payload are two events.
 *
 * @param tag     the tag, or {@link GameplayTag#NONE}
 * @param payload the payload, or null
 * @param origin  who sent it, for the debugger; blank for nobody in particular
 */
public record StateTreeEvent(GameplayTag tag, @Nullable Object payload, String origin) {

    public StateTreeEvent {
        tag = tag == null ? GameplayTag.NONE : tag;
        origin = origin == null ? "" : origin;
    }

    public StateTreeEvent(GameplayTag tag) {
        this(tag, null, "");
    }

    public boolean hasTag() {
        return tag.isValid() && !tag.isNone();
    }

    /** Unreal's identity-compared {@code FStateTreeSharedEvent}: one object per sent event, the record inside. */
    public static final class Shared {
        private final StateTreeEvent event;
        /** Unreal's {@code bIsPendingForNextTransitionProcessing}. */
        boolean pendingForNext;

        public Shared(StateTreeEvent event) {
            this.event = event;
        }

        public StateTreeEvent get() {
            return event;
        }

        /** A copy — another identity — as Unreal makes when a captured event is already in use. */
        public Shared copy() {
            return new Shared(event);
        }

        @Override
        public String toString() {
            return "Shared[" + event + "]";
        }
    }
}
