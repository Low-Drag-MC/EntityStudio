package com.lowdragmc.entitystudio.core.movement.layered;

import java.util.function.Supplier;

/**
 * The identity of a kind of {@link LayeredMove} — what a decoder uses to build the right one.
 *
 * <p>The sibling of {@code MoveStateBlockType}, with one deliberate difference: a block is a
 * <b>singleton slice</b> of every mover's state and is addressed by an array index, while a layered
 * move is an <b>instance</b> that comes and goes, so a group holds a list and every entry has to say
 * what it is.
 *
 * <p><b>Addressed by id ordering, never by registration order.</b> Registration order depends on mod
 * load order, which two installations with the same mods are not guaranteed to agree on; the
 * {@linkplain LayeredMoves#sorted() id ordering} is. The index below is the position in <i>that</i>
 * list, recomputed whenever a type is registered, so it is safe to put on a wire between two
 * installations that have the same set of mods. It is not safe to put in a save that might be
 * opened with a different set, which is why {@link LayeredMoveGroup} writes the id when it saves and
 * the index when it sends.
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
