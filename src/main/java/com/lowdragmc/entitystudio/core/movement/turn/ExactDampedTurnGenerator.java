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
 * <b>Turns by an exact damped spring</b> — Unreal's {@code UExactDampedTurnGenerator}
 * ({@code ModularMovement.h:69-81}, {@code ModularMovement.cpp:49-81}), transcribed.
 *
 * <p>Where {@link LinearTurnGenerator} turns at a flat rate and stops dead on arrival, this one
 * covers a fixed <i>fraction</i> of what is left every second, so it starts fast and eases in. The
 * dial is the half-life: how long to get halfway there.
 *
 * <pre>{@code
 * step = lerp(0, remainder, 1 − 2^(−dt / halfLife))      // per axis
 * angularVelocity = step / dt
 * }</pre>
 *
 * <p>⭐ <b>"Exact" is the point of the name</b>, and it is why the formula is a power of two rather
 * than the {@code value += (target − value) * k} that usually stands in for a spring. That familiar
 * form depends on the frame length: halve the tick and the body turns at a different speed. This one
 * is framerate-independent by construction — the half-life is a duration, so two ticks of 25 ms and
 * one of 50 ms leave the body in the same place. For a simulation that is replayed at a fixed step
 * but whose <i>slices</i> can be split by a mode transition, that is not a nicety.
 *
 * <p>⚠️ Unreal's default half-life is 0.15 s and it is kept. ⚠️ The remainder is the shortest arc,
 * as it is in the linear generator, so a body facing 179° asked to face −179° turns 2° rather than
 * 358°.
 */
public class ExactDampedTurnGenerator extends TurnGenerator {

    public static final String ID = "es:exact_damped";

    /**
     * Seconds to cover half the remaining turn — smaller is quicker. Unreal's
     * {@code HalfLifeSeconds}.
     *
     * <p>⚠️ Zero or less would be a division by nothing; Unreal guards with
     * {@code HalfLifeSeconds > UE_KINDA_SMALL_NUMBER} and returns no turn at all, and so does this.
     * That is a snap's opposite: a half-life of zero means the spring is infinitely stiff, and the
     * honest answer for an unusable dial is to do nothing rather than to teleport the facing.
     */
    @Configurable(name = "es.movement.turn.half_life", tips = "es.movement.turn.half_life.tip")
    public float halfLifeSeconds = 0.15f;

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
        if (dt <= 0f || halfLifeSeconds <= 1e-5f) {
            return out.zero();
        }
        // 1 − 2^(−dt/halfLife): the fraction of what is left that this slice covers. Framerate
        // independent, which is the whole reason Unreal spells it this way — see the class note.
        // (StrictMath: both ends of a connection run this, and Math.pow may differ by an ulp)
        float covered = 1f - (float) StrictMath.pow(2.0, -dt / (double) halfLifeSeconds);
        out.x = damped(state.pitch, targetPitch, covered, dt);
        out.y = damped(state.yaw, targetYaw, covered, dt);
        out.z = damped(state.roll, targetRoll, covered, dt);
        return out;
    }

    private static float damped(float from, float to, float covered, float dt) {
        return MovementUtils.wrapDegrees(to - from) * covered / dt;
    }

    @Override
    protected String writeFields() {
        return Float.toString(halfLifeSeconds);
    }

    @Override
    protected void readFields(String[] fields) {
        halfLifeSeconds = floatAt(fields, 0, halfLifeSeconds);
    }

    @Override
    public TurnGenerator copy() {
        ExactDampedTurnGenerator copy = new ExactDampedTurnGenerator();
        copy.halfLifeSeconds = halfLifeSeconds;
        return copy;
    }
}
