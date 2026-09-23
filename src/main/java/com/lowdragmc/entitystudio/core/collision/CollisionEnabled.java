package com.lowdragmc.entitystudio.core.collision;

/**
 * <b>Whether a volume takes part at all</b> — Unreal's {@code ECollisionEnabled}, with the two values
 * that mean something here.
 *
 * <p>Unreal's other four ({@code PhysicsOnly}, {@code QueryAndPhysics}, {@code ProbeOnly},
 * {@code QueryAndProbe}) name <b>simulation</b>, and nothing in this collision world simulates:
 * movement collision is the entity's own box (doc 28), and a volume is query-only by construction.
 * Offering them would be settings that read like features and control nothing (doc 41 §16.1).
 */
public enum CollisionEnabled {

    /** Not in the world: invisible to every query and every overlap. */
    NO_COLLISION,

    /** Found by queries and overlaps. */
    QUERY_ONLY;

    public boolean isOn() {
        return this == QUERY_ONLY;
    }

    public static CollisionEnabled of(boolean on) {
        return on ? QUERY_ONLY : NO_COLLISION;
    }
}
