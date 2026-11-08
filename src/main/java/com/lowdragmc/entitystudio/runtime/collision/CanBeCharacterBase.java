package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.minebox3d.mc.entity.StepUpOn;

/**
 * <b>Whether a body walking into a shape may step up onto it</b> — Unreal's {@code ECanBeCharacterBase}, as a component's
 * {@code CanCharacterStepUpOn}. Only the step: a body that landed on it stands and walks on it either way. Unless it says
 * no, the entity it is part of is asked too, as Unreal asks the actor ({@code AActor::CanBeBaseForCharacter}, a pawn's
 * answer its root component's): its body shape's own yes or no; a living entity without one, no (a character's capsule);
 * anything else, yes.
 */
public enum CanBeCharacterBase {
    /** It may not: walked into, the shape stops it — or, a body it pushes, is pushed. */
    NO,
    /** It may, when the shape's top is within its step height and the entity it is part of lets it. */
    YES,
    /** As the entity it is part of says. */
    OWNER;

    public StepUpOn stepUpOn() {
        return switch (this) {
            case NO -> StepUpOn.NO;
            case YES -> StepUpOn.YES;
            case OWNER -> StepUpOn.OWNER;
        };
    }
}
