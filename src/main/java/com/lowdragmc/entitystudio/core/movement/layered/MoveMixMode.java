package com.lowdragmc.entitystudio.core.movement.layered;

/**
 * How a {@link LayeredMove}'s contribution combines with the movement mode's.
 *
 * <p>Transcribed from Unreal's {@code EMoveMixMode}, and the names are theirs because the concept is
 * theirs: a knockback wants to be <i>added</i> to whatever walking decided, a dash wants to
 * <i>replace</i> the velocity while leaving the turn alone, and animation root motion wants to
 * replace the whole answer including the facing.
 *
 * <p>Declared per move rather than per type, because the same kind of move legitimately wants
 * different mixing in different games — Unreal's {@code FLayeredMoveBase::MixMode} is a field on the
 * instance for the same reason.
 */
public enum MoveMixMode {

    /**
     * Added to whatever the mode proposed. The knockback case: a body shoved while running should
     * end up running <i>and</i> shoved.
     */
    ADDITIVE_VELOCITY,

    /**
     * Replaces the proposed velocity — Unreal's "Velocity (linear and angular) should override
     * others": a turn the move proposes replaces the mode's too, and a move that proposes none leaves
     * the mode's alone (see {@code MovementMixer}). A dash or a launch.
     */
    OVERRIDE_VELOCITY,

    /**
     * Replaces the whole proposal — velocity, turn, everything. What animation root motion needs,
     * because a montage that moves a body is also the thing that turns it.
     *
     * <p>⚠️ Nothing produces one of these yet: the consumer is montage root motion (S4). It is
     * declared now because the mix rule is the concept — a set of layered moves that could only ever
     * add to each other is not layering, it is a second velocity accumulator — and because leaving
     * it out would mean the mixing code has to be rewritten rather than extended when S4 lands.
     *
     * <p>The fourth mode below is Unreal's answer to one interaction this one has: root motion
     * playing while the falling mode wants to keep applying gravity. It was deliberately left out
     * until there was a montage to judge it against; there is one now.
     */
    OVERRIDE_ALL,

    /**
     * Replaces the horizontal velocity and <b>leaves the vertical alone</b>, so gravity, a jump
     * still rising and a lift still carrying all survive the override.
     *
     * <p>Unreal's, twice over. {@code UCharacterMovementComponent::ConstrainAnimRootMotionVelocity}
     * applies it conditionally — <i>"Do not override Velocity.Z if in falling physics, we want to
     * keep the effect of gravity"</i> ({@code CharacterMovementComponent.cpp:2170-2188}) — and
     * Mover 2.0 gives it a name of its own, {@code EMoveMixMode::OverrideAllExceptVerticalVelocity},
     * which a root-motion move switches to while it blends out
     * ({@code AnimRootMotionLayeredMove.cpp:411}).
     *
     * <p>⚠️ A montage's root motion uses it <b>unconditionally</b>, where Unreal asks whether the
     * body is falling — and that is not a shortcut. The importer leaves an animation's vertical
     * motion in the pose and lifts only the horizontal travel
     * ({@code GltfImporter.extractRootMotion}), so such a move's vertical contribution is always
     * zero: overriding with it could never add anything, only delete what the mode computed.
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
