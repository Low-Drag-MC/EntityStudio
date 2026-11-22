package com.lowdragmc.entitystudio.core.movement.modifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link MovementModifier} anyone has declared.
 *
 * <p>The third registry of this shape, after {@code LayeredMoves} and {@code InstantMoveEffects}, and it needs
 * {@link #bootstrap()} for the same reason: a modifier travels as an index into the registered list, registration is
 * a side effect of class-loading, and a decoder runs before anything has done anything. Without it the two ends can
 * order the list differently and a slow becomes a speed cap, silently.
 */
public final class MovementModifiers {

    private static final Map<String, MovementModifierType<?>> BY_ID = new LinkedHashMap<>();
    private static final Set<String> bootstrapped = new LinkedHashSet<>();
    /** The kinds {@link #registerInternal} declared: they travel like any other and no picker offers them. */
    private static final Set<String> internal = new LinkedHashSet<>();

    private static List<MovementModifierType<?>> sorted = List.of();

    private MovementModifiers() {}

    public static synchronized void bootstrap() {
        touch(MoveAttributesModifier.TYPE);
        touch(PlaneConstraintModifier.TYPE);
        touch(ScaledSpeedModifier.TYPE);
        touch(ScaledTurnModifier.TYPE);
        touch(SpeedCapModifier.TYPE);
    }

    /** Every registered kind's id but the internal ones, in the order they travel — what a kind picker offers. */
    public static synchronized List<String> ids() {
        List<String> out = new ArrayList<>(sorted.size());
        for (MovementModifierType<?> type : sorted) {
            if (!internal.contains(type.id())) {
                out.add(type.id());
            }
        }
        return List.copyOf(out);
    }

    private static void touch(MovementModifierType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("a movement modifier type was built without registering: " + type.id());
        }
        bootstrapped.add(type.id());
    }

    /**
     * The ids {@link #bootstrap()} itself listed, not everything that happens to be registered. The distinction is the
     * whole value of the completeness guard.
     */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }

    @SuppressWarnings("unchecked")
    public static synchronized <T extends MovementModifier> MovementModifierType<T> register(
            String id, Supplier<T> factory) {
        MovementModifierType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MovementModifierType<T>) existing;
        }
        MovementModifierType<T> type = new MovementModifierType<>(id, factory);
        BY_ID.put(id, type);
        List<MovementModifierType<?>> rebuilt = new ArrayList<>(BY_ID.values());
        rebuilt.sort(Comparator.comparing(MovementModifierType::id));
        sorted = List.copyOf(rebuilt);
        return type;
    }

    /** Whether {@code id} is a kind {@link #registerInternal} declared. */
    public static synchronized boolean isInternal(String id) {
        return internal.contains(id);
    }

    /**
     * {@link #register}, for a kind the framework queues itself and nobody picks — kept out of {@link #ids} and out of
     * a script's reach by name ({@code MoverKinds}), so a script cannot queue one and be taken for it.
     */
    public static synchronized <T extends MovementModifier> MovementModifierType<T> registerInternal(
            String id, Supplier<T> factory) {
        MovementModifierType<T> type = register(id, factory);
        internal.add(id);
        return type;
    }

    public static synchronized List<MovementModifierType<?>> sorted() {
        return sorted;
    }

    static synchronized int indexOf(MovementModifierType<?> type) {
        return sorted.indexOf(type);
    }

    public static synchronized MovementModifierType<?> byIndex(int index) {
        List<MovementModifierType<?>> list = sorted;
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    public static synchronized MovementModifierType<?> byId(String id) {
        return BY_ID.get(id);
    }
}
