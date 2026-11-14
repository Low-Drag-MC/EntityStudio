package com.lowdragmc.entitystudio.core.movement.settings;

import com.lowdragmc.entitystudio.core.movement.MovementSettings;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsType;
import com.lowdragmc.entitystudio.core.movement.MovementSettingsTypes;
import com.lowdragmc.entitystudio.core.script.ScriptClass;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * How much a stance changes what the body can do — Unreal's {@code UStanceSettings}, which ships beside
 * {@code UCommonLegacyMovementSettings} as the second of exactly two settings classes.
 *
 * <p>Multipliers where Unreal has absolutes. Unreal's {@code CrouchingMaxSpeed = 200} is written over
 * {@code UCommonLegacyMovementSettings::MaxSpeed} by {@code FStanceModifier::ApplyMovementSettings} and put back from
 * the class default when the modifier ends. Ours are ratios because:
 *
 * <ul>
 *   <li>an absolute crouch speed stops tracking a modified base: slow a body by 40% and then crouch it, and Unreal's
 *       crouch overwrites the slow for as long as you hold crouch. A ratio composes;
 *   <li>vanilla's own numbers are ratios: sneaking is 0.3 of the walk speed and sprinting 1.3 of it, so absolutes would
 *       need re-deriving every time an author changed the walk speed.
 * </ul>
 *
 * <p>Putting the settings back when the modifier ends is not a problem we have: a tick's settings are derived from the
 * authored ones rather than written over them, so there is nothing to restore and a rollback into the middle of a
 * crouch reproduces exactly the numbers that tick ran under. Unreal's restore reads the class default object, which is
 * why a crouch that started before a correction is restored to the wrong speed there.
 *
 * <p>The capsule half height and eye height Unreal keeps here are ours too, but belong to the body's shape:
 * {@code BodyShapes} resolves a shape per stance, and a second copy here could disagree with the collider in use.
 */
@ScriptClass(category = "es.movement.settings.stance")
public class StanceSettings implements MovementSettings {

    public static final MovementSettingsType<StanceSettings> TYPE =
            MovementSettingsTypes.register("es:stance", StanceSettings.class, StanceSettings::new);

    /** Multiplier applied while sprinting. Vanilla is 1.3. */
    @Configurable(name = "es.movement.sprint_multiplier", tips = "es.movement.sprint_multiplier.tips")
    @ConfigNumber(
            range = {0, 10},
            wheel = 0.05)
    @ScriptProperty
    public float sprintMultiplier = 1.3f;

    /** Multiplier applied while crouching. Vanilla is 0.3. */
    @Configurable(name = "es.movement.sneak_multiplier", tips = "es.movement.sneak_multiplier.tips")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.05)
    @ScriptProperty
    public float crouchMultiplier = 0.3f;

    /**
     * Multiplier applied while prone.
     *
     * @implNote A number of its own rather than "crouching, but more so": vanilla has no prone, a crawl
     * that reads as a crawl needs it distinctly below the crouch, and a number is the honest way to
     * say how far below.
     */
    @Configurable(name = "es.movement.prone_multiplier", tips = "es.movement.prone_multiplier.tip")
    @ConfigNumber(
            range = {0, 2},
            wheel = 0.05)
    @ScriptProperty
    public float proneMultiplier = 0.15f;

    @Override
    public MovementSettingsType<?> type() {
        return TYPE;
    }

    @Override
    public String displayName() {
        return "es.movement.settings.stance";
    }

    @Override
    public void copyFrom(MovementSettings other) {
        StanceSettings from = (StanceSettings) other;
        sprintMultiplier = from.sprintMultiplier;
        crouchMultiplier = from.crouchMultiplier;
        proneMultiplier = from.proneMultiplier;
    }
}
