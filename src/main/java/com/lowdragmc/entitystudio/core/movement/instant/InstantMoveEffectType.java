package com.lowdragmc.entitystudio.core.movement.instant;

import java.util.function.Supplier;

/**
 * One registered kind of {@link InstantMoveEffect} — its id, and how to make an empty one.
 *
 * <p>⚠️ {@link #index()} is a position in the <b>id ordering</b> of everything registered, which is
 * what travels. {@link InstantMoveEffects} says at length why that ordering has to be identical on
 * both ends of a connection and what it cost when it was not.
 */
public final class InstantMoveEffectType<T extends InstantMoveEffect> {

    private final String id;
    private final Supplier<T> factory;

    InstantMoveEffectType(String id, Supplier<T> factory) {
        this.id = id;
        this.factory = factory;
    }

    public String id() {
        return id;
    }

    public T create() {
        return factory.get();
    }

    /** Position in the id ordering — the wire form. */
    public int index() {
        return InstantMoveEffects.indexOf(this);
    }

    @Override
    public String toString() {
        return id;
    }
}
