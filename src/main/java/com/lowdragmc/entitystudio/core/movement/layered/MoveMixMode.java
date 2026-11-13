package com.lowdragmc.entitystudio.core.movement.layered;

/**
 * How a {@link LayeredMove}'s contribution combines with the movement mode's — Unreal's {@code EMoveMixMode}, names
 * included: a knockback wants to be added to whatever walking decided, a dash to replace the velocity while leaving
 * the turn alone, and root motion to replace the whole answer including the facing.
 *
 * <p>Per move rather than per type, because the same kind of move wants different mixing in different games, as
 * Unreal's {@code FLayeredMoveBase::MixMode} is a field on the instance.
 */
public enum MoveMixMode {

    /** Added to whatever the mode proposed: a body shoved while running ends up running and shoved. */
    ADDITIVE_VELOCITY,

    /**
     * Replaces the proposed velocity — Unreal's "Velocity (linear and angular) should override others": a turn the
     * move proposes replaces the mode's too, and a move that proposes none leaves the mode's alone (see
     * {@code MovementMixer}). A dash or a launch.
     */
    OVERRIDE_VELOCITY,

    /**
     * Replaces the whole proposal — velocity, turn, everything. What root motion needs, because a montage that moves a
     * body also turns it; a montage's root motion move is this, as Unreal's is.
     * {@link #OVERRIDE_EXCEPT_VERTICAL_VELOCITY} is Unreal's answer to root motion playing while the falling mode wants
     * to keep applying gravity.
     */
    OVERRIDE_ALL,

    /**
     * Replaces the horizontal velocity and leaves the vertical alone, so gravity, a jump still rising and a lift still
     * carrying survive the override.
     *
     * <p>Unreal's twice over: {@code UCharacterMovementComponent::ConstrainAnimRootMotionVelocity} applies it when
     * falling ("Do not override Velocity.Z if in falling physics, we want to keep the effect of gravity"), and Mover
     * names it {@code OverrideAllExceptVerticalVelocity}, which a root-motion move switches to while it blends out.
     *
     * <p>A montage's root motion is {@link #OVERRIDE_ALL} and is handed down to this the same two ways: in a mode
     * carrying {@code Mover.SkipVerticalAnimRootMotion} (falling), and while the montage blends out.
     */
    OVERRIDE_EXCEPT_VERTICAL_VELOCITY;

    /** Whether this replaces the mode's velocity rather than adding to it. */
    public boolean overridesVelocity() {
        return this != ADDITIVE_VELOCITY;
    }

    /** Whether the mode keeps the vertical velocity it computed, override or not. */
    public boolean keepsVerticalVelocity() {
        return this == OVERRIDE_EXCEPT_VERTICAL_VELOCITY;
    }

    /** Whether the mode need not be asked at all this tick. */
    public boolean overridesEverything() {
        return this == OVERRIDE_ALL;
    }
}
