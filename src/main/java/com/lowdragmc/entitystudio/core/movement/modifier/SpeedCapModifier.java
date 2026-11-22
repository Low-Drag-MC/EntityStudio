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
 * A ceiling on how fast a body may walk: wading, deep snow, carrying something heavy, a bridge nothing crosses faster
 * than a walk.
 *
 * <p>Not {@link ScaledSpeedModifier} with a small number. A scale is relative, so the same slow leaves a fast body fast
 * (half a sprinter is still faster than a walker); a cap is absolute, which is what a rule about the world wants: the
 * mud does not care how fast you were. They also compose differently, which is why both exist: two caps give the lower
 * of the two, as two ceilings should; two scales multiply, so two slows of a half make a quarter — right for debuffs,
 * wrong for terrain.
 *
 * <p>Only the top speed, deliberately: a cap answers "how fast", not "how quickly you get there", and a body reaching a
 * lower ceiling at its usual acceleration reads as terrain rather than as a debuff.
 */
public final class SpeedCapModifier extends MovementModifier {

    public static final MovementModifierType<SpeedCapModifier> TYPE =
            MovementModifiers.register("es:speed_cap", SpeedCapModifier::new);

    /**
     * The top speed the body is held to while this runs, blocks per second: its walk, swim and fly speeds and how
     * fast it climbs a ladder. Vanilla's walk is 4.317. The cap is on the base speed: a sprint's Sprint Multiplier, the
     * block underfoot and effects such as Swiftness still scale it, so a sprinting body goes faster than the cap. A cap
     * above the body's own top speed does nothing — this only ever lowers. Two caps give the lower of the two; two
     * Scaled Speed modifiers would multiply instead.
     */
    @ScriptProperty
    public float maxSpeed = 4.317f;

    public SpeedCapModifier() {}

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
    public boolean isCeiling() {
        return true;
    }

    @Override
    public void applyTo(SharedSettings settings, MoveState state) {
        float cap = Math.max(0f, maxSpeed);
        CharacterMovementSettings character = settings.characterMovement();
        if (character != null) {
            character.maxSpeed = Math.min(character.maxSpeed, cap);
        }
        // the same cap in water, in the air and on a ladder, for ScaledSpeedModifier's reason: a cap that only held on
        // the ground is one a player can step out of
        SwimmingSettings water = settings.get(SwimmingSettings.TYPE);
        if (water != null) {
            water.swimSpeed = Math.min(water.swimSpeed, cap);
        }
        FlightSettings flight = settings.get(FlightSettings.TYPE);
        if (flight != null) {
            flight.flySpeed = Math.min(flight.flySpeed, cap);
        }
        ClimbingSettings ladder = settings.get(ClimbingSettings.TYPE);
        if (ladder != null) {
            ladder.climbSpeed = Math.min(ladder.climbSpeed, cap);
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
