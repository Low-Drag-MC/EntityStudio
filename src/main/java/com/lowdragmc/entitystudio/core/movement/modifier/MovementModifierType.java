package com.lowdragmc.entitystudio.core.movement.modifier;

import java.util.function.Supplier;

/**
 * One registered kind of {@link MovementModifier} — its id, and how to make an empty one.
 *
 * <p>⚠️ {@link #index()} is a position in the id ordering of everything registered, which is what
 * travels. {@link MovementModifiers} says why both ends must agree on it.
 */
public final class MovementModifierType<T extends MovementModifier> {

    private final String id;
    private final Supplier<T> factory;

    MovementModifierType(String id, Supplier<T> factory) {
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
        return MovementModifiers.indexOf(this);
    }

    @Override
    public String toString() {
        return id;
    }
}
