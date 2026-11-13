package com.lowdragmc.entitystudio.runtime.event;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * Every event a script can hear, by id — what a node's event list shows and what a saved node is
 * read back against.
 *
 * <p>Registered explicitly, never by a class happening to load: an event registered from a static
 * initializer is missing from the editor until something else touched its class, and a saved node naming
 * it reads as nothing until then. EntityStudio's own go in from {@link #init}; another mod registers its
 * own from its setup the same way.
 */
public final class ESEvents {

    private static final Map<String, ESEvent<?, ?>> EVENTS = new LinkedHashMap<>();

    private ESEvents() {}

    /**
     * Adds an event. Another event under an id already taken is refused, since two meanings for one saved name is a
     * silent swap; the same event again is a no-op.
     */
    public static synchronized <S, P> ESEvent<S, P> register(ESEvent<S, P> event) {
        ESEvent<?, ?> existing = EVENTS.putIfAbsent(event.id(), event);
        if (existing != null && existing != event) {
            throw new IllegalStateException("an event is already registered as " + event.id());
        }
        return event;
    }

    @Nullable
    public static synchronized ESEvent<?, ?> byId(@Nullable String id) {
        return id == null || id.isEmpty() ? null : EVENTS.get(id);
    }

    public static synchronized List<ESEvent<?, ?>> all() {
        return new ArrayList<>(EVENTS.values());
    }

    /** EntityStudio's own. */
    public static void init() {
        BuiltInEvents.register();
    }
}
