package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Every kind of component there is — serialization dispatch, and the source of the Inspector's
 * "Add Component" menu ({@code ESObjectInspector}).
 *
 * <p><b>Empty until something registers into it.</b> The registry cannot name its own
 * implementations: renderer components have to touch client rendering and the editor's asset
 * library, so they live above this layer and register themselves on the way up (design doc 17 §3).
 * A registry that hard-codes its entries is a registry the layer below cannot use.
 *
 * <p>It stores {@link ESComponentType}s rather than bare factories, which is the whole of the
 * 2026-08-25 change: what is true of a kind of component now lives in one object instead of being
 * spread across this map, two client-side maps keyed by the same string, and a policy written into
 * {@link ESObject}.
 *
 * <p><b>The ids are a persistence contract.</b> Renaming one empties every saved prefab that used it.
 */
public final class ESComponents {

    private static final Map<String, ESComponentType> TYPES = new LinkedHashMap<>();

    /**
     * Types nobody registered, one per id, so {@link #of} keeps answering the same object.
     *
     * <p>Kept rather than minted per call because a component caches what {@code of} gives it, and
     * two components of the same unregistered kind comparing unequal would be a difference with no
     * meaning behind it.
     */
    private static final Map<String, ESComponentType> UNREGISTERED = new LinkedHashMap<>();

    private ESComponents() {
    }

    /** Declares a type and gives it its {@link ESComponentType#localIndex()}. */
    public static ESComponentType register(ESComponentType type) {
        ESComponentType existing = TYPES.get(type.id());
        if (existing != null) {
            // re-registration happens in tests, which install their own types repeatedly. Keeping
            // the first is what makes the index stable across a run
            return existing;
        }
        type.assignIndex(TYPES.size());
        TYPES.put(type.id(), type);
        return type;
    }

    /** The short form for a type that declares nothing beyond its id and how to make one. */
    public static ESComponentType register(String id, Supplier<? extends ESComponent> factory) {
        return register(ESComponentType.of(id, factory));
    }

    /**
     * The type for an id — <b>never null</b>.
     *
     * <p>An id nothing registered gets an {@linkplain ESComponentType#unregistered unregistered}
     * type rather than null, because every caller of this would otherwise have to invent the same
     * fallback: a component built by a test, or an {@link UnknownComponent} standing in for a class
     * this installation does not have, is still a component and still has to answer questions about
     * itself.
     */
    public static ESComponentType of(String id) {
        ESComponentType type = TYPES.get(id);
        return type != null ? type : UNREGISTERED.computeIfAbsent(id, ESComponentType::unregistered);
    }

    @Nullable
    public static ESComponent create(String id) {
        ESComponentType type = TYPES.get(id);
        if (type == null) {
            EntityStudio.LOGGER.warn("Unknown component type '{}' — dropped on load", id);
            return null;
        }
        return type.create();
    }

    /** Every registered type, in registration order — which is also index order. */
    public static Collection<ESComponentType> all() {
        return List.copyOf(TYPES.values());
    }

    /** How many types are registered, and so how long an index-keyed side table has to be. */
    public static int count() {
        return TYPES.size();
    }

    public static Iterable<String> types() {
        return new ArrayList<>(TYPES.keySet());
    }
}
