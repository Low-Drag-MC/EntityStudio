package com.lowdragmc.entitystudio.core.animgraph.control;

/**
 * Unreal's {@code EActorMovementCompensationMode} ({@code AnimNode_FootPlacement.h:351-359}): what the
 * pelvis and the plant planes do when the character's own body moves vertically — a step up a block.
 */
public enum ActorMovementCompensationMode {
    /** Follow the body: the pelvis stays in component space through every vertical move. Smooth ground, or a moving platform. */
    ComponentSpace,
    /** Hold the pelvis in the world and let the springs absorb every vertical move of the body. */
    WorldSpace,
    /** Follow the body, but hold in the world through a sudden move — a step — and spring back. Unreal's default; not for moving platforms. */
    SuddenMotionOnly
}
