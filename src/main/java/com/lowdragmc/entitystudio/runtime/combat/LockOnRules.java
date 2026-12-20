package com.lowdragmc.entitystudio.runtime.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The arithmetic of a target lock, apart from any world so a test can drive it: where a view looks at a point, how far
 * a view turns toward it in a frame, which side of the target a body is on, when the mouse was flicked, and where the
 * edge marker points from.
 *
 * <p>Angles are Minecraft's: yaw 0 looks south and grows turning right, pitch is positive looking down.
 */
public final class LockOnRules {

    private LockOnRules() {}

    /** The yaw a view at {@code from} looks at {@code to} with. */
    public static float yawTo(Vec3 from, Vec3 to) {
        return (float) (Mth.atan2(to.z - from.z, to.x - from.x) * Mth.RAD_TO_DEG) - 90f;
    }

    /** The pitch a view at {@code from} looks at {@code to} with, positive down. */
    public static float pitchTo(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return (float) -(Mth.atan2(to.y - from.y, Math.sqrt(dx * dx + dz * dz)) * Mth.RAD_TO_DEG);
    }

    /**
     * How much of the way to its goal a view turns in a frame of {@code seconds}: all of it at a speed of zero or
     * less, else what is left shrinks by {@code e} every {@code 1 / speed} seconds — the same at any frame rate.
     */
    public static float share(float speed, float seconds) {
        return speed <= 0f ? 1f : 1f - (float) Math.exp(-speed * Math.max(0f, seconds));
    }

    /** {@code from} turned {@code share} of the short way round to {@code to}, degrees. */
    public static float turnToward(float from, float to, float share) {
        return from + Mth.wrapDegrees(to - from) * share;
    }

    /**
     * Where a body stands across the view, degrees: how far right of the view's yaw ({@code viewYaw}) the line from
     * the eye to it runs, from -180 to 180.
     */
    public static float across(float viewYaw, Vec3 eye, Vec3 body) {
        return Mth.wrapDegrees(yawTo(eye, body) - viewYaw);
    }

    /**
     * The angle between a view and the line from its eye to a body, degrees, 0 to 180.
     *
     * @param look the view's direction, any length
     */
    public static float offView(Vec3 look, Vec3 eye, Vec3 body) {
        Vec3 toward = body.subtract(eye);
        double lengths = Math.sqrt(toward.lengthSqr() * look.lengthSqr());
        if (lengths < 1e-9) {
            return 0f;
        }
        double cos = Mth.clamp(look.dot(toward) / lengths, -1.0, 1.0);
        return (float) Math.toDegrees(Math.acos(cos));
    }

    /**
     * How strongly a body is passed over when switching to one side: zero is next to the target, more is further
     * round. Across first — the next body over — and up and down a third as much, so of two bodies equally far across
     * the one level with the target wins.
     *
     * @param across    the body's {@link #across} less the target's: negative on the left
     * @param upAndDown the body's pitch less the target's, degrees
     * @param right     the side asked for
     * @return the cost, or NaN for a body not on that side
     */
    public static float switchCost(float across, float upAndDown, boolean right) {
        if (right ? across <= 0f : across >= 0f) {
            return Float.NaN;
        }
        return Math.abs(across) + Math.abs(upAndDown) / 3f;
    }

    /** The steps an edge marker turns in, degrees: a pixel picture turned by any angle shimmers as it turns. */
    public static final float EDGE_STEP = 22.5f;

    /**
     * Where the edge marker goes for a body off the screen, and which way it points: on the edge of the screen less
     * its margins, along the line from the screen's middle toward the body. A body behind the view is pointed at from
     * the bottom half, so "behind" never reads as "up there"; one straight behind, from the bottom.
     *
     * @param dx     which way the body is from the screen's middle, right positive, any length
     * @param dy     the same down
     * @param behind whether the body is behind the view
     * @param into   set to the marker's middle in GUI pixels ({@code x}, {@code y}) and the degrees it is turned
     *               clockwise from pointing up ({@code z}, in {@link #EDGE_STEP} steps)
     */
    public static void edge(
            float dx,
            float dy,
            boolean behind,
            float width,
            float height,
            float side,
            float top,
            float bottom,
            Vector3f into) {
        if (behind) {
            dy = Math.abs(dy);
        }
        if (dx * dx + dy * dy < 1e-12f) {
            dx = 0f;
            dy = 1f;
        }
        float middleX = width / 2f;
        float middleY = height / 2f;
        float left = Math.min(side, middleX);
        float right = Math.max(width - side, middleX);
        float up = Math.min(top, middleY);
        float down = Math.max(height - bottom, middleY);
        float reach = Float.MAX_VALUE;
        if (dx > 0f) {
            reach = (right - middleX) / dx;
        } else if (dx < 0f) {
            reach = (left - middleX) / dx;
        }
        if (dy > 0f) {
            reach = Math.min(reach, (down - middleY) / dy);
        } else if (dy < 0f) {
            reach = Math.min(reach, (up - middleY) / dy);
        }
        float degrees = (float) Math.toDegrees(Math.atan2(dx, -dy));
        into.set(
                middleX + dx * reach,
                middleY + dy * reach,
                Mth.wrapDegrees(Math.round(degrees / EDGE_STEP) * EDGE_STEP));
    }

    /**
     * Turns the mouse's sideways motion into switches: what it asks the view to turn is added up, the sum fading over
     * {@link #FADE} seconds so a slow drift never reaches the threshold, and one switch is made when it does, the sum
     * then starting again and nothing more made for {@link #COOLDOWN} seconds.
     */
    public static final class Flick {

        /** Seconds over which what the mouse asked fades by {@code e}. */
        public static final float FADE = 0.15f;
        /** Seconds after a switch before the mouse may make another. */
        public static final float COOLDOWN = 0.3f;

        private float sum;
        private float cooldown;

        /**
         * One frame's mouse.
         *
         * @param degrees   how far it asked the view to turn right this frame (negative for left)
         * @param seconds   the frame's length
         * @param threshold degrees a flick must add up to
         * @return -1 for a switch left, 1 for right, 0 for none
         */
        public int feed(float degrees, float seconds, float threshold) {
            sum = sum * (float) Math.exp(-Math.max(0f, seconds) / FADE) + degrees;
            if (cooldown > 0f) {
                cooldown -= seconds;
                sum = 0f;
                return 0;
            }
            if (threshold <= 0f || Math.abs(sum) < threshold) {
                return 0;
            }
            int side = sum > 0f ? 1 : -1;
            sum = 0f;
            cooldown = COOLDOWN;
            return side;
        }

        public void reset() {
            sum = 0f;
            cooldown = 0f;
        }
    }
}
