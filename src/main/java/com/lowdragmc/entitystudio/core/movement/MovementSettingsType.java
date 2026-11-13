package com.lowdragmc.entitystudio.core.movement;

import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * The identity of a {@link MovementSettings} kind — what a mode declares it reads and what
 * {@link SharedSettings#get(MovementSettingsType)} is asked with.
 *
 * <p>Obtained once from {@link MovementSettingsTypes#register} and held in a static field on the settings class. This
 * is Unreal's {@code TSubclassOf<UObject>}, which works there because a {@code UClass} is a runtime object with a
 * name; a Java {@code Class} has no registry and no stable id across installations, so the type is the registered
 * thing and the class is what it makes.
 *
 * <p>A type can extend another, and that is how a bundle is extended. Unreal finds a bundle with {@code IsA}, so a
 * subclass instance answers a lookup for its base: a project wanting more numbers beside the character ones
 * subclasses the character bundle, and every shipped mode asking for the base is handed the project's instance and
 * reads the base fields off it. {@link #parent()} is that relation, worked out at registration from the Java class
 * hierarchy (the nearest registered superclass), so declaring {@code class MySettings extends
 * CharacterMovementSettings} is all it takes, as there.
 *
 * <p>{@link #root()} is the slot a mover keeps the bundle in: every type descended from one root shares its slot,
 * which makes "one character bundle per mover, of whichever class is most derived" an array index, not a search.
 *
 * <p>The index is never persisted: it follows registration and so mod load order, which two installations need not
 * share. {@link #id()} — the root's, for a bundle's saved numbers — is what is written to disk.
 */
public final class MovementSettingsType<T extends MovementSettings> {

    private final String id;
    private final Class<T> javaClass;
    private final Supplier<T> factory;
    private final int index;

    @Nullable
    private final MovementSettingsType<?> parent;

    private final MovementSettingsType<?> root;

    MovementSettingsType(
            String id, Class<T> javaClass, Supplier<T> factory, int index, @Nullable MovementSettingsType<?> parent) {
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
     * The type at the top of this one's line: the slot a mover keeps the bundle in, and the id its numbers are saved
     * under. A root is its own.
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
