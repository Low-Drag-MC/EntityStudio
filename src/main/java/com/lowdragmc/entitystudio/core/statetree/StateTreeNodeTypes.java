package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * <b>Every kind of node a tree file can name</b> — what Unreal finds by a node struct's path: an id ({@code es:delay}), the
 * class, and how to make one. Registered in code, in the order the editor offers them, and at setup rather than as a class
 * loads: a file may name a node before anything loaded its class. An id nobody registered loads as a
 * {@link StateTreeUnknownNode}.
 */
public final class StateTreeNodeTypes {

    /** Which of Unreal's five node bases a node is. */
    public enum Kind {
        TASK,
        CONDITION,
        EVALUATOR,
        CONSIDERATION,
        /** {@link StateTreePropertyFunctionBase}: offered where a property is bound, not in a node picker. */
        PROPERTY_FUNCTION;

        /**
         * The kinds a node written as a graph can be — Unreal's Blueprint node bases ({@code StateTreeTaskBlueprintBase} and
         * the like): Unreal has no Blueprint property function.
         */
        public static final List<Kind> GRAPH_KINDS = List.of(TASK, CONDITION, EVALUATOR, CONSIDERATION);

        /** The kind a node class is, or null for none of the five. */
        @Nullable
        public static Kind of(Class<?> nodeClass) {
            if (StateTreeTaskBase.class.isAssignableFrom(nodeClass)) {
                return TASK;
            }
            if (StateTreeConditionBase.class.isAssignableFrom(nodeClass)) {
                return CONDITION;
            }
            if (StateTreeEvaluatorBase.class.isAssignableFrom(nodeClass)) {
                return EVALUATOR;
            }
            if (StateTreeConsiderationBase.class.isAssignableFrom(nodeClass)) {
                return CONSIDERATION;
            }
            if (StateTreePropertyFunctionBase.class.isAssignableFrom(nodeClass)) {
                return PROPERTY_FUNCTION;
            }
            return null;
        }
    }

    /**
     * One kind of node: its id, its class, how to make one; where the node picker files it — Unreal's {@code Category}
     * metadata, its levels split by {@code |} (each a lang key or words), blank for the top — and whether the picker leaves
     * it out (Unreal's {@code meta=(Hidden)}).
     */
    public record Type(String id, Class<? extends StateTreeNodeBase> nodeClass, Kind kind,
                       Supplier<? extends StateTreeNodeBase> factory, String category, boolean hidden) {

        /** A new node of this type, its settings the class's defaults. */
        public StateTreeNodeBase create() {
            return factory.get();
        }

        /** The name's lang key: {@code es.state_tree.node.<namespace>.<path>}. */
        public String nameKey() {
            return "es.state_tree.node." + id.replace(':', '.');
        }

        /** What the picker says about it — Unreal's {@code Tooltip} metadata: {@code <name key>.tips}. */
        public String tipsKey() {
            return nameKey() + ".tips";
        }

        /** The category's levels, top first; empty for none. */
        public List<String> categoryPath() {
            List<String> levels = new ArrayList<>();
            for (String level : category.split("\\|")) {
                if (!level.isBlank()) {
                    levels.add(level.trim());
                }
            }
            return levels;
        }
    }

    private static final Map<String, Type> BY_ID = new LinkedHashMap<>();
    private static final Map<Class<?>, Type> BY_CLASS = new HashMap<>();
    /** A lang key's text, or null ({@link #setNames}). */
    private static volatile Function<String, String> names = key -> null;

    private StateTreeNodeTypes() {
    }

    /** Where {@link #displayName} looks a type's name up — the game's language, put in with the built-in types. */
    public static void setNames(Function<String, String> lookup) {
        names = lookup;
    }

    /**
     * The type's name as a plain string — Unreal's {@code GetDisplayNameText().ToString()}, which an unnamed node goes by in
     * the compiler's messages and at runtime: its lang key's text, else its id.
     */
    public static String displayName(Type type) {
        String name = names.apply(type.nameKey());
        return name == null || name.isEmpty() ? type.id() : name;
    }

    /**
     * Makes a node class nameable in a file. Registering the same class under the same id again is harmless.
     *
     * @throws IllegalArgumentException when the class is none of the five node kinds
     * @throws IllegalStateException    when the id or the class is registered already as something else
     */
    public static synchronized <T extends StateTreeNodeBase> Type register(String id, Class<T> nodeClass,
                                                                          Supplier<T> factory) {
        return register(id, nodeClass, factory, "", false);
    }

