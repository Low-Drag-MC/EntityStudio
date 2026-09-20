package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.jetbrains.annotations.Nullable;

/**
 * Deep enough fluid means swim — <b>whatever the mover was doing.</b>
 *
 * <p>This is the whole argument for {@link MoveTransition} being a thing at all. The rule is true
 * while walking, while falling, and while doing whatever a dragon does; put it inside the modes and
 * it is written once per mode, and the mode somebody adds next year silently walks along the bottom
 * of the ocean. Here it is written once and every mode on the table gets it, including modes that
 * did not exist when it was written.
 *
 * <p>Leaving the fluid is <b>not</b> here — see
 * {@link com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode}. Only the mode that is in the
 * water can notice it ended, exactly as only walking can notice a ledge.
 */
public class EnterFluidTransition implements MoveTransition {

    public static final String ID = "es:enter_fluid";

    /**
     * Fluid overlapping the mover, in blocks, above which it swims.
     *
     * <p>Measured as {@code Entity.getFluidHeight}, so it is depth relative to the mover's own box
     * rather than the depth of the pool: ankle-deep water on a tall creature and a full block on a
     * short one are the same number, which is the behaviour anyone would expect and not the one a
     * block-count would give.
     */
    @Configurable(name = "es.movement.swim_depth", tips = "es.movement.swim_depth.tips")
    @ConfigNumber(range = {0, 3}, wheel = 0.05)
    protected float swimDepth = 0.6f;

    @Override
    public String id() {
        return ID;
    }

    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, MoveSettings settings) {
        return env.fluidHeight >= swimDepth ? MovementModes.SWIMMING : null;
    }
}
