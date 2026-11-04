package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code ETeleportType} as {@code ResetAnimInstanceDynamics} takes it ({@code EngineTypes.h}): how a Rigid Body
 * node's bodies take a jump of their body.
 */
public enum RigidBodyTeleportType {
    /** Carried along: where they are against the character, at its new place, swinging as they were */
    TeleportPhysics,
    /** Back to the animation, still */
    ResetPhysics
}
