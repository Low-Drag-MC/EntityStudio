package com.lowdragmc.entitystudio.core.physics;

/**
 * UE's {@code EPhysicsAssetSolverType}: what an asset is mostly for, and so what the editor's Simulate shows of it — UE's
 * physics asset editor previews one or the other ({@code PhysicsAssetEditorSharedData.cpp}, {@code EnableSimulation}).
 */
public enum PhysicsAssetSolverType {
    /**
     * An animation blueprint's Rigid Body node (UE's RBAN): the Default bodies follow the animation as the node's are
     * ({@code AnimNode_RigidBody.cpp}, {@code bUseDefaultAsSimulated} off), the Simulated ones swing — hair and clothes.
     */
    RBAN,
    /** A ragdoll in the world: the Default bodies simulate too, as when the game turns it to physics. */
    WORLD
}
