package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * <b>Every kind of tree a file can be</b> — Unreal's schema classes, picked when an asset is made (doc 52 §2.2: one is
 * built in, Java adds others): an id, the class, how to make one. A schema id nobody registered loads as a
 * {@link StateTreeUnknownSchema}.
 */
public final class StateTreeSchemas {

    /** One kind of tree. */
    public record Type(String id, Class<? extends StateTreeSchema> schemaClass,
                       Supplier<? extends StateTreeSchema> factory) {

        public StateTreeSchema create() {
            return factory.get();
        }

        /** The name's lang key: {@code es.state_tree.schema.<namespace>.<path>}. */
        public String nameKey() {
            return "es.state_tree.schema." + id.replace(':', '.');
        }
    }

    private static final Map<String, Type> BY_ID = new LinkedHashMap<>();
    private static final Map<Class<?>, Type> BY_CLASS = new HashMap<>();

    private StateTreeSchemas() {
    }

    /**
     * Makes a schema class nameable in a file. Registering the same class under the same id again is harmless.
     *
     * @throws IllegalStateException when the id or the class is registered already as something else
     */
    public static synchronized <T extends StateTreeSchema> Type register(String id, Class<T> schemaClass,
                                                                        Supplier<T> factory) {
        Type existing = BY_ID.get(id);
        if (existing != null) {
            if (existing.schemaClass() == schemaClass) {
                return existing;
            }
            throw new IllegalStateException("the state tree schema '" + id + "' is registered already, as "
                    + existing.schemaClass().getName());
        }
        Type byClass = BY_CLASS.get(schemaClass);
        if (byClass != null) {
            throw new IllegalStateException(schemaClass.getName() + " is registered already, as '" + byClass.id() + "'");
        }
        Type type = new Type(id, schemaClass, factory);
        BY_ID.put(id, type);
        BY_CLASS.put(schemaClass, type);
        return type;
    }

    @Nullable
    public static synchronized Type byId(String id) {
        return BY_ID.get(id);
    }

    @Nullable
    public static synchronized Type byClass(Class<?> schemaClass) {
        return BY_CLASS.get(schemaClass);
    }

    /** Every registered schema, in registration order. */
    public static synchronized List<Type> all() {
        return List.copyOf(new ArrayList<>(BY_ID.values()));
    }

    /** The class of {@code tree}'s schema — null for a tree with none. */
    @Nullable
    public static Class<?> classOf(StateTree tree) {
        return tree.schema() == null ? null : tree.schema().getClass();
    }
}
