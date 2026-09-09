package com.lowdragmc.entitystudio.core.collision;

/**
 * What one volume does about another — Unreal's {@code ECollisionResponse}, and three states rather
 * than two on purpose.
 *
 * <p>A boolean matrix can only say whether a pair interacts. These say <i>how</i>, and the middle
 * one is the case a boolean cannot express: a hurt volume wants to be <b>told</b> that a sword swept
 * through it without <b>stopping</b> the sword.
 *
 * <p>⚠️ {@link #BLOCK} is about a query, not about movement. Nothing here ever stops a body walking:
 * terrain collision is the one {@code body_shape} box going through {@code Entity.move}, and no
 * collider participates in it (doc 28 §2). What BLOCK means is "a ray or a sweep stops at me" — an
 * arrow that should not pass through a shield, a camera trace that should not see through a wing.
 */
public enum ChannelResponse {

    /** Not seen at all — invisible to that channel's queries, and it to this volume. */
    IGNORE,

    /** Reported, and the query carries on past it. What a hurt box wants from an attack. */
    OVERLAP,

    /** Reported, and the query stops here. What a shield wants from an arrow. */
    BLOCK
}
