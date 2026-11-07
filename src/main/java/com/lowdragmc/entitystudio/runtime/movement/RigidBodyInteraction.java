package com.lowdragmc.entitystudio.runtime.movement;

/**
 * <b>What a mover is to the level's rigid bodies</b> (doc 61 §3.12.2): one choice of three, so no setting is one that
 * means nothing beside another.
 */
public enum RigidBodyInteraction {

    /**
     * They stop it as walls and floors, and it puts no force into them — Unreal's Mover ({@code MoverComponent.cpp}:
     * "TODO: Handle physics impacts here"). A crate stops it where it stops it on both ends.
     */
    WALLS,

    /**
     * It pushes them with its body's shape, and its weight presses on the one it stands on, as a vanilla entity does
     * (MineBox3D's own, {@code EntityAuthority.pushesBodies}). ⚠️ Each end has its own physics: a body its client predicts
     * is corrected where a push comes out otherwise on the server; one the server alone moves (an AI's, a boss's) pushes as
     * a vanilla mob does.
     */
    PUSHES,

    /**
     * It is a rigid body itself, the physics moving it — Unreal's ChaosMover backend ({@link PhysicsMovementTarget}). Its
     * client predicts it and the bodies round it, and runs the physics again where the server disagrees.
     */
    PHYSICS
}
