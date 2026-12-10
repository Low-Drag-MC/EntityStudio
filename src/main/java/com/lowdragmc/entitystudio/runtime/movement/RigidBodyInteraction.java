package com.lowdragmc.entitystudio.runtime.movement;

/**
 * What a mover is to the level's rigid bodies (doc 61 §3.12.2): one choice of three, so no setting means nothing
 * beside another.
 */
public enum RigidBodyInteraction {

    /**
     * They stop it as walls and floors, and it puts no force into them — Unreal's Mover, which leaves physics impacts
     * as a TODO. A crate stops it in the same place on both ends.
     */
    WALLS,

    /**
     * It pushes them with its body's shape, and its weight presses on the one it stands on, as a vanilla entity does
     * (MineBox3D's {@code EntityAuthority.pushesBodies}). Each end has its own physics: a body its client predicts is
     * corrected where a push comes out differently on the server; one the server alone moves (an AI's, a boss's) pushes
     * as a vanilla mob does.
     */
    PUSHES,

    /**
     * It is a rigid body itself, moved by the physics — Unreal's ChaosMover backend ({@link PhysicsBodyTarget}): a
     * character's capsule unless its mover gives another body. Its client predicts it and the bodies around it, and
     * re-runs the physics where the server disagrees.
     */
    PHYSICS
}
