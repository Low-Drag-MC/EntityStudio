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
 * <b>Scales how fast a body moves</b> — the "changing groups of settings" Unreal names as the
 * first use of a modifier. A slow, a haste, mud, a wounded leg.
 *
 * <h2>⚠️ Why this is not a layered move</h2>
 *
 * <p>A layered move has to <b>propose a velocity</b>, so a slow written as one would have to know
 * what the body was about to do in order to propose a smaller version of it — and it does not, so
 * it ends up fighting the mode rather than scaling it. This changes the number the mode is about
 * to use and then gets out of the way. The body still accelerates, still turns, still stops the
 * way it would have; it simply does all of it slower.
 *
 * <p>⚠️⚠️ Acceleration and braking scale with it by default. Scaling only the top speed gives a
 * body that snaps to its new speed instantly and takes just as long to stop — which reads as the
 * slow being applied to a different thing from the one the player is looking at.
 */
public final class ScaledSpeedModifier extends MovementModifier {

    public static final MovementModifierType<ScaledSpeedModifier> TYPE =
            MovementModifiers.register("es:scaled_speed", ScaledSpeedModifier::new);

    /** Multiplies {@code maxWalkSpeed}. 0.5 is half speed; 2 is double. */
    @Configurable(name = "es.movement.modifier.speed_scale")
    @ConfigNumber(range = {0, 16}, wheel = 0.05)
    public float speedScale = 1f;

    /** Multiplies {@code acceleration} and {@code braking} — see the class note. */
    @Configurable(name = "es.movement.modifier.acceleration_scale")
    @ConfigNumber(range = {0, 16}, wheel = 0.05)
    public float accelerationScale = 1f;

    /** Multiplies {@code jumpVelocity}. */
    @Configurable(name = "es.movement.modifier.jump_scale")
    @ConfigNumber(range = {0, 16}, wheel = 0.05)
    public float jumpScale = 1f;

    public ScaledSpeedModifier() {
    }

    /** A slow or a haste: one number scaling speed and how quickly it is reached. */
    public static ScaledSpeedModifier of(float scale, float seconds) {
        ScaledSpeedModifier modifier = new ScaledSpeedModifier();
        modifier.speedScale = scale;
        modifier.accelerationScale = scale;
        modifier.duration = seconds;
        return modifier;
    }

    @Override
    public MovementModifierType<?> type() {
        return TYPE;
    }

    @Override
    public void applyTo(SharedSettings settings, MoveState state) {
        CharacterMovementSettings character = settings.characterMovement();
        if (character != null) {
            character.maxSpeed *= speedScale;
            character.acceleration *= accelerationScale;
            character.deceleration *= accelerationScale;
            character.jumpUpwardsSpeed *= jumpScale;
        }
        // ⭐⭐⭐ And the speeds a body moves at when it is NOT walking. This is the defect the
        // settings collection was built to fix: they were fields on SwimmingMode and FlyingMode,
        // out of reach of anything that derives a tick's settings, so every slow and every haste in
        // the game silently stopped applying the moment the body entered water or left the ground.
        //
        // ⚠️ Named types rather than "everything with a speed", which is what Unreal does too —
        // FStanceModifier reaches for UStanceSettings and UCommonLegacyMovementSettings by name
        // (StanceModifier.cpp:241-248). A mode a third party writes keeps its own speed; that is
        // the cost of a settings bundle being a feature's own rather than a shared struct, and the
        // remedy is for that mode's settings to be scaled by a modifier that knows about them.
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        if (water != null) {
            water.swimSpeed *= speedScale;
            water.verticalSwimSpeed *= speedScale;
        }
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        if (flight != null) {
            flight.flySpeed *= speedScale;
            flight.verticalSpeed *= speedScale;
        }
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(speedScale);
        out.f32(accelerationScale);
        out.f32(jumpScale);
    }

    @Override
    public void read(ESStateIn in) {
        speedScale = in.f32();
        accelerationScale = in.f32();
        jumpScale = in.f32();
    }

    @Override
    public MovementModifier copy() {
        ScaledSpeedModifier copy = copyBaseTo(new ScaledSpeedModifier());
        copy.speedScale = speedScale;
        copy.accelerationScale = accelerationScale;
        copy.jumpScale = jumpScale;
        return copy;
    }
}
