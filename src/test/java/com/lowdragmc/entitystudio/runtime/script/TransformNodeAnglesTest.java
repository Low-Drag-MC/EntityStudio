package com.lowdragmc.entitystudio.runtime.script;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * What {@code Get Local / World Rotation} reads back is what {@code Set Local / World Rotation} would write.
 *
 * <p>The whole reason the read exists is "turn another five degrees": read the angles, add to them, write them back.
 * That only works if the decomposition is the inverse of the writer's composition — the writer builds
 * {@code rotationYXZ(yaw, pitch, roll)}, so the reader must use YXZ and nothing else. Any other order gives three
 * numbers that rebuild a different rotation, and the object then drifts a little on every pass of a loop that is
 * supposed to be exact. This project has already paid for a quaternion↔euler round trip that did not close.
 *
 * <p>Asserted through the quaternion rather than the angles: two euler triples can name one rotation (yaw 180 / pitch
 * 0 is the same as yaw 0 / pitch 180 / roll 180), so comparing the numbers would fail on a representation that is
 * perfectly correct. What has to hold is that re-composing them lands on the same orientation.
 *
 * <p>The writer and the reader themselves — {@link ESTransform#fromDegrees} and {@link ESTransform#degrees} — not a
 * copy of them, which would go on passing whatever became of the real ones.
 */
class TransformNodeAnglesTest {

    private static final float EPS = 1e-4f;

    private static Quaternionf written(float pitchDeg, float yawDeg, float rollDeg) {
        return ESTransform.fromDegrees(new Vector3f(pitchDeg, yawDeg, rollDeg));
    }

    private static Vector3f read(Quaternionf rotation) {
        return ESTransform.degrees(rotation);
    }

    private static void closes(float pitch, float yaw, float roll) {
        Quaternionf original = written(pitch, yaw, roll);
        Vector3f angles = read(original);
        Quaternionf again = written(angles.x, angles.y, angles.z);
        // q and -q are the same rotation; compare the angle between them, not the components
        float between = (float)
                Math.toDegrees(original.difference(again, new Quaternionf()).angle());
        assertEquals(
                0f,
                Math.min(between, 360f - between),
                0.05f,
                "reading (" + pitch + ", " + yaw + ", " + roll + ") back gave " + angles
                        + ", which rebuilds a rotation " + between + "° away");
    }

    @Test
    void everyAngleReadBackRebuildsTheSameRotation() {
        closes(0f, 0f, 0f);
        closes(0f, 90f, 0f);
        closes(30f, 0f, 0f);
        closes(0f, 0f, 45f);
        closes(12f, 34f, 56f);
        closes(-40f, 170f, -100f);
        closes(89f, 15f, 15f); // just short of gimbal lock, where YXZ is worst behaved
        closes(-89f, -15f, 200f);
        closes(90f, 30f, 0f);
        closes(-90f, -150f, 0f);
        closes(90f, 30f, 40f);
        closes(-90f, 10f, -70f);
    }

    /** Straight up or down the heading is all in the yaw, and the roll is none. */
    @Test
    void straightUpOrDownTheHeadingIsTheYaw() {
        Vector3f down = read(written(-90f, -150f, 0f));
        assertEquals(-90f, down.x, EPS, "pitch");
        assertEquals(-150f, down.y, 1e-3f, "yaw");
        assertEquals(0f, down.z, EPS, "roll");
        Vector3f up = read(written(90f, 30f, 40f));
        assertEquals(90f, up.x, EPS, "pitch");
        assertEquals(-10f, up.y, 1e-3f, "yaw: straight up, a roll turns the other way about the same axis");
        assertEquals(0f, up.z, EPS, "roll");
    }

    /** And the common case reads back as the very numbers that were written. */
    @Test
    void anOrdinaryAngleReadsBackAsItself() {
        Vector3f angles = read(written(12f, 34f, 56f));
        assertEquals(12f, angles.x, EPS, "pitch is x");
        assertEquals(34f, angles.y, EPS, "yaw is y");
        assertEquals(56f, angles.z, EPS, "roll is z");
    }
}
