package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Angles have to survive a trip through a quaternion.
 *
 * <p>{@link Orientation#yawPitchRollOf} is the inverse of {@link Orientation#toQuaternion}, and the only thing worth
 * asserting about an inverse is that it is one. The failure is quiet: a value an author typed comes back a few
 * degrees off, or with its sign flipped, and they see a camera pointing somewhere they did not aim it.
 *
 * <p>This has bitten the project before: reading Euler angles off a quaternion answers in the library's order and
 * signs rather than this class's convention, and reconciling the two by trying things is how the value gets lost.
 */
class OrientationTest {

    private static Vector3f roundTrip(float yaw, float pitch, float roll) {
        Quaternionf q = Orientation.toQuaternion(yaw, pitch, roll, new Quaternionf());
        return Orientation.yawPitchRollOf(q, new Vector3f());
    }

    private static void assertAngle(float expected, float actual, String what) {
        float difference = Math.abs(Mth.wrapDegrees(expected - actual));
        assertTrue(difference < 0.01f, what + ": expected " + expected + " but got " + actual);
    }

    @ParameterizedTest
    @DisplayName("every combination comes back as itself")
    @CsvSource({
        "0, 0, 0",
        "90, 0, 0",
        "-90, 0, 0",
        "179, 0, 0",
        "0, 45, 0",
        "0, -45, 0",
        "0, 0, 30",
        "0, 0, -30",
        "45, 20, 10",
        "-120, -35, 60",
        "170, 80, -170",
    })
    void anglesSurviveTheRoundTrip(float yaw, float pitch, float roll) {
        Vector3f back = roundTrip(yaw, pitch, roll);

        assertAngle(yaw, back.x, "yaw");
        assertAngle(pitch, back.y, "pitch");
        assertAngle(roll, back.z, "roll");
    }

    /**
     * The three are not interchangeable, which a round trip alone would not notice: an inverse
     * that returned {@code (roll, pitch, yaw)} round-trips perfectly against a
     * {@code toQuaternion} that read them in the same wrong order.
     */
    @Test
    @DisplayName("and they come back in the right order")
    void theAnglesAreNotSwapped() {
        Vector3f back = roundTrip(10f, 20f, 30f);

        assertAngle(10f, back.x, "yaw is first");
        assertAngle(20f, back.y, "pitch is second");
        assertAngle(30f, back.z, "roll is third");
    }

    /**
     * Straight up is where yaw and roll stop being distinguishable — they turn about the same
     * axis — so the split is arbitrary and the only thing worth asserting is that the direction
     * still comes back. A version that returned NaN here would pass every case above.
     */
    @Test
    @DisplayName("looking straight up still answers, and still points up")
    void thePolesDoNotProduceNonsense() {
        Vector3f back = roundTrip(0f, 90f, 0f);

        assertAngle(90f, back.y, "pitch");
        assertTrue(
                Float.isFinite(back.x) && Float.isFinite(back.z),
                "yaw and roll must be numbers even where they describe the same turn: " + back);
        // and the direction it names is the one that went in
        Vector3f forward = Orientation.forward(back.x, back.y, new Vector3f());
        assertEquals(-1f, forward.y, 1e-3f, "still pointing straight up");
    }

    /**
     * A rotation as ES hands them out (doc 84) has its front, −Z, where the body looks, and its right, +X, on the
     * body's right; the identity faces north. Its angles come back through {@link Orientation#yawPitchRollOfRotation}.
     */
    @ParameterizedTest
    @DisplayName("a rotation's front is where the body at those angles looks")
    @CsvSource({"0, 0, 0", "90, 0, 0", "-90, 30, 0", "180, -45, 0", "37, 12, 25", "-120, 80, -60"})
    void aRotationsFrontIsWhereTheBodyLooks(float yaw, float pitch, float roll) {
        Quaternionf rotation = Orientation.toRotation(yaw, pitch, roll, new Quaternionf());
        Vector3f front = rotation.transform(new Vector3f(0f, 0f, -1f));
        Vector3f looks = Orientation.forward(yaw, pitch, new Vector3f());
        assertTrue(front.distance(looks) < 1e-4f, "front " + front + ", looks " + looks);
        Vector3f bodyLeft =
                Orientation.toQuaternion(yaw, pitch, roll, new Quaternionf()).transform(new Vector3f(1f, 0f, 0f));
        Vector3f right = rotation.transform(new Vector3f(1f, 0f, 0f));
        assertTrue(right.distance(bodyLeft.negate()) < 1e-4f, "right " + right + ", the body's left " + bodyLeft);
        Vector3f back = Orientation.yawPitchRollOfRotation(rotation, new Vector3f());
        assertAngle(yaw, back.x, "yaw");
        assertAngle(pitch, back.y, "pitch");
        assertAngle(roll, back.z, "roll");
        Quaternionf body = Orientation.asBody(rotation, new Quaternionf());
        assertTrue(
                Orientation.asRotation(body, new Quaternionf()).equals(rotation, 1e-6f),
                "asRotation undoes asBody: " + rotation);
    }

    /**
     * A rotation's yaw in degrees ({@code ESTransform.fromDegrees}: Y, then X, then Z) names where its front points
     * along the ground, whatever its pitch and roll, and {@link Orientation#bodyYawOf} turns it into the body yaw
     * that faces there; {@link Orientation#rotationYawOf} goes back, and is a level body's rotation's own yaw.
     */
    @ParameterizedTest
    @DisplayName("a rotation's yaw is where its front points along the ground")
    @CsvSource({"0, 0, 0", "0, 90, 0", "30, -45, 10", "-60, 135, -80", "10, 180, 0", "0, -170, 45"})
    void aRotationsYawIsWhereItsFrontPointsAlongTheGround(float pitch, float yaw, float roll) {
        Quaternionf rotation = new Quaternionf()
                .rotationYXZ((float) Math.toRadians(yaw), (float) Math.toRadians(pitch), (float) Math.toRadians(roll));
        Vector3f front = rotation.transform(new Vector3f(0f, 0f, -1f));
        float body = Orientation.bodyYawOf(yaw);
        assertAngle(Orientation.yawOf(front.x, front.z), body, "the body yaw facing where the front points");
        assertAngle(body, Orientation.bodyYawOf(new Vector3f(pitch, yaw, roll)), "the rotation as a whole faces so");
        assertAngle(yaw, Orientation.rotationYawOf(body), "and back");
        Vector3f level = Orientation.toRotation(body, 0f, 0f, new Quaternionf()).getEulerAnglesYXZ(new Vector3f());
        assertAngle(yaw, (float) Math.toDegrees(level.y), "a level body at that yaw is turned by it");
    }

    /** Pitched past straight up or down, a rotation's front has turned over: it points half round from its yaw. */
    @ParameterizedTest
    @DisplayName("a rotation pitched over faces half round from its yaw")
    @CsvSource({"120, 30, 0", "-150, -45, 20", "100, 180, -60", "180, 0, 0", "-91, 90, 0"})
    void aRotationPitchedOverFacesHalfRoundFromItsYaw(float pitch, float yaw, float roll) {
        Quaternionf rotation = new Quaternionf()
                .rotationYXZ((float) Math.toRadians(yaw), (float) Math.toRadians(pitch), (float) Math.toRadians(roll));
        Vector3f front = rotation.transform(new Vector3f(0f, 0f, -1f));
        float body = Orientation.bodyYawOf(new Vector3f(pitch, yaw, roll));
        assertAngle(Orientation.yawOf(front.x, front.z), body, "the body yaw facing where the front points");
        assertAngle(Orientation.bodyYawOf(yaw + 180f), body, "half round from its yaw's");
    }

    @Test
    @DisplayName("the identity rotation faces north, a body at yaw 0 faces south")
    void theIdentityFacesNorth() {
        Vector3f front = new Quaternionf().transform(new Vector3f(0f, 0f, -1f));
        assertEquals(-1f, front.z, 1e-6f);
        Vector3f angles = Orientation.yawPitchRollOfRotation(new Quaternionf(), new Vector3f());
        assertAngle(180f, angles.x, "a body facing north is at Minecraft's yaw 180");
        Vector3f south = Orientation.toRotation(0f, 0f, 0f, new Quaternionf()).transform(new Vector3f(0f, 0f, -1f));
        assertEquals(1f, south.z, 1e-6f);
    }
}
