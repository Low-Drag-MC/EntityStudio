package com.lowdragmc.entitystudio.core.movement.instant;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Every kind of {@link InstantMoveEffect} anyone has declared.
 *
 * <p>The same shape as {@code LayeredMoves}, deliberately — one registry per channel, global,
 * append-only, ordered by id.
 *
 * <h2>⚠️⚠️⚠️ {@link #bootstrap()} is not optional, and forgetting it fails silently</h2>
 *
 * <p>Registration happens as a side effect of class-loading, and what a side has class-loaded
 * depends on what it has happened to <b>do</b> — while a decoder runs before anything has done
 * anything. So without a bootstrap the two ends of a connection can hold different orderings, the
 * wire index means different things on each, and the symptom is not an exception: it is a teleport
 * that arrives as a jump, or an effect dropped with nothing said.
 *
 * <p>{@code LayeredMoves}' own note records the two hours that cost when it happened there — a
 * server sending {@code layered=1} that a client decoded as {@code layered=0} for two seconds. This
 * registry is the same mechanism and would fail the same way.
 */
public final class InstantMoveEffects {

    private static final Map<String, InstantMoveEffectType<?>> BY_ID = new LinkedHashMap<>();
    private static final Set<String> bootstrapped = new LinkedHashSet<>();
    private static List<InstantMoveEffectType<?>> sorted = List.of();

    private InstantMoveEffects() {
    }

    /**
     * Registers every built-in kind, so both ends of a connection have the same list.
     *
     * <p>Named rather than scanned, for the reason {@code LayeredMoves.bootstrap} gives: a list
     * somebody has to edit is a list that fails loudly when they forget, and
     * {@code InstantMoveEffectsBootstrapTest} compares this against the compiled classes.
     */
    public static synchronized void bootstrap() {
        touch(TeleportEffect.TYPE);
        touch(JumpImpulseEffect.TYPE);
        touch(ApplyVelocityEffect.TYPE);
        touch(ChangeModeEffect.TYPE);
        touch(SetGravityEffect.TYPE);
        touch(SetUpDirectionEffect.TYPE);
        touch(SetSprintingEffect.TYPE);
    }

    private static void touch(InstantMoveEffectType<?> type) {
        if (BY_ID.get(type.id()) != type) {
            throw new IllegalStateException("an instant effect type was built without registering: "
                    + type.id());
        }
        bootstrapped.add(type.id());
    }

    /**
     * The ids {@link #bootstrap()} itself listed — <b>not</b> everything that happens to be
     * registered.
     *
     * <p>The distinction is the whole value of the guard: by the time a test looks, the global
     * registry holds whatever any other test touched, so asking it "is this registered?" would
     * answer yes for a kind nobody listed and the guard would pass with the bug still there.
     */
    public static synchronized Set<String> bootstrapped() {
        return Set.copyOf(bootstrapped);
    }

    @SuppressWarnings("unchecked")
    public static synchronized <T extends InstantMoveEffect> InstantMoveEffectType<T> register(
            String id, Supplier<T> factory) {
        InstantMoveEffectType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (InstantMoveEffectType<T>) existing;
        }
        InstantMoveEffectType<T> type = new InstantMoveEffectType<>(id, factory);
        BY_ID.put(id, type);
        List<InstantMoveEffectType<?>> rebuilt = new ArrayList<>(BY_ID.values());
        rebuilt.sort(Comparator.comparing(InstantMoveEffectType::id));
        sorted = List.copyOf(rebuilt);
        return type;
    }

    /** By id, the ordering anything positional uses. */
    public static synchronized List<InstantMoveEffectType<?>> sorted() {
        return sorted;
    }

    /** Every registered kind's id, in the order they travel — what a kind picker offers. */
    public static synchronized List<String> ids() {
        List<String> out = new ArrayList<>(sorted.size());
        for (InstantMoveEffectType<?> type : sorted) {
            out.add(type.id());
        }
        return List.copyOf(out);
    }

    static synchronized int indexOf(InstantMoveEffectType<?> type) {
        return sorted.indexOf(type);
    }

    /** The type at a wire index, or null when this installation does not have it. */
    public static synchronized InstantMoveEffectType<?> byIndex(int index) {
        List<InstantMoveEffectType<?>> list = sorted;
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    /** The type with an id, or null. What a save is read with. */
    public static synchronized InstantMoveEffectType<?> byId(String id) {
        return BY_ID.get(id);
    }
}
