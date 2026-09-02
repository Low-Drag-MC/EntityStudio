package com.lowdragmc.entitystudio.core.movement;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>Angles have to survive a trip through a quaternion.</b>
 *
 * <p>{@link Orientation#yawPitchRollOf} is the inverse of {@link Orientation#toQuaternion}, and the
 * only thing worth asserting about an inverse is that it is one. The failure it exists to stop is
 * quiet: a value an author typed comes back a few degrees off, or with its sign flipped, and what
 * they see is a camera pointing somewhere they did not aim it.
 *
 * <p>⚠️ This project has been bitten by exactly this before — reading Euler angles off a quaternion
 * answers in the library's order and signs rather than in this class's convention, and reconciling
 * the two by trying things is how the value gets lost.
 */
class OrientationTest {

    private static Vector3f roundTrip(float yaw, float pitch, float roll) {
        Quaternionf q = Orientation.toQuaternion(yaw, pitch, roll, new Quaternionf());
        return Orientation.yawPitchRollOf(q, new Vector3f());
    }

    private static void assertAngle(float expected, float actual, String what) {
        float difference = Math.abs(net.minecraft.util.Mth.wrapDegrees(expected - actual));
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
     * ⭐ The three are not interchangeable, which a round trip alone would not notice: an inverse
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
     * ⚠️ Straight up is where yaw and roll stop being distinguishable — they turn about the same
     * axis — so the split is arbitrary and the only thing worth asserting is that the direction
     * still comes back. A version that returned NaN here would pass every case above.
     */
    @Test
    @DisplayName("looking straight up still answers, and still points up")
    void thePolesDoNotProduceNonsense() {
        Vector3f back = roundTrip(0f, 90f, 0f);

        assertAngle(90f, back.y, "pitch");
        assertTrue(Float.isFinite(back.x) && Float.isFinite(back.z),
                "yaw and roll must be numbers even where they describe the same turn: " + back);
        // and the direction it names is the one that went in
        Vector3f forward = Orientation.forward(back.x, back.y, new Vector3f());
        assertEquals(-1f, forward.y, 1e-3f, "still pointing straight up");
    }
}
