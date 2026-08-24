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
     * Replaces the proposed velocity; the turn and the mode request are left alone. A dash or a
     * launch, which decides where the body goes without deciding where it looks.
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
     * <p>Unreal has a fourth, {@code OverrideAllExceptVerticalVelocity}, for exactly one situation:
     * root motion playing while the falling mode wants to keep applying gravity. It is not here
     * because it is <b>not</b> the general concept — it is a patch for one interaction — and because
     * inventing our answer to that interaction before we have a montage is inventing the wrong one.
     */
    OVERRIDE_ALL;

    /** Whether this replaces the mode's velocity rather than adding to it. */
    public boolean overridesVelocity() {
        return this != ADDITIVE_VELOCITY;
    }

    /** Whether the mode need not be asked at all this tick. */
    public boolean overridesEverything() {
        return this == OVERRIDE_ALL;
    }
}
