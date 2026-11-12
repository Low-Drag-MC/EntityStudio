package com.lowdragmc.entitystudio.core.tags;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ObjIntConsumer;
import org.jetbrains.annotations.Nullable;

/**
 * Tags with reference counts — Unreal's {@code FGameplayTagCountContainer} ({@code GameplayEffectTypes.h:1096}), the
 * thing an ability system component holds. Counts per explicit tag, and derives a second count per tag including
 * everything under it ({@code state} is held twice when {@code state.slowed} and {@code state.stunned} are held once
 * each), which the hierarchical {@link #hasTag} reads.
 *
 * <p>Listeners come in Unreal's two flavours ({@code EGameplayTagEventType}, {@code GameplayEffectTypes.h:1031-1043}).
 * A change to {@code state.stunned} notifies listeners on {@code state.stunned} and on {@code state}, as Unreal's
 * {@code GatherTagChangeDelegates} does ({@code GameplayEffectTypes.cpp:847-902}).
 *
 * <p>⚠️ Listeners run after every count of one change is updated, so they see a consistent state. A listener may
 * remove itself while called — the list is copied before dispatch.
 *
 * <p>Not thread-safe: written on its owning component's clock.
 */
public final class GameplayTagCountContainer {

    /** When a listener wants to hear. */
    public enum EventType {
        /** The count went from 0 to something or from something to 0. */
        NEW_OR_REMOVED,
        /** Every change of the count. */
        ANY_COUNT_CHANGE
    }

    /**
     * What a listener is told: which tag, its count now and before — both hierarchical. Unreal's delegate carries only
     * the new count; the old one lets whoever combines two of these containers tell a zero crossing from a change.
     */
    @FunctionalInterface
    public interface Listener {
        void onTagCountChanged(GameplayTag tag, int newCount, int oldCount);
    }

    /** A registration, for removal. */
    public record Registration(GameplayTag tag, EventType type, Listener listener) {}

    private final Object2IntOpenHashMap<GameplayTag> explicit = new Object2IntOpenHashMap<>();
    /** Every tag with a non-zero count once children are included. */
    private final Object2IntOpenHashMap<GameplayTag> hierarchical = new Object2IntOpenHashMap<>();
    /** Only tags something listens on have an entry; most never do. */
    private final Map<GameplayTag, List<Registration>> listeners = new HashMap<>();

    private final List<Registration> anyTagListeners = new ArrayList<>(0);
    /** The explicit tags as a container, kept in step so {@link #explicitTags} does not rebuild. */
    private final GameplayTagContainer explicitView = new GameplayTagContainer();

    /** One event gathered by a change, dispatched once the counts are consistent. */
    private record Pending(GameplayTag tag, int newCount, int oldCount) {
        boolean significant() {
            return (oldCount == 0) != (newCount == 0);
        }
    }

    public GameplayTagCountContainer() {
        explicit.defaultReturnValue(0);
        hierarchical.defaultReturnValue(0);
    }

    // ---- writing ----

    /**
     * Adds {@code delta} to a tag's count (negative to remove). A count is never driven below zero;
     * removing what was never added is a no-op rather than a debt.
     *
     * @return whether the tag's own count crossed zero — Unreal's {@code UpdateTagCount} return
     */
    public boolean updateCount(@Nullable GameplayTag tag, int delta) {
        if (tag == null || tag.isNone() || delta == 0) {
            return false;
        }
        int old = explicit.getInt(tag);
        int next = Math.max(0, old + delta);
        if (next == old) {
            return false;
        }
        applyExplicit(tag, old, next);
        return (old == 0) != (next == 0);
    }

    /** Sets a tag's own count outright; see {@link #updateCount}. */
    public boolean setCount(@Nullable GameplayTag tag, int count) {
        if (tag == null || tag.isNone()) {
            return false;
        }
        int old = explicit.getInt(tag);
        int next = Math.max(0, count);
        if (next == old) {
            return false;
        }
        applyExplicit(tag, old, next);
        return (old == 0) != (next == 0);
    }

    /** {@link #updateCount} of every tag in a container, by the same delta. */
    public void updateCounts(GameplayTagContainer tags, int delta) {
        for (GameplayTag tag : tags.explicit()) {
            updateCount(tag, delta);
        }
    }

    /** Drops every count. Listeners on tags that were held are told they are gone. */
    public void clear() {
        if (explicit.isEmpty()) {
            return;
        }
        List<GameplayTag> held = new ArrayList<>(explicit.keySet());
        for (GameplayTag tag : held) {
            setCount(tag, 0);
        }
    }

