package com.lowdragmc.entitystudio.client.runtime;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/**
 * How far a body drawn by Minecraft is tilted, as a whole: a lean, which a blow knocks it into, and a roll onto its
 * side. Each goes to where it is wanted as a critically damped spring, worked out exactly for any step, so it looks the
 * same at any frame rate and after a while out of view.
 *
 * <p>Everything is in the body's own frame, so it turns with the body.
 */
final class BodyTilt {

    private static final float LEAN_SPEED = 12.5f;
    private static final float ROLL_SPEED = 10f;

    /** Radians no pushing gets a body past. */
    private static final float MOST_LEAN = 25f * Mth.DEG_TO_RAD;

    /** Radians, and radians a second, that cannot be seen. */
    private static final float NOTHING = 0.002f;

    private final Spring ahead = new Spring(LEAN_SPEED);
    private final Spring right = new Spring(LEAN_SPEED);
    private final Spring roll = new Spring(ROLL_SPEED);

    /** Knocks it {@code radians} towards {@code ahead, right}, a unit vector, from where it is and back. */
    void push(float ahead, float right, float radians) {
        // what a spring at rest is sent off at to get that far
        float speed = radians * LEAN_SPEED * (float) Math.E;
        this.ahead.speed += ahead * speed;
        this.right.speed += right * speed;
    }

    /** Where it comes to rest: leant towards {@code ahead, right}, their length the angle, and rolled; radians. */
    void rest(float ahead, float right, float roll) {
        this.ahead.target = ahead;
        this.right.target = right;
        this.roll.target = roll;
    }

    void step(float seconds) {
        ahead.step(seconds);
        right.step(seconds);
        roll.step(seconds);
    }

    /** Whether it stands upright and is staying so. */
    boolean isUpright() {
        return ahead.isDone() && right.isDone() && roll.isDone();
    }

    float leanAhead() {
        return ahead.at;
    }

    float leanRight() {
        return right.at;
    }

    float roll() {
        return roll.at;
    }

    /**
     * The turn about the body's feet, for one facing {@code yaw} degrees.
     *
     * @param share how much of it, 1 for all
     */
    Quaternionf turn(float yaw, float share, Quaternionf dest) {
        float sin = Mth.sin(yaw * Mth.DEG_TO_RAD);
        float cos = Mth.cos(yaw * Mth.DEG_TO_RAD);
        dest.identity();
        float lean = Mth.sqrt(ahead.at * ahead.at + right.at * right.at);
        if (lean > 1e-5f) {
            float x = (-sin * ahead.at - cos * right.at) / lean;
            float z = (cos * ahead.at - sin * right.at) / lean;
            // one that lies on the ground is not leant into it
            float standing = Math.max(0f, Mth.cos(roll.at * share));
            dest.rotateAxis(Math.min(lean, MOST_LEAN) * share * standing, z, 0f, -x);
        }
        // the way Minecraft's dead fall over
        return dest.rotateAxis(roll.at * share, sin, 0f, -cos);
    }

    /** How far a body so rolled, its box that wide and high, has to be lifted to lie on the ground and not in it. */
    float lift(float width, float height, float share) {
        float angle = roll.at * share;
        // the box of one on four legs is as wide as it is long
        float across = Math.min(width, height / 2f);
        return across / 2f * Math.abs(Mth.sin(angle)) + height * Math.max(0f, -Mth.cos(angle));
    }

    private static final class Spring {
        private final float rate;
        private float at;
        private float speed;
        private float target;

        Spring(float rate) {
            this.rate = rate;
        }

        void step(float seconds) {
            float from = at - target;
            float pull = speed + rate * from;
            float left = (float) Math.exp(-rate * seconds);
            at = target + (from + pull * seconds) * left;
            speed = (pull - rate * (from + pull * seconds)) * left;
        }

        boolean isDone() {
            return target == 0f && Math.abs(at) < NOTHING && Math.abs(speed) < NOTHING * rate;
        }
    }
}
