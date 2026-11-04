package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code ESimulationTiming} ({@code AnimNode_RigidBody.h:34-44}): whether a Rigid Body node's step is waited for in
 * the frame that asks for it.
 */
public enum RigidBodySimulationTiming {
    /** Unreal's default: as Synchronous (its console switch to make it Deferred everywhere is not ours) */
    Default,
    /** Stepped where the pose is evaluated, its result in the same frame */
    Synchronous,
    /** Stepped off the frame, its result drawn a frame later: the frame does not wait for it */
    Deferred
}
