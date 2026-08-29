package com.lowdragmc.entitystudio.core.movement;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>What three angles mean, pinned against Minecraft's own arithmetic.</b>
 *
 * <p>Every assertion here is about a <i>convention</i>, and conventions are the class of thing that
 * is impossible to get wrong on paper and easy to get wrong in code: a mirrored yaw walks correctly
 * and animates backwards, a flipped roll banks into the turn instead of out of it, and neither
 * throws, logs, or fails any test that only measures where a body ended up.
 *
 * <p>So the forward vector is checked against a <b>transcription of
 * {@code Entity.calculateViewVector}</b> rather than against numbers typed out here. Vanilla is the
 * authority on what {@code yRot} and {@code xRot} mean, and a copy of it that agrees for the eight
 * cases somebody thought of is not the same thing as one that agrees.
 */
class OrientationTest {

    /**
     * {@code Entity.calculateViewVector}, 21.1, term for term.
     *
     * <pre>{@code
     * float f = xRot * ((float)Math.PI / 180F);
     * float f1 = -yRot * ((float)Math.PI / 180F);
     * float f2 = Mth.cos(f1); float f3 = Mth.sin(f1);
     * float f4 = Mth.cos(f);  float f5 = Mth.sin(f);
     * return new Vec3(f3 * f4, -f5, f2 * f4);
     * }</pre>
     */
    private static Vector3f vanillaLook(float yaw, float pitch) {
        double f = Math.toRadians(pitch);
        double f1 = Math.toRadians(-yaw);
        return new Vector3f((float) (Math.sin(f1) * Math.cos(f)),
                (float) -Math.sin(f),
                (float) (Math.cos(f1) * Math.cos(f)));
    }

    private static void assertClose(Vector3f expected, Vector3f actual, String what) {
        assertEquals(expected.x, actual.x, 1e-4f, what + " x");
        assertEquals(expected.y, actual.y, 1e-4f, what + " y");
        assertEquals(expected.z, actual.z, 1e-4f, what + " z");
    }

    /** The identity basis, spelled out, because "left is +X" is the one people do not believe. */
    @Test
    void atRestABodyFacesPositiveZWithItsLeftHandEast() {
        Vector3f forward = Orientation.forward(0f, 0f, new Vector3f());
        assertClose(new Vector3f(0f, 0f, 1f), forward, "forward");

        Vector3f up = Orientation.up(0f, 0f, 0f, new Vector3f());
        assertClose(new Vector3f(0f, 1f, 0f), up, "up");

        Vector3f right = Orientation.right(0f, 0f, 0f, new Vector3f());
        assertClose(new Vector3f(-1f, 0f, 0f), right,
                "facing south, east (+X) is on your LEFT — which is why MoveIntent's strafe sits "
                        + "where vanilla's xxa does and why LocalPlayer calls it leftImpulse");
    }

    /** And the forward vector agrees with vanilla's, everywhere, not just on the axes. */
    @Test
    void theForwardVectorIsVanillasLookVector() {
        float[] yaws = {0f, 45f, 90f, 137.5f, 180f, -37f, -90f, -179.9f};
        float[] pitches = {0f, 30f, -30f, 89f, -89f};
        for (float yaw : yaws) {
            for (float pitch : pitches) {
                assertClose(vanillaLook(yaw, pitch), Orientation.forward(yaw, pitch, new Vector3f()),
                        "yaw " + yaw + " pitch " + pitch);
            }
        }
    }

