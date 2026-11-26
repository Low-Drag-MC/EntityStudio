package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Every kind of {@link TurnGenerator} this build knows: what the author's picker lists, and what a saved mode resolves
 * its choice against.
 *
 * <p>By id, with no index. {@code LayeredMoves} and {@code InstantMoveEffects} need the same order on both ends
 * because a wire message names them by position; a turn generator never travels. It is an authored dial on a movement
 * mode, resolved from a prefab the same way on whichever side loaded it, and what it produces (an angular velocity) is
 * already part of the proposal that is replicated and rolled back. So adding one is a {@link #register} call and
 * nothing else.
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

    /** Registering twice under one id keeps the first, as the other movement registries do, and says so once. */
    public static synchronized void register(String id, Supplier<? extends TurnGenerator> factory) {
        if (TYPES.putIfAbsent(id, factory) != null) {
            WarnOnce.warn(
                    "turn-generator-id-" + id,
                    "a turn generator is already registered as '{}'; the second registration was ignored",
                    id);
        }
    }

    /** Every registered id, in registration order — what a picker shows. */
    public static synchronized List<String> ids() {
        return new ArrayList<>(TYPES.keySet());
    }

    /**
     * A fresh generator of that kind, or null when this build has no such kind — not a substitute, which would turn a
     * body authored against a missing mod at a speed nobody chose.
     */
    @Nullable
    public static synchronized TurnGenerator create(String id) {
        Supplier<? extends TurnGenerator> factory = TYPES.get(id);
        return factory == null ? null : factory.get();
    }

    /**
     * Reads back what {@link TurnGenerator#write()} wrote. Null for an empty string and for a kind this build does not
     * have, the same answer on purpose: both mean "turn the way the mode turns by default", so a prefab authored
     * against a missing mod behaves like one that named no generator, not a different one.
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