    private void applyExplicit(GameplayTag tag, int old, int next) {
        int delta = next - old;
        if (next == 0) {
            explicit.removeInt(tag);
            explicitView.remove(tag);
        } else {
            explicit.put(tag, next);
            if (old == 0) {
                explicitView.add(tag);
            }
        }
        // The tag and every ancestor move by the same delta. Gather first, dispatch after, so a
        // listener sees the whole change.
        List<Pending> pending = null;
        for (GameplayTag each = tag; each != null; each = each.parent()) {
            int was = hierarchical.getInt(each);
            int now = Math.max(0, was + delta);
            if (now == 0) {
                hierarchical.removeInt(each);
            } else {
                hierarchical.put(each, now);
            }
            if (!anyTagListeners.isEmpty() || (!listeners.isEmpty() && listeners.containsKey(each))) {
                if (pending == null) {
                    pending = new ArrayList<>(4);
                }
                pending.add(new Pending(each, now, was));
            }
        }
        if (pending != null) {
            dispatch(pending);
        }
    }

    private void dispatch(List<Pending> pending) {
        for (Pending event : pending) {
            boolean significant = event.significant();
            List<Registration> on = listeners.get(event.tag);
            if (on != null) {
                for (Registration registration : on.toArray(new Registration[0])) {
                    if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {
                        registration.listener.onTagCountChanged(event.tag, event.newCount, event.oldCount);
                    }
                }
            }
            if (!anyTagListeners.isEmpty()) {
                for (Registration registration : anyTagListeners.toArray(new Registration[0])) {
                    if (registration.type == EventType.ANY_COUNT_CHANGE || significant) {
                        registration.listener.onTagCountChanged(event.tag, event.newCount, event.oldCount);
                    }
                }
            }
        }
    }

    // ---- reading ----

    /** The count of {@code tag} and everything under it. */
    public int count(@Nullable GameplayTag tag) {
        return tag == null ? 0 : hierarchical.getInt(tag);
    }

    /** The count of {@code tag} itself, children not included. */
    public int explicitCount(@Nullable GameplayTag tag) {
        return tag == null ? 0 : explicit.getInt(tag);
    }

    /** Hierarchical: {@code tag} or anything under it is held. */
    public boolean hasTag(@Nullable GameplayTag tag) {
        return tag != null && hierarchical.getInt(tag) > 0;
    }

    public boolean hasTagExact(@Nullable GameplayTag tag) {
        return tag != null && explicit.getInt(tag) > 0;
    }

    /** Hierarchical; false for an empty argument (see {@link GameplayTagContainer#hasAny}). */
    public boolean hasAny(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return false;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (hierarchical.getInt(tag) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Hierarchical; true for an empty argument. */
    public boolean hasAll(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return true;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (hierarchical.getInt(tag) <= 0) {
                return false;
            }
        }
        return true;
    }

    public boolean hasAnyExact(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return false;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (explicit.getInt(tag) > 0) {
                return true;
            }
        }
        return false;
    }

    public boolean hasAllExact(@Nullable GameplayTagContainer tags) {
        if (tags == null) {
            return true;
        }
        for (GameplayTag tag : tags.explicit()) {
            if (explicit.getInt(tag) <= 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * The held tags as a container — a live view, not a copy: it changes as counts do. What a
     * {@link GameplayTagQuery} is matched against.
     */
    public GameplayTagContainer explicitTags() {
        return explicitView.immutable();
    }

    /** Whether nothing is held. */
    public boolean isEmpty() {
        return explicit.isEmpty();
    }

    /** How many distinct explicit tags are held. */
    public int size() {
        return explicit.size();
    }

    /** Visits each explicit tag with its own count. */
    public void forEachExplicit(ObjIntConsumer<GameplayTag> visitor) {
        for (var entry : explicit.object2IntEntrySet()) {
            visitor.accept(entry.getKey(), entry.getIntValue());
        }
    }

    // ---- listening ----

    /**
     * Hears changes to {@code tag}'s hierarchical count. Unreal's {@code RegisterGameplayTagEvent}.
     *
     * @return the registration, for {@link #removeListener}
     */
    public Registration addListener(GameplayTag tag, EventType type, Listener listener) {
        Registration registration = new Registration(tag, type, listener);
        listeners.computeIfAbsent(tag, t -> new ArrayList<>(2)).add(registration);
        return registration;
    }

    /** Hears every tag — Unreal's {@code RegisterGenericGameplayTagEvent}. */
    public Registration addListener(EventType type, Listener listener) {
        Registration registration = new Registration(GameplayTag.NONE, type, listener);
        anyTagListeners.add(registration);
        return registration;
    }

    public void removeListener(@Nullable Registration registration) {
        if (registration == null) {
            return;
        }
        if (registration.tag.isNone()) {
            anyTagListeners.remove(registration);
            return;
        }
        List<Registration> on = listeners.get(registration.tag);
        if (on != null && on.remove(registration) && on.isEmpty()) {
            listeners.remove(registration.tag);
        }
    }

    /** Whether anything listens on that tag — for a caller deciding whether to bother computing an event. */
    public boolean hasListeners(GameplayTag tag) {
        return !anyTagListeners.isEmpty() || listeners.containsKey(tag);
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("{");
        forEachExplicit((tag, count) -> {
            if (text.length() > 1) {
                text.append(", ");
            }
            text.append(tag.name()).append('=').append(count);
        });
        return text.append('}').toString();
    }
}
