package com.lowdragmc.entitystudio.core.movement.turn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Every kind of {@link TurnGenerator} this build knows — what the author's picker lists, and what a
 * saved mode resolves its choice against.
 *
 * <h2>⚠️ Why this is by ID and has no index</h2>
 *
 * <p>{@code LayeredMoves} and {@code InstantMoveEffects} both carry a warning about the id
 * <i>ordering</i> having to be identical on both ends, because those types travel: a wire message
 * names them by position. <b>A turn generator never travels.</b> It is an authored dial on a
 * movement mode, resolved from a prefab the same way on whichever side loaded it, and what it
 * produces — an angular velocity — is already part of the proposal that gets replicated and rolled
 * back.
 *
 * <p>So this registry is deliberately the simpler kind: ids only, no index, no bootstrap ordering to
 * keep in step. Adding one is a {@link #register} call and nothing else.
 */
public final class TurnGenerators {

    private static final Map<String, Supplier<? extends TurnGenerator>> TYPES = new LinkedHashMap<>();

    static {
        register(LinearTurnGenerator.ID, LinearTurnGenerator::new);
        register(ExactDampedTurnGenerator.ID, ExactDampedTurnGenerator::new);
        register(LeashedTurnGenerator.ID, LeashedTurnGenerator::new);
        register(GraphTurnGenerator.ID, GraphTurnGenerator::new);
    }

    private TurnGenerators() {}

    public static synchronized void register(String id, Supplier<? extends TurnGenerator> factory) {
        if (TYPES.putIfAbsent(id, factory) != null) {
            throw new IllegalStateException("a turn generator is already registered as '" + id + "'");
        }
    }

    /** Every registered id, in registration order — what a picker shows. */
    public static synchronized List<String> ids() {
        return new ArrayList<>(TYPES.keySet());
    }

    /**
     * A fresh generator of that kind, or null when this build has no such kind.
     *
     * <p>⚠️ Null rather than a substitute: a prefab authored against a mod that is not installed
     * should turn the way the mode's own default does, and silently swapping in a different
     * generator would be a body that turns at a speed nobody chose.
     */
    @Nullable
    public static synchronized TurnGenerator create(String id) {
        Supplier<? extends TurnGenerator> factory = TYPES.get(id);
        return factory == null ? null : factory.get();
    }

    /**
     * Reads back what {@link TurnGenerator#write()} wrote.
     *
     * <p>⚠️ Null for an empty string and for a kind this build does not have, and those are the
     * same answer on purpose: both mean "turn the way the mode turns by default", which is what a
     * mode with no generator does. A prefab authored against a mod that is not installed should
     * behave like one that never named a generator — not like one that named a different generator.
     */
    @Nullable
    public static TurnGenerator parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        int split = trimmed.indexOf(' ');
        String id = split < 0 ? trimmed : trimmed.substring(0, split);
        TurnGenerator generator = create(id);
        if (generator == null) {
            return null;
        }
        generator.readFields(
                split < 0 ? new String[0] : trimmed.substring(split + 1).split(" "));
        return generator;
    }

    /** The inverse, null-safe: a generator that is not there writes the empty string. */
    public static String write(@Nullable TurnGenerator generator) {
        return generator == null ? "" : generator.write();
    }
}
