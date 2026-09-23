package com.lowdragmc.entitystudio.core.movement.modifier;

import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.settings.CharacterMovementSettings;
import com.lowdragmc.entitystudio.core.state.ESStateIn;
import com.lowdragmc.entitystudio.core.state.ESStateOut;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;

/**
 * <b>Slows or stops the body turning, without stopping it moving.</b> A stun that leaves you
 * running the way you already were, a heavy weapon that swings the body round slowly, and —
 * {@link #lockFacing} — an attack that decides where you end up pointing and does not let a held
 * direction steer out of it.
 *
 * <h2>⭐ Why the facing lock lives here rather than in a setting</h2>
 *
 * <p>"The body cannot turn while this montage plays" is a rule with a <b>duration</b>, and
 * {@code SharedSettings.turnBody} has none — it is the author saying something else owns the facing
 * for this prefab's whole life. Queueing this for the montage's length says the same thing for as
 * long as it is true and then stops saying it, with nothing to put back. That is the difference
 * between the two channels and the reason a flag was the wrong place for it.
 *
 * <p>⚠️ It is not {@code allowTurnDuringRootMotion}: that decides whether an animation's own
 * rotation composes with the mode's, and it is the <i>author's</i> standing answer. This is a body
 * being held still, whatever is playing.
 */
public final class ScaledTurnModifier extends MovementModifier {

    public static final MovementModifierType<ScaledTurnModifier> TYPE =
            MovementModifiers.register("es:scaled_turn", ScaledTurnModifier::new);

    /**
     * Multiplies {@code turnRate}. 0.5 turns half as fast; 0 stops it turning at all.
     *
     * <p>⚠️⚠️ Two cases it does <b>not</b> reach, both because it scales that one setting and that
     * setting is not always what turns the body:
     * <ul>
     *   <li>a mode whose turn rate is negative — <i>snap</i>, which is not a speed and so has no
     *       half;</li>
     *   <li>a mode with a {@code TurnGenerator}, which replaces the rate outright rather than being
     *       bounded by it ({@code SharedSettings.turnRate} says why).</li>
     * </ul>
     * {@link #lockFacing} reaches both, because it is a gate rather than a number.
     */
    @Configurable(name = "es.movement.modifier.turn_rate_scale",
            tips = "es.movement.modifier.turn_rate_scale.tips")
    @ConfigNumber(range = {0, 16}, wheel = 0.05)
    public float turnRateScale = 1f;

    /** On to stop movement turning the body at all — {@code turnBody} off for as long as this runs. */
    @Configurable(name = "es.movement.modifier.lock_facing",
            tips = "es.movement.modifier.lock_facing.tips")
    public boolean lockFacing = false;

    public ScaledTurnModifier() {
    }

    /** Held pointing where it already is, for this long. */
    public static ScaledTurnModifier locked(float seconds) {
        ScaledTurnModifier modifier = new ScaledTurnModifier();
        modifier.lockFacing = true;
        modifier.duration = seconds;
        return modifier;
    }

    /** Turning at a fraction of its usual rate, for this long. */
    public static ScaledTurnModifier scaled(float scale, float seconds) {
        ScaledTurnModifier modifier = new ScaledTurnModifier();
        modifier.turnRateScale = scale;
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
        if (character == null) {
            return;
        }
        if (character.turningRate > 0f) {
            character.turningRate *= Math.max(0f, turnRateScale);
        }
        if (lockFacing) {
            character.turnBody = false;
        }
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(turnRateScale);
        out.bool(lockFacing);
    }

    @Override
    public void read(ESStateIn in) {
        turnRateScale = in.f32();
        lockFacing = in.bool();
    }

    @Override
    public MovementModifier copy() {
        ScaledTurnModifier copy = copyBaseTo(new ScaledTurnModifier());
        copy.turnRateScale = turnRateScale;
        copy.lockFacing = lockFacing;
        return copy;
    }
}
