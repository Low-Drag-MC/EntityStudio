package com.lowdragmc.entitystudio.core.movement.turn;

import com.lowdragmc.entitystudio.core.movement.MoveEnv;
import com.lowdragmc.entitystudio.core.movement.MoveFlags;
import com.lowdragmc.entitystudio.core.movement.MoveInput;
import com.lowdragmc.entitystudio.core.movement.MoveState;
import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.ProposedMove;
import com.lowdragmc.entitystudio.core.movement.SharedSettings;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import org.joml.Vector3f;

/**
 * Minecraft's own feel: the body may lag behind the camera, but only so far. Turns toward the target at a rate like
 * {@link LinearTurnGenerator}, then clamps the result to within {@link #leashDegrees} of where the controller is
 * looking. Spin the camera slowly and the body stays put; spin it past the leash and the body is dragged along,
 * standing still or not. At 50° that is vanilla, to the degree.
 *
 * <p>Not Unreal's, which is why it is a generator. Unreal has {@code bOrientRotationToMovement} (face where you are
 * going) and its opposite (face where the camera looks, while moving); neither turns a standing body because the
 * camera turned. This used to be a float on the shared settings ({@code bodyLookLeash}) applied by the solver after
 * all other turning, removed because a number reaching into everybody's turning is not a seam the engine has.
 * {@code ITurnGeneratorInterface} is that seam — how a body gets from the facing it has to the one it wants — and
 * "…never more than 50° from the camera" is a legitimate answer. So it is one pickable kind, affecting one mode,
 * chosen by an author, not a dial every prefab had.
 *
 * <p>Also the worked example of the general answer to "how do I make turning work some other way": subclass
 * {@link TurnGenerator} in Java, or draw one ({@link GraphTurnGenerator}).
 */
public class LeashedTurnGenerator extends TurnGenerator {

    public static final String ID = "es:leashed";

    /**
     * How far the body may lag behind the look direction, degrees. 50 is vanilla ({@code LivingEntity.turnBody}); 0
     * pins the body to the camera, as a strafing shooter wants; 180 disables the leash, leaving the rate alone and this
     * generator behaving exactly like {@link LinearTurnGenerator}.
     */
    @Configurable(name = "es.movement.turn.leash", tips = "es.movement.turn.leash.tip")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5)
    public float leashDegrees = 50f;

    /**
     * Degrees per second toward the target, before the leash. Unreal's {@code HeadingRate}. The leash outranks it: the
     * rate governs the approach, the leash where the body may be at all; otherwise a camera spun faster than the rate
     * would outrun the body for as long as it kept spinning.
     */
    @Configurable(name = "es.movement.turn.heading_rate", tips = "es.movement.turn.heading_rate.tip")
    public float headingRate = 500f;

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
        // pitch and roll as the linear one does them: snap, because nothing here has an opinion
        out.x = MovementUtils.turnToward(state.pitch, targetPitch, -1f, dt);
        out.z = MovementUtils.turnToward(state.roll, targetRoll, -1f, dt);
        out.y = MovementUtils.turnToward(state.yaw, targetYaw, headingRate, dt);

        // only when somebody is looking: without a controller the request's yaw is the body's own facing standing
        // in for one (see MoveFlags.LOOK), and leashed to that a body turns no further in a step than the leash: at 0,
        // not at all
        if ((input.flags & MoveFlags.LOOK) == 0) {
            return out;
        }
        // Clamped at zero: the annotation's range is only the Inspector's, and a saved value comes through
        // readFields unchecked. A negative leash never passes the test below and pins the body to the far side of
        // the camera, so it spins.
        float leash = Math.max(0f, leashDegrees);
        float after = MovementUtils.wrapDegrees(state.yaw + out.y * dt);
        float slack = MovementUtils.wrapDegrees(input.controlYaw - after);
        if (Math.abs(slack) <= leash) {
            return out;
        }
        // dragged: the body ends exactly at the edge of the leash, on the side it was already on
        float pinned = MovementUtils.wrapDegrees(input.controlYaw - Math.signum(slack) * leash);
        out.y = MovementUtils.wrapDegrees(pinned - state.yaw) / dt;
        return out;
    }

    @Override
    protected String writeFields() {
        return leashDegrees + " " + headingRate;
    }

    @Override
    protected void readFields(String[] fields) {
        leashDegrees = floatAt(fields, 0, leashDegrees);
        headingRate = floatAt(fields, 1, headingRate);
    }

    @Override
    public TurnGenerator copy() {
        LeashedTurnGenerator copy = new LeashedTurnGenerator();
        copy.leashDegrees = leashDegrees;
        copy.headingRate = headingRate;
        return copy;
    }
}
