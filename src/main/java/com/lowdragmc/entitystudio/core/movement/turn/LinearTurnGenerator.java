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
 * <b>Turns at a constant rate, per axis</b> — Unreal's {@code ULinearTurnGenerator}
 * ({@code ModularMovement.h:42-63}, {@code ModularMovement.cpp:11-46}), transcribed.
 *
 * <p>The shortest way round, capped per axis, and the cap is what makes a turn readable rather than
 * instant. Unreal's arithmetic, term for term:
 *
 * <pre>{@code
 * Remainder = shortest-arc (Target − Current)          // the (-180, 180] remainder
 * AngularVelocity = Remainder / dt                     // what an instant turn would need
 * clamp each axis to its rate, when that rate is >= 0
 * }</pre>
 *
 * <p>⚠️ <b>A negative rate means SNAP</b>, and that is Unreal's convention rather than an accident:
 * "Negative numbers will cause rotation to snap instantly to desired orientation." It falls out of
 * the arithmetic — no clamp is applied, so the velocity is exactly what arrives this slice — which
 * is why it is the limiting case of one rule and not a second rule.
 *
 * <p>⚠️ Unreal's defaults are kept: heading 500 deg/s, and pitch and roll <b>−1</b>, meaning a body
 * that is asked to tip or bank does so at once. That asymmetry is deliberate there and here: a
 * heading is something a player watches turn, while pitch and roll are almost always driven by
 * something that has already decided the whole pose.
 */
public class LinearTurnGenerator extends TurnGenerator {

    public static final String ID = "es:linear";

    /**
     * Degrees per second about the up axis — the heading, the one a player sees.
     *
     * <p>Unreal's {@code HeadingRate}, default and all. ⚠️ Negative snaps; see the class note.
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
        // ⚠️ MovementUtils.turnToward is this rule already — shortest arc, arrive exactly when the
        // step would overshoot, and a negative rate snapping — so the three axes are three calls to
        // it rather than three copies of the arithmetic. Unreal clamps `Remainder/dt` instead; the
        // two are the same number, and `turnToward`'s form is the one that cannot overshoot by a
        // float's worth on the final approach (which reads as a shiver, and did).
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
