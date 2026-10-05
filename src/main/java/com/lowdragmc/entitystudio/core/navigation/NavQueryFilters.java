package com.lowdragmc.entitystudio.core.navigation;

import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The registry of named {@link NavQueryFilter}s (doc 50 §5.10) — what a node, a script or a prefab names a filter by,
 * as Unreal names a filter by its class. The built-in {@link #DEFAULT} is every area at its own cost; an add-on
 * registers its own from common setup.
 */
public final class NavQueryFilters {

    private static final Map<String, NavQueryFilter> BY_ID = new ConcurrentHashMap<>();
    private static final List<String> ORDERED = new CopyOnWriteArrayList<>();

    public static final String DEFAULT = register("entitystudio:default", NavQueryFilter.defaults());

    private NavQueryFilters() {
    }

    /**
     * Registers {@code filter} under {@code id}, and gives back the id.
     *
     * @throws IllegalStateException for another filter under an id already taken
     */
    public static synchronized String register(String id, NavQueryFilter filter) {
        NavQueryFilter existing = BY_ID.putIfAbsent(id, filter);
        if (existing == null) {
            ORDERED.add(id);
        } else if (existing != filter) {
            throw new IllegalStateException("navigation filter '" + id + "' is already registered");
        }
        return id;
    }

    @Nullable
    public static NavQueryFilter byId(String id) {
        return BY_ID.get(id);
    }

    /** The filter under {@code id}, or the default one for an id nobody registered. */
    public static NavQueryFilter byIdOrDefault(String id) {
        NavQueryFilter filter = BY_ID.get(id);
        return filter == null ? NavQueryFilter.defaults() : filter;
    }

    /** Every id, in registration order — the default first. */
    public static Collection<String> ids() {
        return Collections.unmodifiableList(ORDERED);
    }
}
