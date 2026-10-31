package com.lowdragmc.entitystudio.core.physics;

/** A body's part in a simulation — UE's {@code EPhysicsType}. */
public enum PhysicsType {
    /** Whatever the simulation running the asset says: a Rigid Body node treats it as kinematic, a world ragdoll as simulated. */
    DEFAULT,
    /** Follows the animation. */
    KINEMATIC,
    /** Simulated. */
    SIMULATED
}
