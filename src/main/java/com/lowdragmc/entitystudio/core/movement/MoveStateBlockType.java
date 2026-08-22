package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;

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
 * would travel, and where a block's fields are addressed positionally the order used is
 * {@linkplain MoveStateBlocks#sorted() the id ordering}, which two installations with the same mods
 * agree on however they loaded them. Getting that backwards is how an entity ends up simulating as
 * something else with nothing to indicate why.
 */
public final class MoveStateBlockType<T extends MoveStateBlock> {

    private final String id;
    private final Supplier<T> factory;
    private final int index;
    private final ESStateSchema<T> schema;
    private final T defaults;

    MoveStateBlockType(String id, Supplier<T> factory, ESStateSchema<T> schema, int index) {
        this.id = id;
        this.factory = factory;
        this.schema = schema;
        this.index = index;
        this.defaults = factory.get();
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

    /**
     * What this block replicates and saves, declared once and used by every channel.
     *
     * <p>A correction asks for {@link ESStateSchema#allMask()} because a replay has to reproduce
     * everything; a broadcast to watchers asks for {@link ESStateSchema#netMask()} because most of
     * it is nobody else's business. Before this, the two were written by different code and a
     * third-party block travelled perfectly in corrections and not at all to watchers.
     */
    public ESStateSchema<T> schema() {
        return schema;
    }

    /**
     * A shared instance holding the values a fresh block has. <b>Read only.</b>
     *
     * <p>It exists so that "this mover never allocated this block" can be answered with the block's
     * defaults instead of a null, which is what {@link MoveState#matches} already means by it.
     * Mutating it would give every mover in the game somebody else's floor.
     */
    public T defaults() {
        return defaults;
    }

    @Override
    public String toString() {
        return "MoveStateBlockType(" + id + ")";
    }
}
