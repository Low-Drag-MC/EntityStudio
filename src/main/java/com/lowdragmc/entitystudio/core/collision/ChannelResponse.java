package com.lowdragmc.entitystudio.core.collision;

/**
 * What one volume does about another — Unreal's {@code ECollisionResponse}. Three states rather than a boolean on
 * purpose: the middle one is what a boolean cannot say, a hurt volume that wants to be told a sword swept through it
 * without stopping the sword.
 *
 * <p>{@link #BLOCK} is about a query, not about movement. Nothing here stops a body walking: terrain collision is the
 * one {@code body_shape} box going through {@code Entity.move}, and no collider takes part in it (doc 28 §2). BLOCK
 * means "a ray or a sweep stops at me" — an arrow that should not pass through a shield, a camera trace that should
 * not see through a wing.
 */
public enum ChannelResponse {

    /** Not seen at all — invisible to that channel's queries, and it to this volume. */
    IGNORE,

    /** Reported, and the query carries on past it. What a hurt box wants from an attack. */
    OVERLAP,

    /** Reported, and the query stops here. What a shield wants from an arrow. */
    BLOCK;

    /**
     * What two sides agree on: the weaker of the two — Unreal's rule for a pair
     * ({@code USceneComponent::GetCollisionResponseToComponent}) and for a query against a shape (Chaos
     * {@code FQueryFilterData::ChannelTypeNarrowFilter}). The declaration order is the order of strength.
     */
    public static ChannelResponse min(ChannelResponse a, ChannelResponse b) {
        return a.ordinal() <= b.ordinal() ? a : b;
    }
}
