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
 * <b>Minecraft's own feel: the body may lag behind the camera, but only so far.</b>
 *
 * <p>Turns toward the target at a rate like {@link LinearTurnGenerator}, and then <b>clamps the
 * result to within {@link #leashDegrees} of where the controller is looking</b>. Spin the camera
 * slowly and the body stays put; spin it past the leash and the body is dragged along, standing
 * still or not. At 50° that is vanilla, to the degree.
 *
 * <h2>⚠️⚠️⚠️ Not Unreal's, and that is the whole reason it is a generator</h2>
 *
 * <p>Unreal has two settings and neither is this: {@code bOrientRotationToMovement} (face where you
 * are going) and its opposite (face where the camera looks, <b>while moving</b>). A body that turns
 * because the camera turned while it stands still is not expressible by either.
 *
 * <p>This used to be a float on the shared settings — {@code bodyLookLeash} — applied by the solver
 * <i>after</i> whatever turning had been decided, and it was removed because a number that reaches
 * into everybody's turning is not a seam the engine has. The seam the engine does have is exactly
 * this one: {@code ITurnGeneratorInterface} is "how a body gets from the facing it has to the facing
 * it wants", and "…without ever being more than 50° from the camera" is a legitimate answer to that
 * question. So the rule is back, as one pickable kind, affecting one mode, chosen by an author —
 * instead of a dial every prefab in the world had whether it wanted one or not.
 *
 * <p>⭐ Which is also the general answer to "how do I make turning work some other way": subclass
 * {@link TurnGenerator} in Java, or draw one ({@link GraphTurnGenerator}). This class is the worked
 * example of the first.
 */
public class LeashedTurnGenerator extends TurnGenerator {

    public static final String ID = "es:leashed";

    /**
     * How far the body may lag behind the look direction, degrees.
     *
     * <p><b>50 is vanilla</b> ({@code LivingEntity.turnBody}). 0 pins the body to the camera —
     * every camera movement turns the body at once, which is what a strafing shooter wants. 180
     * disables the leash and leaves the rate alone, which is this generator behaving exactly like
     * {@link LinearTurnGenerator}.
     */
    @Configurable(name = "es.movement.turn.leash", tips = "es.movement.turn.leash.tip")
    @ConfigNumber(
            range = {0f, 180f},
            wheel = 5)
    public float leashDegrees = 50f;

    /**
     * Degrees per second toward the target, before the leash. Unreal's {@code HeadingRate}.
     *
     * <p>⚠️ The leash outranks it, and has to: a rate governs the <i>approach</i> to a target, the
     * leash governs where the body is allowed to <i>be</i> at all. A camera spun faster than the
     * rate would otherwise outrun the body for as long as it kept spinning.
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

        // ⚠️ Only when somebody is actually looking. Without a controller the request's yaw is the
        // body's own facing standing in for one (see MoveFlags.LOOK), and leashing a body to itself
        // is a clamp that can never fire — but it would also silently make the rate above the only
        // rule, which is a different generator wearing this one's name.
        if ((input.flags & MoveFlags.LOOK) == 0) {
            return out;
        }
        // ⚠️ Clamped at zero, and not only for tidiness: the annotation's range is the Inspector's,
        // the field is public and a saved value goes through readFields unchecked. A negative leash
        // makes the test below never fire and pins the body to the FAR side of the camera — a body
        // that spins, from a number somebody typed. The rule this replaced clamped it too.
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
