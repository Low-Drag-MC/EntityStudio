package com.lowdragmc.entitystudio.core.movement;

import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * The identity of a {@link MovementSettings} kind — what a mode declares it reads and what
 * {@link SharedSettings#get(MovementSettingsType)} is asked with.
 *
 * <p>Obtained once, from {@link MovementSettingsTypes#register}, and held in a static field on the
 * settings class itself. This is Unreal's {@code TSubclassOf<UObject>}, which it can use because a
 * {@code UClass} is a runtime object with a name; a Java {@code Class} has no registry and no
 * stable id across installations, so the type is the registered thing and the class is what it
 * makes.
 *
 * <h2>⭐ A type can extend another, and that is how a bundle is extended</h2>
 *
 * <p>Unreal finds a bundle with {@code IsA} ({@code MoverComponent.cpp:2590}), so a subclass
 * instance answers a lookup for its base: a project that wants more numbers beside the character
 * ones subclasses the character bundle, and every shipped mode that asks for the base is handed
 * the project's instance and reads the base fields off it. {@link #parent()} is that relation,
 * worked out at registration from the Java class hierarchy — the nearest superclass that is itself
 * registered — so declaring {@code class MySettings extends CharacterMovementSettings} is all it
 * takes, as it is there.
 *
 * <p>{@link #root()} is the slot a mover keeps the bundle in: every type descended from one root
 * shares that root's slot, which is what makes "one character bundle per mover, of whichever class
 * is most derived" a question of array index rather than a search.
 *
 * <p><b>The index is never persisted.</b> It depends on registration order and so on mod load
 * order, which two installations need not agree on; {@link #id()} — the <i>root's</i> id, for a
 * bundle's saved numbers — is what is written to disk.
 */
public final class MovementSettingsType<T extends MovementSettings> {

    private final String id;
    private final Class<T> javaClass;
    private final Supplier<T> factory;
    private final int index;
    @Nullable
    private final MovementSettingsType<?> parent;
    private final MovementSettingsType<?> root;

    MovementSettingsType(String id, Class<T> javaClass, Supplier<T> factory, int index,
                         @Nullable MovementSettingsType<?> parent) {
        this.id = id;
        this.javaClass = javaClass;
        this.factory = factory;
        this.index = index;
        this.parent = parent;
        this.root = parent == null ? this : parent.root;
    }

    /** Namespaced and stable — {@code "es:character_movement"}, {@code "mymod:grappling"}. */
    public String id() {
        return id;
    }

    public int index() {
        return index;
    }

    /** The class this type makes, which is what {@code IsA} is asked of. */
    public Class<T> javaClass() {
        return javaClass;
    }

    /** The nearest registered type this one's class extends, or null for a root. */
    @Nullable
    public MovementSettingsType<?> parent() {
        return parent;
    }

    /**
     * The type at the top of this one's line — the slot a mover keeps the bundle in, and the id its
     * numbers are saved under. A root is its own.
     */
    public MovementSettingsType<?> root() {
        return root;
    }

    public boolean isRoot() {
        return parent == null;
    }

    public T create() {
        return factory.get();
    }

    @Override
    public String toString() {
        return "MovementSettingsType(" + id + ")";
    }
}
