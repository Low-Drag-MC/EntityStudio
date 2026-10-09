package com.lowdragmc.entitystudio.core.statetree;

import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * <b>The events waiting for a tree's next transitions</b> — Unreal's {@code FStateTreeEventQueue}
 * ({@code StateTreeEvents.h:175-261}, {@code StateTreeEvents.cpp}).
 *
 * <p>Ported with its array semantics, since they change what a transition sees first (doc 52 research,
 * {@code ue-transitions-events-scheduling.md} B.2): sending appends; at most {@link #MAX_ACTIVE_EVENTS}, the newest dropped;
 * an event with neither tag nor payload refused; {@link #consumeEvent} removes by identity with a <i>swap</i> (the last event
 * takes its place); {@link #forEachEvent} removing in place keeps the order; clearing for a transition phase swap-removes
 * every event not marked pending for the next one.
 */
public final class StateTreeEventQueue {

    /** {@code StateTreeEvents.h:181}. */
    public static final int MAX_ACTIVE_EVENTS = 64;

    private final List<StateTreeEvent.Shared> events = new ArrayList<>();
    private boolean newEventsPendingForNext;

    /** What {@link #forEachEvent}'s visitor says to do with the event it saw. */
    public enum Visit {
        CONTINUE,
        BREAK,
        CONSUME
    }

    /** Unreal's {@code SendEvent} ({@code StateTreeEvents.cpp:37-58}); false when refused. {@code owner} is for the message. */
    public boolean sendEvent(@Nullable Object owner, GameplayTag tag, @Nullable Object payload, String origin,
                             StateTreeLog log) {
        // GetNameSafe / FGameplayTag::ToString print None for nothing
        String ownerName = owner == null ? "None" : owner.toString();
        if ((tag == null || !tag.isValid()) && payload == null) {
            log.error("SendEvent: An event with an invalid tag and payload has been sent to '" + ownerName
                    + "'. This is not allowed.");
            return false;
        }
        if (events.size() >= MAX_ACTIVE_EVENTS) {
            log.error("SendEvent: Too many events send on '" + ownerName + "'. Dropping event "
                    + (tag == null || !tag.isValid() ? "None" : tag.toString()));
            return false;
        }
        StateTreeEvent.Shared shared = new StateTreeEvent.Shared(new StateTreeEvent(tag, payload, origin));
        if (newEventsPendingForNext) {
            shared.pendingForNext = true;
        }
        events.add(shared);
        return true;
    }

    /** Unreal's {@code ConsumeEvent} ({@code StateTreeEvents.cpp:60-67}): removes every entry that is this event — with a swap. */
    public boolean consumeEvent(StateTreeEvent.Shared event) {
        boolean removed = false;
        int i = 0;
        while (i < events.size()) {
            if (events.get(i) == event) {
                removeAtSwap(i);
                removed = true;
            } else {
                i++;
            }
        }
        return removed;
    }

    /** Unreal's {@code ForEachEvent}: in order; {@link Visit#CONSUME} removes the event keeping the order. */
    public void forEachEvent(Function<StateTreeEvent.Shared, Visit> visitor) {
        int i = 0;
        while (i < events.size()) {
            Visit visit = visitor.apply(events.get(i));
            if (visit == Visit.BREAK) {
                return;
            }
            if (visit == Visit.CONSUME) {
                events.remove(i);
            } else {
                i++;
            }
        }
    }

    /**
     * Unreal's {@code ClearEventsForCurrentTransitionProcessingPhase} ({@code StateTreeEvents.cpp:69-81}): swap-removes every
     * event not pending for the next phase; the kept ones lose the mark and go at the end of the next.
     */
    public void clearEventsForCurrentTransitionProcessingPhase() {
        int i = 0;
        while (i < events.size()) {
            if (!events.get(i).pendingForNext) {
                removeAtSwap(i);
            } else {
                i++;
            }
        }
        for (StateTreeEvent.Shared event : events) {
            event.pendingForNext = false;
        }
    }

    /** Unreal's {@code FEventsPendingForNextTransitionProcessingScope}: events sent while set outlive one clear. */
    public void setNewEventsPendingForNext(boolean pending) {
        this.newEventsPendingForNext = pending;
    }

    public boolean hasEvents() {
        return !events.isEmpty();
    }

    /** Unreal's {@code HasEventToProcess(tag)}: any queued event whose tag matches it, hierarchically. */
    public boolean hasEventWithTag(GameplayTag tag) {
        for (StateTreeEvent.Shared event : events) {
            if (event.get().tag().matches(tag)) {
                return true;
            }
        }
        return false;
    }

    /** The queued events, in order — a view to read, not to change. */
    public List<StateTreeEvent.Shared> events() {
        return events;
    }

    public void reset() {
        events.clear();
    }

    /** Unreal's {@code TArray::RemoveAtSwap}: the last element fills the hole. */
    private void removeAtSwap(int index) {
        int last = events.size() - 1;
        if (index != last) {
            events.set(index, events.get(last));
        }
        events.remove(last);
    }
}
