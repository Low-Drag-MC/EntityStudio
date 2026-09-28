package com.lowdragmc.entitystudio.core.movement.layered;

import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Whether the movement mode may go on turning a body while one play of a montage carries it</b> —
 * the per-play answer to {@link CharacterMovementSettings#allowTurnDuringRootMotion}.
 *
 * <p>That setting is {@code UCharacterMovementComponent::bAllowPhysicsRotationDuringAnimRootMotion},
 * and Unreal has it once per character: an attack the camera may steer and a finisher it may not
 * are the same body, and the only way to tell them apart there is gameplay code flipping the flag
 * around the second. Mover's own answer to "how does this play's root motion mix in" is per play —
 * {@code UPlayMoverMontageCallbackProxy::PlayMoverMontage}'s {@code MixMode}
 * ({@code PlayMoverMontageCallbackProxy.h:53}) — so this is asked where that is, beside it
 * ({@link RootMotionMix}), and the character's setting is what a play that does not say uses.
 */
public enum RootMotionTurn {

    /** The mover decides — {@link CharacterMovementSettings#allowTurnDuringRootMotion}. */
    MOVER_SETTING,

    /** The clip owns the facing for as long as it plays, whatever the mover says. */
    LOCKED,

    /** The mode's turn and the clip's compose, whatever the mover says. */
    ALLOWED;

    /**
     * Whether a turn that came out of this play's animation composes with the mode's.
     *
     * @param character the mover's character settings; null for a mover without them, which never
     *                  allows it unless this play does
     */
    public boolean allowsModeTurn(@Nullable CharacterMovementSettings character) {
        return switch (this) {
            case MOVER_SETTING -> character != null && character.allowTurnDuringRootMotion;
            case LOCKED -> false;
            case ALLOWED -> true;
        };
    }
}
