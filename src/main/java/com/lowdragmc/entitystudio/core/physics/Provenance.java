package com.lowdragmc.entitystudio.core.physics;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.Nullable;

/**
 * Where a generated body or constraint came from, and which of its fields were edited by hand since (doc 56 §17.2, the
 * override layer of Houdini): generating again rewrites everything but those.
 */
public final class Provenance {

    /** The whole-asset generator */
    public static final String ASSET = "asset";
    /**
     * Fitted by the generator because this bone was asked for by name (the editor's Add Bodies): generating the whole asset
     * again refits it when it would make it too, and never takes it away, whatever it would make.
     */
    public static final String BONE = "bone";

    /** What the whole-asset generator makes, by which a hand edit is marked: a body's shapes */
    public static final String SHAPES = "shapes";
    /** A constraint's two frames */
    public static final String FRAMES = "frames";
    /** A constraint's twist motion and range */
    public static final String TWIST = "twist";
    /** A constraint's swing 1 motion and limit */
    public static final String SWING1 = "swing1";
    /** A constraint's swing 2 motion and limit */
    public static final String SWING2 = "swing2";
    /** What a chain makes besides: a body's physics type */
    public static final String TYPE = "type";
    /** A body's mass — overridden, how much, its scale */
    public static final String MASS = "mass";
    /** A body's linear and angular damping */
    public static final String DAMPING = "damping";
    /** A body's gravity scale */
    public static final String GRAVITY = "gravity";
    /** A body's collision group */
    public static final String GROUP = "group";
    /** A constraint's angular drive back to its pose */
    public static final String DRIVE = "drive";

    /** What made it — {@link #ASSET}, {@link #BONE}, a chain's {@code chain:<id>}; null for one made by hand. */
    @Nullable
    public String source;

    private final Set<String> overrides = new TreeSet<>();

    public static String chain(String chainId) {
        return "chain:" + chainId;
    }

    /** The chain id a source names, or null for one that is not a chain's. */
    @Nullable
    public static String chainId(@Nullable String source) {
        return source != null && source.startsWith("chain:") ? source.substring("chain:".length()) : null;
    }

    public boolean isGenerated() {
        return source != null;
    }

    public boolean isOverridden(String field) {
        return overrides.contains(field);
    }

    /** Marks a field as the author's; a generator leaves it alone. */
    public void override(String field) {
        overrides.add(field);
    }

    /** Gives a field back to the generator. */
    public void revert(String field) {
        overrides.remove(field);
    }

    public Set<String> overrides() {
        return Collections.unmodifiableSet(overrides);
    }

    public Provenance set(Provenance other) {
        source = other.source;
        overrides.clear();
        overrides.addAll(other.overrides);
        return this;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Provenance p && Objects.equals(source, p.source) && overrides.equals(p.overrides);
    }

    @Override
    public int hashCode() {
        return Objects.hash(source, overrides);
    }
}
