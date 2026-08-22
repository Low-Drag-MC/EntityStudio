package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Every kind of {@link MoveStateBlock} anyone has declared.
 *
 * <p>Global and append-only: a block type is a static fact about a feature's shape, the same way an
 * animation variable's type is. Registering twice under one id returns the first registration
 * rather than creating a second, so a class initialiser that runs twice cannot split one feature's
 * state into two slices.
 *
 * <p>Small enough to be an array lookup at runtime, which matters because
 * {@link MoveState#block(MoveStateBlockType)} is on the per-mover per-tick path.
 */
public final class MoveStateBlocks {

    private static final Map<String, MoveStateBlockType<?>> BY_ID = new LinkedHashMap<>();
    private static final List<MoveStateBlockType<?>> BY_INDEX = new ArrayList<>();

    private static List<MoveStateBlockType<?>> sorted = List.of();
    private static int generation;

    private MoveStateBlocks() {
    }

    @SuppressWarnings("unchecked")
    public static synchronized <T extends MoveStateBlock> MoveStateBlockType<T> register(
            String id, Supplier<T> factory, ESStateSchema<T> schema) {
        MoveStateBlockType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MoveStateBlockType<T>) existing;
        }
        MoveStateBlockType<T> type = new MoveStateBlockType<>(id, factory, schema, BY_INDEX.size());
        BY_ID.put(id, type);
        BY_INDEX.add(type);
        List<MoveStateBlockType<?>> resorted = new ArrayList<>(BY_INDEX);
        resorted.sort(Comparator.comparing(MoveStateBlockType::id));
        sorted = List.copyOf(resorted);
        generation++;
        // a mover's replicated fields include every block's, so anything holding a built schema has
        // just been told about a world with one more thing in it
        ESStateSchema.invalidate();
        return type;
    }

    /**
     * How many kinds exist. Public so a codec can walk them all — see {@link #sorted()}, which is
     * the order to walk them in.
     */
    public static int count() {
        return BY_INDEX.size();
    }

    public static MoveStateBlockType<?> byIndex(int index) {
        return BY_INDEX.get(index);
    }

    /**
     * Every block type, ordered by id.
     *
     * <p><b>Registration order is not portable and this is.</b> Two installations with the same mods
     * can load them in different orders, so anything that addresses blocks by position — which is
     * what {@link MoveState#schema()} does, to get a mask bit per field rather than an id string per
     * block — has to agree on the ordering some other way. Sorting by id is that way.
     */
    public static synchronized List<MoveStateBlockType<?>> sorted() {
        return sorted;
    }

    /**
     * Bumped by every registration.
     *
     * <p>{@link MoveState#schema()} is built from {@link #sorted()} and caches it; a block whose
     * class is loaded late — a mode that only registers when it first runs — would otherwise leave
     * that cache describing a world that no longer exists. Comparing the generation is what makes
     * the schema rebuild instead.
     */
    public static synchronized int generation() {
        return generation;
    }
}
