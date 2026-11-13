package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import org.jetbrains.annotations.Nullable;

/**
 * Inside something climbable means climb.
 *
 * <p>Lowest of vanilla's precedence, which is {@code travel}'s order: water and lava first, then an open elytra, and
 * the climbable clamp in the "everything else" branch below both, where levitation overwrites it. Creative flight sits
 * above all of them. Which modes this rule is put on says most of that ({@code CharacterMovementComponent.buildModes});
 * the last part is said here: a levitating body is not held by a ladder, because levitation's target is the falling
 * mode this rule is also put on, and a placement cannot tell one falling body from another.
 *
 * <p>"Inside", not "next to", and that distinction is vanilla's, not a simplification: {@code onClimbable()} tests the
 * block at the entity's own position, so standing on the floor beside a ladder is not climbing and stepping into its
 * block is. That is what makes the rule safe to state unconditionally: it cannot fire on a body walking past.
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode}'s own rule,
 * {@link LeaveClimbableTransition}.
 */
public class EnterClimbableTransition extends MoveTransition {

    public static final String ID = "es:enter_climbable";

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        return env.climbable && !env.levitating ? MovementModes.CLIMBING : null;
    }
}
