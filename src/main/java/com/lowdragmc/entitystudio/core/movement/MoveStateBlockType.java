package com.lowdragmc.entitystudio.core.movement;

import com.lowdragmc.entitystudio.core.state.ESStateSchema;
import java.util.function.Supplier;

/**
 * The identity of a {@link MoveStateBlock} kind — what a mode passes to
 * {@link MoveState#block(MoveStateBlockType)} to get its own slice back.
 *
 * <p>Obtained once from {@link MoveStateBlocks#register} and held in a static field. The {@link #index()} is an array
 * position assigned at registration, so lookup on the per-mover per-tick path is one array read, not a map probe.
 *
 * <p>The index is never persisted or sent: it follows registration and so mod load order, which two installations
 * need not share. The {@link #id()} is what would travel, and where fields are addressed positionally the order is
 * {@linkplain MoveStateBlocks#sorted() the id ordering}, which installations with the same mods agree on. Backwards,
 * an entity simulates as something else with nothing to say why.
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
     * What this block replicates and saves, declared once and used by every channel. A correction asks for
     * {@link ESStateSchema#allMask()} because a replay has to reproduce everything; a broadcast to watchers asks for
     * {@link ESStateSchema#netMask()} because most of it is nobody else's business. When the two were written by
     * different code, a third-party block travelled in corrections and not at all to watchers.
     */
    public ESStateSchema<T> schema() {
        return schema;
    }

    /**
     * A shared instance holding the values a fresh block has. Read only. Answers "this mover never allocated this
     * block" with defaults instead of a null, which is what {@link MoveState#matches} already means by it. Mutated, it
     * would give every mover in the game somebody else's floor.
     */
    public T defaults() {
        return defaults;
    }

    @Override
    public String toString() {
        return "MoveStateBlockType(" + id + ")";
    }
}
