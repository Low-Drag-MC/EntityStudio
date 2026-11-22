package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.movement.settings.ClimbingSettings;
import com.lowdragmc.entitystudio.core.movement.settings.FlightSettings;
import com.lowdragmc.entitystudio.core.movement.settings.SwimmingSettings;
import com.lowdragmc.entitystudio.core.script.ScriptProperty;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;

/**
 * Scales how fast a body moves — the "changing groups of settings" Unreal names as the first use of a modifier. A
 * slow, a haste, mud, a wounded leg.
 *
 * <p>Not a layered move: that has to propose a velocity, so a slow would need to know what the body was about to do to
 * propose a smaller version of it, and does not, so it fights the mode rather than scaling it. This changes the number
 * the mode is about to use and gets out of the way; the body still accelerates, turns and stops as it would have, only
 * slower.
 *
 * <p>Acceleration and braking scale with it by default. Scaling only the top speed gives a body that snaps to its new
 * speed instantly and takes just as long to stop, which reads as the slow applied to something other than what the
 * player is looking at.
 */
public final class ScaledSpeedModifier extends MovementModifier {

    public static final MovementModifierType<ScaledSpeedModifier> TYPE =
            MovementModifiers.register("es:scaled_speed", ScaledSpeedModifier::new);

    /**
     * Multiplies the body's top speed — walking, swimming, flying, and across a ladder (not up it). 0.5 is half speed;
     * 2 is double.
     */
    @ScriptProperty
    public float speedScale = 1f;

    /** Multiplies how fast the body gets up to speed and stops again. */
    @ScriptProperty
    public float accelerationScale = 1f;

    /**
     * Multiplies the speed the body jumps with (Jump Upwards Speed). The height goes roughly with the square of it,
     * so 0.5 jumps less than half as high.
     */
    @ScriptProperty
    public float jumpScale = 1f;

    public ScaledSpeedModifier() {}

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
        scale(settings, speedScale, accelerationScale, jumpScale);
    }

    /** What a speed scale does to a body's settings — this kind's, and {@link MoveAttributesModifier}'s. */
    static void scale(SharedSettings settings, float speedScale, float accelerationScale, float jumpScale) {
        CharacterMovementSettings character = settings.characterMovement();
        if (character != null) {
            character.maxSpeed *= speedScale;
            character.acceleration *= accelerationScale;
            character.deceleration *= accelerationScale;
            character.jumpUpwardsSpeed *= jumpScale;
        }
        // And the speeds a body moves at when it is not walking, so a slow holds in water, in the air and on a ladder.
        // The body's own speeds only: not the passive sink and slide limits, and not the falling numbers (air control,
        // terminal velocity), which a slow does not change in vanilla or in Unreal.
        //
        // Named types rather than "everything with a speed", as Unreal's FStanceModifier reaches for UStanceSettings
        // and UCommonLegacyMovementSettings by name. A mode a third party writes keeps its own speed: the cost of a
        // settings bundle being a feature's own rather than a shared struct; its settings want a modifier that knows
        // about them.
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
        ClimbingSettings ladder = settings.get(ClimbingSettings.TYPE);
        if (ladder != null) {
            // Across the ladder only, as vanilla's slowness does. Not the lift: a climb is the lift less a tick of
            // gravity (ClimbingMode), so scaling the lift would cut the climb by more than the scale, and below about
            // 0.4 a body holding on would sink.
            ladder.climbSpeed *= speedScale;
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
