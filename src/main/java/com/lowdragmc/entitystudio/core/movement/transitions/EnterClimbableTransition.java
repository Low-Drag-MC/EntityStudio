package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import org.jetbrains.annotations.Nullable;

/**
 * Inside something climbable means climb — <b>whatever the mover was doing.</b>
 *
 * <p>Last of the four, which is the priority order vanilla's {@code travel} has: water and lava
 * first, then an open elytra, and the climbable clamp lives in the "everything else" branch below
 * both. Creative flight sits above all of them.
 *
 * <p><b>"Inside", not "next to"</b>, and that distinction is vanilla's, not a simplification:
 * {@code onClimbable()} tests the block at the entity's own position, so standing on the floor
 * beside a ladder is not climbing and stepping into its block is. That is what makes this rule safe
 * to state unconditionally — it cannot fire on a body walking past.
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.ClimbingMode}'s, because only
 * the mode that is on the ladder can notice it ended.
 */
public class EnterClimbableTransition implements MoveTransition {

    public static final String ID = "es:enter_climbable";

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        return env.climbable ? MovementModes.CLIMBING : null;
    }
}
