package com.lowdragmc.entitystudio.runtime.prefab;

import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Every kind of {@link WorldUIGeometry}: the built-ins, and whatever a mod registers.
 *
 * <p>By id: a saved geometry is its id and its fields, and this turns the id back into an object.
 * Not on any wire — nothing about a World UI is sent — so registration order carries no risk.
 */
public final class WorldUIGeometries {

    private static final Map<String, Supplier<? extends WorldUIGeometry>> BY_ID = new LinkedHashMap<>();

    static {
        register(WorldUIGeometry.Plane.ID, WorldUIGeometry.Plane::new);
        register(WorldUIGeometry.Cylinder.ID, WorldUIGeometry.Cylinder::new);
        register(WorldUIGeometry.None.ID, WorldUIGeometry.None::new);
    }

    private WorldUIGeometries() {
    }

    /**
     * Registers a kind. The first registration of an id wins, so a mod cannot replace a built-in.
     *
     * @param id namespaced for anything that is not a built-in ({@code "mymod:dome"}); it is what
     *           saves carry and what the Inspector lists
     */
    public static synchronized void register(String id, Supplier<? extends WorldUIGeometry> factory) {
        BY_ID.putIfAbsent(id, factory);
    }

    /** A fresh instance with default settings, or null when nothing claims that id. */
    @Nullable
    public static synchronized WorldUIGeometry create(String id) {
        Supplier<? extends WorldUIGeometry> factory = BY_ID.get(id);
        return factory == null ? null : factory.get();
    }

    /** In registration order — the Inspector's order. */
    public static synchronized List<String> ids() {
        return List.copyOf(BY_ID.keySet());
    }
}