    /** {@link #register(String, Class, Supplier)} filed under {@code category} ({@link Type#category}). */
    public static synchronized <T extends StateTreeNodeBase> Type register(String id, Class<T> nodeClass,
                                                                          Supplier<T> factory, String category) {
        return register(id, nodeClass, factory, category, false);
    }

    /**
     * {@link #register(String, Class, Supplier)} filed under {@code category}, and left out of the node picker when
     * {@code hidden} — a file can still name it.
     */
    public static synchronized <T extends StateTreeNodeBase> Type register(String id, Class<T> nodeClass,
                                                                          Supplier<T> factory, String category,
                                                                          boolean hidden) {
        Kind kind = Kind.of(nodeClass);
        if (kind == null) {
            throw new IllegalArgumentException(nodeClass.getName()
                    + " is not a task, condition, evaluator, consideration or property function");
        }
        Type existing = BY_ID.get(id);
        if (existing != null) {
            if (existing.nodeClass() == nodeClass) {
                return existing;
            }
            throw new IllegalStateException("the state tree node type '" + id + "' is registered already, as "
                    + existing.nodeClass().getName());
        }
        Type byClass = BY_CLASS.get(nodeClass);
        if (byClass != null) {
            throw new IllegalStateException(nodeClass.getName() + " is registered already, as '" + byClass.id() + "'");
        }
        Type type = new Type(id, nodeClass, kind, factory, category, hidden);
        BY_ID.put(id, type);
        BY_CLASS.put(nodeClass, type);
        return type;
    }

    /** The type registered under the id, or null. */
    @Nullable
    public static synchronized Type byId(String id) {
        return BY_ID.get(id);
    }

    /** The type a node class is registered as, or null. */
    @Nullable
    public static synchronized Type byClass(Class<?> nodeClass) {
        return BY_CLASS.get(nodeClass);
    }

    /** Every registered type, in registration order. */
    public static synchronized List<Type> all() {
        return List.copyOf(new ArrayList<>(BY_ID.values()));
    }

    /** The registered types of one kind, in registration order. */
    public static synchronized List<Type> all(Kind kind) {
        List<Type> types = new ArrayList<>();
        for (Type type : BY_ID.values()) {
            if (type.kind() == kind) {
                types.add(type);
            }
        }
        return types;
    }

    // ---- what a node picker lists ----

    /**
     * <b>One thing a node picker lists</b> — a type, or one of the entries a type gives in its place ({@link #registerEntries}):
     * a node written as a graph lists each graph of its kind, as Unreal's picker lists each Blueprint class of a node base
     * ({@code FStateTreeNodeClassCache}). Its name, where it is filed (its category's levels, top first), how to make its node,
     * and which nodes are its — what Replace With opens on.
     */
    public record Entry(String id, Type type, StateTreeText name, List<String> categoryPath,
                        Supplier<? extends StateTreeNodeBase> factory, Predicate<StateTreeNodeBase> holds) {

        /** The type itself, as its picker entry. */
        public static Entry of(Type type) {
            return new Entry(type.id(), type, StateTreeText.translatable(type.nameKey()), type.categoryPath(), type::create,
                    node -> node.getClass() == type.nodeClass());
        }

        /** A new node of this entry, its settings and its data the defaults. */
        public StateTreeNodeBase create() {
            return factory.get();
        }

        /** Whether {@code node} is one this entry makes. */
        public boolean isOf(@Nullable StateTreeNodeBase node) {
            return node != null && holds.test(node);
        }
    }

    /** The entries a type lists in a picker in its own place — see {@link Entry}. */
    @FunctionalInterface
    public interface EntrySource {
        List<Entry> entries(Type type);
    }

    private static final Map<String, EntrySource> ENTRY_SOURCES = new ConcurrentHashMap<>();

    /** Lists {@code source}'s entries for the type {@code id}, rather than the type itself. */
    public static void registerEntries(String id, EntrySource source) {
        ENTRY_SOURCES.put(id, source);
    }

    /**
     * What a picker lists for {@code type}: the entries it gives, else the type itself — nothing for a hidden type that gives
     * none (Unreal's {@code meta=(Hidden)}).
     */
    public static List<Entry> entries(Type type) {
        EntrySource source = ENTRY_SOURCES.get(type.id());
        if (source != null) {
            return source.entries(type);
        }
        return type.hidden() ? List.of() : List.of(Entry.of(type));
    }
}
