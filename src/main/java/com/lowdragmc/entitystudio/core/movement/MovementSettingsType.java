package com.lowdragmc.entitystudio.core.movement;

import java.util.function.Supplier;

/**
 * The identity of a {@link MovementSettings} kind — what a mode declares it reads and what
 * {@link SharedSettings#get(MovementSettingsType)} is asked with.
 *
 * <p>Obtained once, from {@link MovementSettingsTypes#register}, and held in a static field on the
 * settings class itself. This is Unreal's {@code TSubclassOf<UObject>}, which it can use because a
 * {@code UClass} is a runtime object with a name; a Java {@code Class} has no registry and no
 * stable id across installations, so the type is the registered thing and the class is merely what
 * it makes.
 *
 * <p>The {@link #index()} is an array position assigned at registration, which makes a lookup a
 * single array read rather than a map probe — modes ask for their settings every tick.
 *
 * <p><b>The index is never persisted.</b> It depends on registration order and so on mod load
 * order, which two installations need not agree on; {@link #id()} is what is written to disk.
 */
public final class MovementSettingsType<T extends MovementSettings> {

    private final String id;
    private final Supplier<T> factory;
    private final int index;

    MovementSettingsType(String id, Supplier<T> factory, int index) {
        this.id = id;
        this.factory = factory;
        this.index = index;
    }

    /** Namespaced and stable — {@code "es:common_legacy"}, {@code "mymod:grappling"}. */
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
        return "MovementSettingsType(" + id + ")";
    }
}
