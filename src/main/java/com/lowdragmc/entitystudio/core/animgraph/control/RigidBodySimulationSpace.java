package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code ESimulationSpace} ({@code AnimNode_RigidBody.h:24-32}): which frame a Rigid Body node simulates in — what
 * of the character's own moving the bodies feel.
 */
public enum RigidBodySimulationSpace {
    /** Moves with the character: walking and turning reach the bodies only through the simulation space settings */
    ComponentSpace,
    /** Stays in the world: the bodies lag behind the character as it moves, swinging */
    WorldSpace,
    /** Moves with the base bone, as component space moves with the character */
    BaseBoneSpace
}
