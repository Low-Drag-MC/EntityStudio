package com.lowdragmc.entitystudio.core.animgraph.nodes;

import org.joml.Vector3f;

/**
 * What a point-reaching chain solver can be asked about after it has run — the shape a debug
 * drawing needs, and nothing else.
 *
 * <p>{@link FabrikNode} and {@link CcdIkNode} answer identically: a run of bones and the effector
 * they were aiming at. Their two gizmos were the same file modulo a colour, which is what this
 * exists to stop.
 *
 * <p>⚠️ {@link #hasEvaluated()} is the gate, not "did the solve move anything". A chain already on
 * its goal moves nothing and is still a chain worth drawing; a node whose alpha is zero or whose
 * LOD gate closed has stale numbers from whenever it last ran, and drawing those is how a debug
 * view lies.
 */
public interface SolvedChain {

    /** How many bones the node owns, or 0 when it never resolved. */
    int boneCount();

    /** Whether the node evaluated this frame. */
    boolean hasEvaluated();

    /** The {@code index}-th bone's solved component-space position, root first. */
    Vector3f bonePosition(int index, Vector3f dest);

    /** The goal it was reaching for, component space. */
    Vector3f effector(Vector3f dest);
}
