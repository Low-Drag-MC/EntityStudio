package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import org.jetbrains.annotations.Nullable;

/**
 * The wing is open — <b>whatever the body was doing</b>, unless it is in water.
 *
 * <p>Ordered <b>after</b> {@link EnterFluidTransition} on purpose, and the reason is in vanilla's
 * {@code travel}: its branches are water, then lava, then {@code isFallFlying()}, then everything
 * else. A body that glides into the ocean swims, even though the flag is still set — and it is
 * still set, so surfacing puts it straight back into a glide, which is exactly what happens in
 * Minecraft.
 *
 * <p>Leaving is {@link com.lowdragmc.entitystudio.core.movement.modes.GlidingMode}'s, because only
 * the mode that is gliding can notice the wing closed.
 */
public class EnterGlideTransition implements MoveTransition {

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