    /**
     * The quaternion and the vectors are the same rotation, or one of them is decoration.
     *
     * <p>Two ways to ask the same question exist because a renderer wants a rotation and a solver
     * wants a direction. Nothing forces them to agree except this.
     */
    @Test
    void theQuaternionAgreesWithTheVectors() {
        float[][] poses = {{0f, 0f, 0f}, {35f, 12f, -20f}, {-140f, -45f, 90f}, {179f, 60f, 179f}};
        for (float[] pose : poses) {
            Quaternionf rotation = Orientation.toQuaternion(pose[0], pose[1], pose[2], new Quaternionf());
            String what = "yaw " + pose[0] + " pitch " + pose[1] + " roll " + pose[2];

            assertClose(Orientation.forward(pose[0], pose[1], new Vector3f()),
                    rotation.transform(new Vector3f(0f, 0f, 1f)), what + " forward");
            assertClose(Orientation.up(pose[0], pose[1], pose[2], new Vector3f()),
                    rotation.transform(new Vector3f(0f, 1f, 0f)), what + " up");
            assertClose(Orientation.right(pose[0], pose[1], pose[2], new Vector3f()),
                    rotation.transform(new Vector3f(-1f, 0f, 0f)), what + " right");
        }
    }

    /**
     * <b>Rolling cannot change where a body is pointing.</b>
     *
     * <p>The property that says the composition order is right. Get it wrong — roll before pitch, or
     * roll about a world axis instead of the body's own — and a banked dragon slowly changes heading
     * without anything asking it to, which reads as a movement bug.
     */
    @Test
    void rollDoesNotMoveTheForwardAxis() {
        for (float roll : new float[]{0f, 30f, 90f, -170f, 179f}) {
            Quaternionf rotation = Orientation.toQuaternion(50f, 20f, roll, new Quaternionf());
            assertClose(Orientation.forward(50f, 20f, new Vector3f()),
                    rotation.transform(new Vector3f(0f, 0f, 1f)), "roll " + roll);
        }
    }

    /** Positive roll banks right side down — the aircraft convention, and a dragon leaning into a turn. */
    @Test
    void positiveRollPutsTheRightSideDown() {
        Vector3f right = Orientation.right(0f, 0f, 30f, new Vector3f());
        assertTrue(right.y < -0.1f, "a positive roll must lower the right side, got " + right);

        Vector3f left = Orientation.right(0f, 0f, -30f, new Vector3f());
        assertTrue(left.y > 0.1f, "and a negative one must raise it, got " + left);

        Vector3f up = Orientation.up(0f, 0f, 30f, new Vector3f());
        assertTrue(up.y > 0.8f, "30 degrees of bank is a lean, not an inversion");
    }

    /** Positive pitch is nose down, which is {@code xRot}'s convention and not the intuitive one. */
    @Test
    void positivePitchLooksDown() {
        assertTrue(Orientation.forward(0f, 45f, new Vector3f()).y < 0f);
        assertTrue(Orientation.forward(0f, -45f, new Vector3f()).y > 0f);
    }

    /** {@link Orientation#yawOf} is the inverse of the horizontal part of {@link Orientation#forward}. */
    @Test
    void yawOfInvertsForward() {
        for (float yaw : new float[]{0f, 45f, 90f, 137.5f, -37f, -90f, -179.9f}) {
            Vector3f forward = Orientation.forward(yaw, 0f, new Vector3f());
            assertEquals(yaw, Orientation.yawOf(forward.x, forward.z), 1e-3f);
        }
    }

    /**
     * The same relation {@code MoveIntent.worldPush} builds.
     *
     * <p>These two are the only places a yaw becomes a direction, they are inverses, and they are in
     * different classes — so this is the assertion that keeps them from drifting apart. An earlier
     * version of {@code worldPush} negated both strafe terms, which walks forward correctly and
     * strafes the wrong way; nothing about that is visible in a straight line.
     */
    @Test
    void aPushAlongTheBodyIsTheBodysOwnYaw() {
        for (float yaw : new float[]{0f, 30f, 120f, -95f}) {
            CharacterIntentBlock asked = new CharacterIntentBlock();
            asked.forward = 1f;
            asked.yaw = yaw;
            Vector3f push = asked.worldPush(new Vector3f());
            assertEquals(yaw, Orientation.yawOf(push.x, push.z), 1e-3f,
                    "walking straight forward goes where the body is pointing");
        }
    }
}
