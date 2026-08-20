package com.lowdragmc.entitystudio.core.movement;

import java.util.ArrayList;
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

    private MoveStateBlocks() {
    }

    @SuppressWarnings("unchecked")
    public static synchronized <T extends MoveStateBlock> MoveStateBlockType<T> register(
            String id, Supplier<T> factory) {
        MoveStateBlockType<?> existing = BY_ID.get(id);
        if (existing != null) {
            return (MoveStateBlockType<T>) existing;
        }
        MoveStateBlockType<T> type = new MoveStateBlockType<>(id, factory, BY_INDEX.size());
        BY_ID.put(id, type);
        BY_INDEX.add(type);
        return type;
    }

    /**
     * How many kinds exist. Public so a codec can walk them all — see {@code MoveStateCodec}, which
     * writes each by {@link MoveStateBlockType#id()} precisely because this order is not portable.
     */
    public static int count() {
        return BY_INDEX.size();
    }

    public static MoveStateBlockType<?> byIndex(int index) {
        return BY_INDEX.get(index);
    }
}
