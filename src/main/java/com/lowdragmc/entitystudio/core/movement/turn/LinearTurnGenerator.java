package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * Turns at a constant rate per axis — Unreal's {@code ULinearTurnGenerator}, transcribed. The shortest way round,
 * capped per axis; the cap makes a turn readable rather than instant. Unreal's arithmetic, term for term:
 *
 * <pre>{@code
 * Remainder = shortest-arc (Target − Current)          // the (-180, 180] remainder
 * AngularVelocity = Remainder / dt                     // what an instant turn would need
 * clamp each axis to its rate, when that rate is >= 0
 * }</pre>
 *
 * <p>A negative rate means snap, Unreal's convention ("Negative numbers will cause rotation to snap instantly to
 * desired orientation"). It falls out of the arithmetic — no clamp, so the velocity is exactly what arrives this
 * slice — so it is the limiting case of one rule, not a second rule.
 *
 * <p>Unreal's defaults are kept: heading 500 deg/s, pitch and roll −1, so a body asked to tip or bank does so at
 * once. Deliberate there and here: a heading is something a player watches turn, while pitch and roll are almost
 * always driven by something that has already decided the whole pose.
 */
public class LinearTurnGenerator extends TurnGenerator {

    public static final String ID = "es:linear";

    /**
     * Degrees per second about the up axis: the heading, the one a player sees. Unreal's {@code HeadingRate};
     * negative snaps.
     */
    @Configurable(name = "es.movement.turn.heading_rate", tips = "es.movement.turn.heading_rate.tip")
    public float headingRate = 500f;

    /** Degrees per second of pitch. Unreal's {@code PitchRate}; −1 (snap) by default. */
    @Configurable(name = "es.movement.turn.pitch_rate", tips = "es.movement.turn.pitch_rate.tip")
    public float pitchRate = -1f;

    /** Degrees per second of roll. Unreal's {@code RollRate}; −1 (snap) by default. */
    @Configurable(name = "es.movement.turn.roll_rate", tips = "es.movement.turn.roll_rate.tip")
    public float rollRate = -1f;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Vector3f getTurn(
            float targetYaw,
            float targetPitch,
            float targetRoll,
            MoveState state,
            MoveInput input,
            MoveEnv env,
            SharedSettings settings,
            float dt,
            ProposedMove proposed,
            Vector3f out) {
        if (dt <= 0f) {
            return out.zero();
        }
        // MovementUtils.turnToward is this rule already (shortest arc, arrive exactly when the step would overshoot,
        // a negative rate snaps). Unreal clamps `Remainder/dt` instead: the same number, but `turnToward`'s form
        // cannot overshoot by a float's worth on the final approach, which reads as a shiver.
        out.x = MovementUtils.turnToward(state.pitch, targetPitch, pitchRate, dt);
        out.y = MovementUtils.turnToward(state.yaw, targetYaw, headingRate, dt);
        out.z = MovementUtils.turnToward(state.roll, targetRoll, rollRate, dt);
        return out;
    }

    @Override
    protected String writeFields() {
        return headingRate + " " + pitchRate + " " + rollRate;
    }

    @Override
    protected void readFields(String[] fields) {
        headingRate = floatAt(fields, 0, headingRate);
        pitchRate = floatAt(fields, 1, pitchRate);
        rollRate = floatAt(fields, 2, rollRate);
    }

    @Override
    public TurnGenerator copy() {
        LinearTurnGenerator copy = new LinearTurnGenerator();
        copy.headingRate = headingRate;
        copy.pitchRate = pitchRate;
        copy.rollRate = rollRate;
        return copy;
    }
}
