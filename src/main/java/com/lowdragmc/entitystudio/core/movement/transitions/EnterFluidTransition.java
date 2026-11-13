package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Deep enough fluid means swim, whatever the mover was doing.
 *
 * <p>The whole argument for {@link MoveTransition}: the rule holds while walking, while falling, and while doing
 * whatever a dragon does, and inside the modes it would be written once per mode. Here it is written once and placed
 * on every mode that should hear it ({@link com.lowdragmc.entitystudio.core.movement.MovementModes#character}). As in
 * Unreal, a mode added later gets it only when given it: it is not a rule over the whole table.
 *
 * <p>Leaving the fluid is not here (see {@link com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode}): only the
 * mode that is in the water can notice it ended, as only walking can notice a ledge.
 */
public class EnterFluidTransition extends MoveTransition {

    public static final String ID = "es:enter_fluid";

    @Override
    public String id() {
        return ID;
    }

    /**
     * The depth it swims at lives with the swimming numbers, not here, as Unreal keeps
     * {@code SwimmingStartImmersionDepth} in its settings: "deep enough to swim" and "how I swim" are one feature, and
     * an author raising one expects the other beside it. It is also why a transition declares settings at all.
     */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, SwimmingSettings.TYPE);
    }

    /**
     * Depth is measured as {@code Entity.getFluidHeight}, so it is relative to the mover's own box rather than the
     * depth of the pool: ankle-deep water on a tall creature and a full block on a short one are the same number, which
     * is what anyone would expect and not what a block count would give.
     *
     * <p>The mode it names comes from the settings too (Unreal's {@code SwimmingMovementModeName}): a literal would
     * make the rule unusable by any mover that spells its swim differently.
     */
    @Nullable
    @Override
    public String evaluate(MoveState state, MoveInput input, MoveEnv env, SharedSettings settings) {
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        CharacterMovementSettings character = settings.characterMovement();
        if (water == null || character == null) {
            return null;
        }
        return env.fluidHeight >= water.startImmersionDepth ? character.swimmingMovementMode : null;
    }
}
