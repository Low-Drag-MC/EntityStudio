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
 * running the way you already were, a heavy weapon that swings the body round slowly.
 *
 * <p>It scales {@code CharacterMovementSettings.turningRate} — Unreal's {@code TurningRate} — for as
 * long as it runs, the way {@code FStanceModifier} scales the speed: a rule with a duration, said by
 * queueing it and unsaid when it ends, with nothing to put back.
 *
 * <h2>⚠️⚠️ There was a "Lock Facing" here, and it is gone</h2>
 *
 * <p>It switched off {@code turnBody}, a settings flag that gated every turn the solver would
 * propose — turn generators included. Both were ours: Unreal has no flag that stops a mover
 * turning, and nothing a modifier can reach that stops a turn generator. What it has instead:
 * <ul>
 *   <li>the producer <b>asks for no facing</b> (a zero {@code OrientationIntent}) — an attack that
 *       must hold its facing is a script that says so with {@code Set Movement Input}'s Orientation
 *       Intent and a zero direction;</li>
 *   <li>the turn rate at zero — this modifier with a scale of 0 — for a mode that turns by rate;</li>
 *   <li>a root-motion montage owning the facing outright, which is the layered move's override.</li>
 * </ul>
 * <p>What none of those does is stop a {@code LeashedTurnGenerator} dragging the body after the
 * camera, and that is the leash working: it is the rule for where the body is allowed to be.
 *
 * <p>⚠️ It is not {@code allowTurnDuringRootMotion}: that decides whether an animation's own
 * rotation composes with the mode's, and it is the <i>author's</i> standing answer.
 */
public final class ScaledTurnModifier extends MovementModifier {

    public static final MovementModifierType<ScaledTurnModifier> TYPE =
            MovementModifiers.register("es:scaled_turn", ScaledTurnModifier::new);

    /**
     * Multiplies {@code turningRate}. 0.5 turns half as fast; 0 stops it turning at all.
     *
     * <p>⚠️⚠️ Two cases it does <b>not</b> reach, both because it scales that one setting and that
     * setting is not always what turns the body:
     * <ul>
     *   <li>a mode whose turn rate is negative — <i>snap</i>, which is not a speed and so has no
     *       half;</li>
     *   <li>a mode with a {@code TurnGenerator}, which replaces the rate outright rather than being
     *       bounded by it ({@code CharacterMovementSettings.turningRate} says why).</li>
     * </ul>
     */
    @Configurable(name = "es.movement.modifier.turn_rate_scale",
            tips = "es.movement.modifier.turn_rate_scale.tips")
    @ConfigNumber(range = {0, 16}, wheel = 0.05)
    public float turnRateScale = 1f;

    public ScaledTurnModifier() {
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
    }

    @Override
    public void write(ESStateOut out) {
        out.f32(turnRateScale);
    }

    @Override
    public void read(ESStateIn in) {
        turnRateScale = in.f32();
    }

    @Override
    public MovementModifier copy() {
        ScaledTurnModifier copy = copyBaseTo(new ScaledTurnModifier());
        copy.turnRateScale = turnRateScale;
        return copy;
    }
}
