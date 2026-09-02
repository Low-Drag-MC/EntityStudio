package com.lowdragmc.entitystudio.core.notify;

import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link NotifyHandler} anyone has declared.
 *
 * <p>Global and append-only, like {@code LayeredMoves} and for the same reasons: a handler kind is
 * a static fact about a feature, and registering twice under one id returns the first registration
 * so that a class initialiser running twice cannot split one feature in two.
 *
 * <p><b>No wire index.</b> A notify is authored data — it is saved by id and read by id, and it
 * never crosses a connection — so unlike a layered move nothing here has to agree with another
 * machine. What does have to agree is <i>this</i> machine with its own files: a kind that is not
 * registered when a clip is read is a handler that silently goes missing, which is why there is a
 * {@link #bootstrap()} at all.
 */
public final class NotifyHandlers {

    private static final Map<String, NotifyHandlerType<?>> BY_ID = new LinkedHashMap<>();
    private static final Set<String> bootstrapped = new java.util.LinkedHashSet<>();

    private NotifyHandlers() {
    }

    /**
     * <b>Registers every built-in kind, before a clip can be read.</b>
     *
     * <p>Named rather than scanned, for the reason {@code LayeredMoves.bootstrap} gives: a list
     * somebody has to edit is a list that fails loudly when they forget, and
     * {@code NotifyHandlersBootstrapTest} reads the compiled classes and compares them against
     * exactly what this method touched. Called from {@code EntityStudio}'s common setup on both
     * dists. Idempotent.
     *
     * <p>Empty today: the framework ships the registry and the two dispatch paths, and the first
     * built-in kinds arrive with the things that need them — the script handler with the gameplay
     * blueprint context, the montage notify with the montage. A test may register its own kind at
     * any time; that is the third-party path and it is exercised as such.
     */
    public static synchronized void bootstrap() {
        // nothing built in yet — see the class note
    }

    /** Forces a type's declaring class to initialise, which is what registers it. */
    /**
     * Registers a shipped kind and lists it as bootstrapped in one call — what a kind outside
     * {@code core} does from its own bootstrap ({@code RuntimeNotifyHandlers}), since this class
     * cannot name it. Idempotent like {@link #register}.
     */
    public static synchronized <T extends NotifyHandler> NotifyHandlerType<T> ship(
            String id, Supplier<T> factory) {
        NotifyHandlerType<T> type = register(id, factory);
        bootstrapped.add(id);
        return type;
    }

    static synchronized void touch(NotifyHandlerType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a notify handler type was built without registering: "
                    + type.id());
        }
        bootstrapped.add(type.id());
    }

    /** The ids {@link #bootstrap()} itself listed — <b>not</b> everything that happens to be registered. */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }

    @SuppressWarnings("unchecked")
    public static synchronized <T extends NotifyHandler> NotifyHandlerType<T> register(
            String id, Supplier<T> factory) {
        NotifyHandlerType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (NotifyHandlerType<T>) existing;
        }
        NotifyHandlerType<T> type = new NotifyHandlerType<>(id, factory);
        BY_ID.put(id, type);
        return type;
    }

    /** The type with an id, or null. What a clip file is read with. */
    @Nullable
    public static synchronized NotifyHandlerType<?> byId(String id) {
        return BY_ID.get(id);
    }

    /** Every registered id, sorted — what an editor's kind menu offers, in an order that does not reshuffle. */
    public static synchronized List<String> ids() {
        return BY_ID.keySet().stream().sorted().toList();
    }
}
