package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Every kind of component there is: serialization dispatch, and what the Inspector's Add Component library lists
 * ({@code AddComponentLibrary}).
 *
 * <p>Empty until something registers into it ({@code ESCommonComponents}, the client's own types, add-ons). The
 * registry does not name its implementations: they live in layers above this one and register themselves on the way
 * up, and a registry that hard-coded its entries could not be used by the layer below (doc 17 §3).
 *
 * <p>It stores {@link ESComponentType}s rather than bare factories, so what is true of a kind lives in one object
 * instead of this map, client-side maps keyed by the same string, and a policy written into {@link ESObject}.
 *
 * <p>The ids are a persistence contract: renaming one empties every saved prefab that used it.
 */
public final class ESComponents {

    private static final Map<String, ESComponentType> TYPES = new LinkedHashMap<>();

    /**
     * Types nobody registered, one per id, so {@link #of} keeps answering the same object: a component caches what
     * {@code of} gives it, and two components of one unregistered kind should not compare unequal.
     */
    private static final Map<String, ESComponentType> UNREGISTERED = new LinkedHashMap<>();

    private ESComponents() {}

    /**
     * Declares a type and gives it its {@link ESComponentType#localIndex()}.
     *
     * <p>Re-registering an id keeps the first type, because an index that moved would move under every side table
     * built against it. Re-registering is ordinary (tests install the types they need over and over), but with
     * different declarations it means somebody believes a setting took effect that did not, so that is logged.
     */
    public static ESComponentType register(ESComponentType type) {
        ESComponentType existing = TYPES.get(type.id());
        if (existing != null) {
            if (!existing.declaresTheSameAs(type)) {
                EntityStudio.LOGGER.warn(
                        "Component type '{}' is already registered as {} — the "
                                + "second declaration ({}) is IGNORED, not merged",
                        type.id(),
                        existing,
                        type);
            }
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
     * The type for an id, never null. An id nothing registered gets an
     * {@linkplain ESComponentType#unregistered unregistered} type, or every caller would invent the same fallback: a
     * component built by a test, or an {@link UnknownComponent}, still has to answer questions about itself.
     */
    public static ESComponentType of(String id) {
        ESComponentType type = TYPES.get(id);
        return type != null ? type : UNREGISTERED.computeIfAbsent(id, ESComponentType::unregistered);
    }

    /**
     * A new component of the registered kind {@code id}; null, silently, when nothing registered it. Silent because
     * what an unregistered kind means is the caller's: a load keeps it as an {@link UnknownComponent} and says so.
     */
    @Nullable
    public static ESComponent create(String id) {
        ESComponentType type = TYPES.get(id);
        return type == null ? null : type.create();
    }

    /** Every registered type, in registration order — which is also index order. */
    public static Collection<ESComponentType> all() {
        return List.copyOf(TYPES.values());
    }

    /** How many types are registered, and so how long an index-keyed side table has to be. */
    public static int count() {
        return TYPES.size();
    }

    /**
     * Whether {@code candidate} is of the kind {@code typeId} names: the definition of a script's component kind pin,
     * where empty names any kind.
     */
    public static boolean isOfType(@Nullable ESComponent candidate, @Nullable String typeId) {
        return candidate != null && (typeId == null || typeId.isEmpty() || typeId.equals(candidate.type()));
    }
}
