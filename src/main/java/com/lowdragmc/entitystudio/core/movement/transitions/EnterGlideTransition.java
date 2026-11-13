package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import org.jetbrains.annotations.Nullable;

/**
 * The wing is open: glide, whatever the body was doing, unless it is in water.
 *
 * <p>Ordered after {@link EnterFluidTransition} on purpose, following vanilla's {@code travel}, whose branches are
 * water, then lava, then {@code isFallFlying()}, then everything else. A body that glides into the ocean swims though
 * the flag is still set, and because it is still set, surfacing puts it straight back into a glide, exactly as in
 * Minecraft.
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.GlidingMode}'s own rule,
 * {@link LeaveGlideTransition}.
 */
public class EnterGlideTransition extends MoveTransition {

    public static final String ID = "es:enter_glide";

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        return env.gliding ? MovementModes.GLIDING : null;
    }
}
