package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * How a body moves on a ladder, a vine or a scaffold. {@code ClimbingMode}'s class note says which of vanilla's ladder
 * rules each number is.
 *
 * <p>A bundle rather than fields on the mode, by the rule {@link CharacterMovementSettings} states: a slow is a
 * modifier, and a climb speed on the mode would be one no slow reaches.
 */
@ScriptClass(category = "es.movement.settings.climbing")
public class ClimbingSettings implements MovementSettings {

    public static final MovementSettingsType<ClimbingSettings> TYPE =
            MovementSettingsTypes.register("es:climbing", ClimbingSettings.class, ClimbingSettings::new);

    /** Horizontal speed while on a climbable, blocks/s. Vanilla clamps to 0.15/tick. */
    @Configurable(name = "es.movement.climb_speed", tips = "es.movement.climb_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    @ScriptProperty
    public float climbSpeed = 3f;

    /**
     * Speed assigned on pressing into the climbable or holding jump, blocks/s; vanilla's 0.2/tick. Not the speed a body
     * climbs at: it is assigned after the move, so the climb loses a tick of gravity first.
     */
    @Configurable(name = "es.movement.climb_up_speed", tips = "es.movement.climb_up_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    @ScriptProperty
    public float climbUpSpeed = 4f;

    /** Fastest a body may slide down, blocks/s. Vanilla's −0.15/tick floor. */
    @Configurable(name = "es.movement.climb_slide_speed", tips = "es.movement.climb_slide_speed.tips")
    @ConfigNumber(
            range = {0, 20},
            wheel = 0.1)
    @ScriptProperty
    public float slideSpeed = 3f;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.climbing";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        ClimbingSettings from = (ClimbingSettings) other;
        climbSpeed = from.climbSpeed;
        climbUpSpeed = from.climbUpSpeed;
        slideSpeed = from.slideSpeed;
    }
}
