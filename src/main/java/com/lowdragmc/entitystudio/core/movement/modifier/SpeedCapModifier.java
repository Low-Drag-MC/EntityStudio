package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>A ceiling on how fast a body may walk.</b> Wading, deep snow, carrying something heavy, a
 * bridge nothing crosses faster than a walk.
 *
 * <h2>⚠️ Why this is not {@link ScaledSpeedModifier} with a small number</h2>
 *
 * <p>A scale is relative, so the same "slow" leaves a fast body fast — half of a sprinter is still
 * faster than a walker. A cap is absolute, and absolute is what a rule about the <i>world</i> wants
 * to say: the mud does not care how fast you were.
 *
 * <p>⭐ They also compose differently, and the difference is the reason both exist. Two caps give
 * the lower of the two, which is what anyone would expect of two ceilings. Two scales multiply, so
 * two independent slows of a half make a quarter — right for debuffs, wrong for terrain.
 *
 * <p>⚠️ Only the top speed. Acceleration and braking are left alone deliberately: a cap answers
 * "how fast", not "how quickly you get there", and a body that reaches a lower ceiling at its usual
 * acceleration is the one that reads as terrain rather than as a debuff.
 */
public final class SpeedCapModifier extends MovementModifier {

    public static final MovementModifierType<SpeedCapModifier> TYPE =
            MovementModifiers.register("es:speed_cap", SpeedCapModifier::new);

    /**
     * Blocks per second the body may not exceed. Vanilla's walk is 4.317.
     *
     * <p>⚠️ A cap <b>above</b> the body's own top speed does nothing — this only ever lowers.
     * Raising a speed is {@link ScaledSpeedModifier}.
     */
    @Configurable(name = "es.movement.modifier.max_speed", tips = "es.movement.modifier.max_speed.tips")
    @ConfigNumber(range = {0, 64}, wheel = 0.1)
    public float maxSpeed = 4.317f;

    public SpeedCapModifier() {
    }

    public static SpeedCapModifier of(float maxSpeed, float seconds) {
        SpeedCapModifier modifier = new SpeedCapModifier();
        modifier.maxSpeed = maxSpeed;
        modifier.duration = seconds;
        return modifier;
    }

    @Override
    public MovementModifierType<?> type() {
        return TYPE;
    }

    @Override
    public void applyTo(SharedSettings settings, MoveState state) {
        float cap = Math.max(0f, maxSpeed);
        CharacterMovementSettings character = settings.characterMovement();
        if (character != null) {
            character.maxSpeed = Math.min(character.maxSpeed, cap);
        }
        // ⭐ The same cap in water and in the air, for the reason ScaledSpeedModifier gives: a cap
        // that only held on the ground is a cap a player can step out of.
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        if (water != null) {
            water.swimSpeed = Math.min(water.swimSpeed, cap);
        }
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        if (flight != null) {
            flight.flySpeed = Math.min(flight.flySpeed, cap);
        }
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(maxSpeed);
    }

    @Override
    public void read(ESStateIn in) {
        maxSpeed = in.f32();
    }

    @Override
    public MovementModifier copy() {
        SpeedCapModifier copy = copyBaseTo(new SpeedCapModifier());
        copy.maxSpeed = maxSpeed;
        return copy;
    }
}
