package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>How a body flies under its own power</b> — creative flight, and anything modelled on it.
 *
 * <p>Settings rather than fields on {@code FlyingMode} for the reason {@link SwimmingSettings}
 * spells out: a speed a modifier cannot reach is a speed no debuff applies to, and the symptom is a
 * slow effect that silently stops working the moment the body leaves the ground.
 *
 * <p>Expressed as a target speed and a drag rather than as an impulse and a friction because that
 * is the model swimming already uses, and because it keeps the authored numbers meaning what they
 * say: {@link #flySpeed} is the speed a body flies at, not an acceleration whose fixed point
 * somebody has to work out.
 */
@ScriptClass(category = "es.movement.settings.flight")
public class FlightSettings implements MovementSettings {

    public static final MovementSettingsType<FlightSettings> TYPE =
            MovementSettingsTypes.register("es:flight", FlightSettings.class, FlightSettings::new);

    /** Level speed under full intent, blocks/s. Vanilla's creative flight is about 10.9. */
    @Configurable(name = "es.movement.fly_speed", tips = "es.movement.fly_speed.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.5)
    @ScriptProperty
    public float flySpeed = 10.9f;

    /** Multiplier while sprinting. Vanilla doubles the flying speed. */
    @Configurable(name = "es.movement.fly_sprint_multiplier", tips = "es.movement.fly_sprint_multiplier.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.1)
    @ScriptProperty
    public float sprintMultiplier = 2f;

    /** Climb and dive speed, blocks/s. Vanilla's is about 7.5. */
    @Configurable(name = "es.movement.fly_vertical_speed", tips = "es.movement.fly_vertical_speed.tips")
    @ConfigNumber(
            range = {0, 100},
            wheel = 0.5)
    @ScriptProperty
    public float verticalSpeed = 7.5f;

    /**
     * How fast level speed converges on what was asked for, per second.
     *
     * <p>1.8 is vanilla's 0.91-per-tick air friction: {@code (1 − 0.91) × 20}. It is the reason
     * creative flight coasts rather than stopping dead, and it is a feel knob rather than a physical
     * constant, which is why it is authored.
     */
    @Configurable(name = "es.movement.fly_drag", tips = "es.movement.fly_drag.tips")
    @ConfigNumber(
            range = {0, 40},
            wheel = 0.1)
    @ScriptProperty
    public float drag = 1.8f;

    /**
     * The same for the vertical, per second — <b>separate, because vanilla's are.</b>
     *
     * <p>8 is the 0.6-per-tick retention {@code Player.travel} applies to the vertical and nothing
     * else. Sharing one number would either make rising sluggish or make level flight twitchy; the
     * asymmetry is what makes creative flight feel the way it does.
     */
    @Configurable(name = "es.movement.fly_vertical_drag", tips = "es.movement.fly_vertical_drag.tips")
    @ConfigNumber(
            range = {0, 40},
            wheel = 0.1)
    @ScriptProperty
    public float verticalDrag = 8f;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.flight";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        FlightSettings from = (FlightSettings) other;
        flySpeed = from.flySpeed;
        sprintMultiplier = from.sprintMultiplier;
        verticalSpeed = from.verticalSpeed;
        drag = from.drag;
        verticalDrag = from.verticalDrag;
    }
}
