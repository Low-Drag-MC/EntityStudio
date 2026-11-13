package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * How a body falls: how much it steers in the air, and how fast it may fall.
 *
 * <p>Deviates from Unreal, which keeps both on {@code UFallingMode} ({@code AirControlPercentage},
 * {@code TerminalVerticalSpeed}): a bundle, by the rule {@link CharacterMovementSettings} states, so a modifier can
 * reach them. The shipped speed modifiers leave them alone, as a slow does in vanilla and in Unreal; a project's own
 * modifier can change them.
 */
@ScriptClass(category = "es.movement.settings.falling")
public class FallingSettings implements MovementSettings {

    public static final MovementSettingsType<FallingSettings> TYPE =
            MovementSettingsTypes.register("es:falling", FallingSettings.class, FallingSettings::new);

    /**
     * Fraction of the character acceleration usable while airborne, braking included. 0 is no air control.
     */
    @Configurable(name = "es.movement.air_control", tips = "es.movement.air_control.tips")
    @ConfigNumber(
            range = {0, 1},
            wheel = 0.05)
    @ScriptProperty
    public float airControl = 0.2f;

    /** Terminal downward speed, blocks/s. Vanilla's is about 78. */
    @Configurable(name = "es.movement.terminal_velocity", tips = "es.movement.terminal_velocity.tips")
    @ConfigNumber(
            range = {0, 200},
            wheel = 1)
    @ScriptProperty
    public float terminalVelocity = 78.4f;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.falling";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        FallingSettings from = (FallingSettings) other;
        airControl = from.airControl;
        terminalVelocity = from.terminalVelocity;
    }
}
