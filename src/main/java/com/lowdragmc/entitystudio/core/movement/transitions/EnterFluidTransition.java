package com.lowdragmc.entitystudio.core.movement.transitions;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MoveTransition;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Deep enough fluid means swim — <b>whatever the mover was doing.</b>
 *
 * <p>This is the whole argument for {@link MoveTransition} being a thing at all. The rule is true
 * while walking, while falling, and while doing whatever a dragon does; put it inside the modes and
 * it is written once per mode. Here it is written once and placed on every mode that should hear
 * it ({@link com.lowdragmc.entitystudio.core.movement.MovementModes#character}). ⚠️ As in Unreal, a
 * mode added later gets it only when it is given it — it is not a rule over the whole table.
 *
 * <p>Leaving the fluid is <b>not</b> here — see
 * {@link com.lowdragmc.entitystudio.core.movement.modes.SwimmingMode}. Only the mode that is in the
 * water can notice it ended, exactly as only walking can notice a ledge.
 */
public class EnterFluidTransition extends MoveTransition {

    public static final String ID = "es:enter_fluid";

    @Override
    public String id() {
        return ID;
    }

    /**
     * ⭐ The depth it swims at lives with the <b>swimming</b> numbers, not here — Unreal keeps
     * {@code SwimmingStartImmersionDepth} in its settings for the same reason. "Deep enough to
     * swim" and "how I swim" are one feature, and an author raising one expects the other beside
     * it. It is also why a transition declares settings at all
     * ({@code MovementModeTransition.h:74-76}).
     */
    @Override
    public List<MovementSettingsType<?>> sharedSettingsClasses() {
        return List.of(CharacterMovementSettings.TYPE, SwimmingSettings.TYPE);
    }

    /**
     * ⚠️ Depth is measured as {@code Entity.getFluidHeight}, so it is relative to the mover's own
     * box rather than the depth of the pool: ankle-deep water on a tall creature and a full block
     * on a short one are the same number, which is the behaviour anyone would expect and not the
     * one a block-count would give.
     *
     * <p>The mode it names comes from the settings too — Unreal's
     * {@code SwimmingMovementModeName}. Naming {@code es:swimming} with a literal, as this did,
     * makes the rule unusable by any mover that spells its swim differently.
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
