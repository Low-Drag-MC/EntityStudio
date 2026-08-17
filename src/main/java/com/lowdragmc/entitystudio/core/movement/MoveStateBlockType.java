package com.lowdragmc.entitystudio.core.movement;

import java.util.function.Supplier;

/**
 * The identity of a {@link MoveStateBlock} kind — what a mode passes to
 * {@link MoveState#block(MoveStateBlockType)} to get its own slice back.
 *
 * <p>Obtained once, from {@link MoveStateBlocks#register}, and held in a static field. The
 * {@link #index()} is an array position assigned at registration, which makes lookup a single array
 * read rather than a map probe — this is on the per-mover per-tick path.
 *
 * <p><b>The index is never persisted or sent.</b> It depends on registration order and so on mod
 * load order, which is not guaranteed to match between two installations; the {@link #id()} is what
 * would travel. Getting that backwards is how an entity ends up simulating as something else with
 * nothing to indicate why.
 */
public final class MoveStateBlockType<T extends MoveStateBlock> {

    private final String id;
    private final Supplier<T> factory;
    private final int index;

    MoveStateBlockType(String id, Supplier<T> factory, int index) {
        this.id = id;
        this.factory = factory;
        this.index = index;
    }

    /** Namespaced and stable — {@code "es:character"}, {@code "mymod:glide"}. */
    public String id() {
        return id;
    }

    public int index() {
        return index;
    }

    public T create() {
        return factory.get();
    }

    @Override
    public String toString() {
        return "MoveStateBlockType(" + id + ")";
    }
}
