package com.lowdragmc.entitystudio.core.animdynamics;

/**
 * How a body may move along one of its joint's axes — Unreal's {@code AnimPhysLinearConstraintType}.
 * All three axes {@code Limited} with a zero range is a ball joint, which is what a chain link is.
 */
public enum AnimPhysLinearConstraintType {
    /** No constraint along this axis at all. */
    Free,
    /** Held between {@code LinearAxesMin} and {@code LinearAxesMax} along this axis; equal bounds lock it. */
    Limited
}
