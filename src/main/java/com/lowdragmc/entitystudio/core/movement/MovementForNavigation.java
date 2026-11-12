package com.lowdragmc.entitystudio.core.movement;

/**
 * <b>What a mover tells navigation it does</b> (doc 59 §9.4): how fast it goes each way it moves and how high it gets
 * up — what a search plans with, answered by the mover that does the moving, whatever kind of mover it is. Unreal asks
 * its mover for a speed alone ({@code UNavMoverComponent::GetMaxSpeedForNavMovement}); a voxel world's jumps and climbs
 * out of water need the rest. 0 for a way it does not move.
 *
 * @param walkSpeed      blocks a second on level ground
 * @param jumpHeight     how high a standing jump lifts its feet, blocks
 * @param swimSpeed      blocks a second at the top of deep water
 * @param climbOutHeight how high over the water's top it lifts its feet climbing out onto a bank, blocks;
 *                       {@link #NO_CLIMB_OUT} for a body that does not climb out
 * @param climbUpSpeed   blocks a second up a ladder
 * @param climbDownSpeed blocks a second down one
 * @param flySpeed       blocks a second in the air
 */
public record MovementForNavigation(
        float walkSpeed,
        float jumpHeight,
        float swimSpeed,
        float climbOutHeight,
        float climbUpSpeed,
        float climbDownSpeed,
        float flySpeed) {

    public static final float NO_CLIMB_OUT = -1f;

    /** A mover that says only how fast it goes now, and nothing of jumping, swimming, climbing or flying. */
    public static MovementForNavigation onlyMoving(float speed) {
        return new MovementForNavigation(speed, 0f, 0f, NO_CLIMB_OUT, 0f, 0f, 0f);
    }
}
