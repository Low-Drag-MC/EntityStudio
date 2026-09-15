package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code EWarpingEvaluationMode} ({@code AnimationWarpingCommon.h}): whether a warping
 * node takes a value from the author or works it out from the graph.
 */
public enum WarpingEvaluationMode {
    /** The value is authored — for Foot Placement, a speed curve on the animation. */
    Manual,
    /** The value is computed from the pose flowing through the node. */
    Graph
}
