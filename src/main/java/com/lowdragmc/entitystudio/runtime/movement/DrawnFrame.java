package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>The frame a body is drawn in while its up turns</b> (doc 43, R9.6) — the frame its angles are
 * measured in ({@code MoveState.worldToGravity}), eased from where the drawing was to where the
 * simulation is, so that a gravity flip reads as the body and the view turning over rather than as a
 * cut. The simulation turns in one tick; only the drawing takes its time.
 *
 * <p>Unreal has nothing to copy here — its camera and its drawn capsule never follow a change of up
 * at all — so the shape is the one Minecraft's gravity mods settled on (GravityChanger's
 * {@code RotationAnimation}): a slerp from the drawn frame to the new one, eased at both ends. What
 * is ours is that the length follows the size of the turn, capped at a quarter turn's: a flip takes
 * the whole time, and the sliver an up turns by each tick on a body walking round a small planet
 * takes one tick — the ordinary interpolation between two ticks, with nothing lagging behind.
 *
 * <h2>The clock</h2>
 *
 * <p>In ticks, and the caller's: after tick {@code N} the clock reads {@code N}, and a frame drawn
 * {@code p} of the way to the next tick is drawn at {@code N − 1 + p} — the drawing always shows the
 * step from the last tick's state to this one's, which is how every interpolated angle here is
 * drawn. A change seen at the end of tick {@code N} therefore starts at {@code N − 1}, the moment
 * that step begins.
 *
 * <h2>The twist</h2>
 *
 * <p>A body turned with its up keeps its angles but for a turn about the new up
 * ({@code MovementUtils.twistDegrees}); the caller adds that to the angles it draws from, and
 * {@link #follow} takes it back out of where the frame starts, so the product — the body the world
 * sees — does not move on the frame the change lands. Without it, a flip between two turned ups
 * would spin the body by the twist before turning it over.
 */
public final class DrawnFrame {

    /** A quarter turn, radians — the turn that takes the whole blend. */
    private static final float QUARTER_TURN = (float) (Math.PI / 2.0);

    private final Quaternionf from = new Quaternionf();
    private final Quaternionf to = new Quaternionf();
    private final Vector3f up = new Vector3f(0f, 1f, 0f);
    private final Quaternionf scratch = new Quaternionf();
    /** When the blend began, on the caller's clock. */
    private float start;
    /** How long it lasts, ticks — at least one. */
    private float length = 1f;
    /** Whether anything has been followed yet: the first up is taken as it is, not blended to. */
    private boolean placed;

    /** The up this frame is heading for — the simulation's, as of the last {@link #follow}. */
    public Vector3fc up() {
        return up;
    }

    /** Whether anything has been followed yet — before that there is no drawing to speak of. */
    public boolean isPlaced() {
        return placed;
    }

    /** Forgets everything: the next {@link #follow} is taken as it is, as the first one is. */
    public void reset() {
        placed = false;
        up.set(0f, 1f, 0f);
        from.identity();
        to.identity();
        start = 0f;
        length = 1f;
    }

    /**
     * <b>Follows the simulation's up as of the end of tick {@code clock}.</b>
     *
     * @param twistDegrees what the caller added to the yaw it draws from, for this change — see the
     *                     class comment
     * @param blendTicks   how long a quarter turn or more takes to draw; the length is at least one
     *                     tick whatever this says, which is the ordinary interpolation
     * @return whether a blend began — and so whether the caller's drawn angles take the twist
     */
    public boolean follow(Vector3fc simulatedUp, float clock, float twistDegrees, float blendTicks) {
        if (placed && simulatedUp.equals(up)) {
            return false;
        }
        MovementUtils.worldToGravity(simulatedUp, scratch);
        if (!placed) {
            // the first up this body has is where it is, not somewhere it arrived from: a body that
            // was saved on the ceiling loads on the ceiling
            placed = true;
            up.set(simulatedUp);
            to.set(scratch);
            from.set(scratch);
            start = clock - 1f;
            length = 1f;
            return false;
        }
        evaluate(clock - 1f, from);
        if (twistDegrees != 0f) {
            from.mul(Orientation.toQuaternion(twistDegrees, 0f, 0f, new Quaternionf())
                    .conjugate());
        }
        up.set(simulatedUp);
        to.set(scratch);
        start = clock - 1f;
        float turn = angleBetween(from, to);
        length = Math.max(1f, blendTicks * Math.min(1f, turn / QUARTER_TURN));
        return true;
    }

    /** The drawn frame at {@code time} on the caller's clock — see the class comment. */
    public Quaternionf evaluate(float time, Quaternionf dest) {
        float t = (time - start) / length;
        if (t >= 1f) {
            return dest.set(to);
        }
        if (t <= 0f) {
            return dest.set(from);
        }
        // eased at both ends when it is a turn anybody watches; a one-tick step is the ordinary
        // interpolation between two ticks, and easing it would put a stall at every tick boundary
        float eased = length > 1f ? t * t * (3f - 2f * t) : t;
        return from.slerp(to, eased, dest);
    }

    /** Whether the drawing has reached the simulation by {@code time} — nothing left to blend. */
    public boolean isSettled(float time) {
        return time >= start + length;
    }

    /** Whether both where the frame is and where it is going are the world's own. */
    public boolean isWorldFrame(float time) {
        return isSettled(time) && MovementUtils.isWorldUp(up);
    }

    /** The angle of the rotation between two frames, radians, the short way round. */
    private static float angleBetween(Quaternionf a, Quaternionf b) {
        float dot = Math.abs(a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w);
        return 2f * (float) Math.acos(Math.min(1f, dot));
    }
}
