package com.lowdragmc.entitystudio.core.collision;

/**
 * <b>What a volume takes part in</b> — Unreal's {@code ECollisionEnabled}: queries (traces, sweeps, overlaps, a blade's
 * window), the physics (what a rigid body or an entity's box bumps into), both, or neither (doc 56 §21.7 #3).
 *
 * <p>Unreal's other two, {@code ProbeOnly} and {@code QueryAndProbe}, are Chaos's contacts reported and not resolved;
 * Box3D has no such contact, and they are not here.
 */
public enum CollisionEnabled {

    /** Not in the world: invisible to every query and every overlap, and nothing bumps into it. */
    NO_COLLISION,

    /** Found by queries and overlaps; bumps into nothing. */
    QUERY_ONLY,

    /** Bumps into what it blocks, and they into it; no query finds it. */
    PHYSICS_ONLY,

    /** Both. */
    QUERY_AND_PHYSICS;

    /** Unreal's {@code CollisionEnabledHasQuery}. */
    public boolean hasQuery() {
        return this == QUERY_ONLY || this == QUERY_AND_PHYSICS;
    }

    /** Unreal's {@code CollisionEnabledHasPhysics}. */
    public boolean hasPhysics() {
        return this == PHYSICS_ONLY || this == QUERY_AND_PHYSICS;
    }

    /** This, found by queries too. */
    public CollisionEnabled withQuery() {
        return of(true, hasPhysics());
    }

    public static CollisionEnabled of(boolean query, boolean physics) {
        return query ? physics ? QUERY_AND_PHYSICS : QUERY_ONLY : physics ? PHYSICS_ONLY : NO_COLLISION;
    }

    /** By name, as a settings file stores it; {@code fallback} for none or an unknown one. */
    public static CollisionEnabled byName(String name, CollisionEnabled fallback) {
        for (CollisionEnabled value : values()) {
            if (value.name().equalsIgnoreCase(name)) {
                return value;
            }
        }
        return fallback;
    }
}
