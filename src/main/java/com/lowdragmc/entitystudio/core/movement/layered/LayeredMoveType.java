package com.lowdragmc.entitystudio.core.movement.layered;

import java.util.function.Supplier;

/**
 * The identity of a kind of {@link LayeredMove} — what a decoder uses to build the right one. The sibling of
 * {@code MoveStateBlockType}, except that a block is a singleton slice of every mover's state addressed by array
 * index, while a layered move is an instance that comes and goes, so every entry in a group must say what it is.
 *
 * <p>Addressed by id ordering, never registration order: registration follows mod load order, which two installations
 * with the same mods need not agree on; the {@linkplain LayeredMoves#sorted() id ordering} they do. The index is the
 * position in that list, recomputed on every registration, so it is safe on a wire between installations with the
 * same mods but not in a save that might be opened with a different set — hence {@link LayeredMoveGroup} saves the
 * id and sends the index.
 */
public final class LayeredMoveType<T extends LayeredMove> {

    private final String id;
    private final Supplier<T> factory;

    LayeredMoveType(String id, Supplier<T> factory) {
        this.id = id;
        this.factory = factory;
    }

    /** Namespaced and stable — {@code "es:linear_velocity"}. */
    public String id() {
        return id;
    }

    public T create() {
        return factory.get();
    }

    /** Position in the id ordering — the wire form. See the class note. */
    public int index() {
        return LayeredMoves.indexOf(this);
    }

    @Override
    public String toString() {
        return id;
    }
}
