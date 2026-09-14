package com.lowdragmc.entitystudio.runtime.script;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * <b>What {@code Get Transform} reads back is what {@code Set Local Rotation} would write.</b>
 *
 * <p>⚠️ The whole reason the read exists is "turn another five degrees": read the angles, add to
 * them, write them back. That only works if the decomposition is the <b>inverse of the writer's
 * composition</b> — the writer builds {@code rotationYXZ(yaw, pitch, roll)}, so the reader must use
 * YXZ and nothing else. Any other order gives three numbers that rebuild a <i>different</i>
 * rotation, and the object then drifts a little on every pass of a loop that is supposed to be
 * exact. This project has already paid for a quaternion↔euler round trip that did not close.
 *
 * <p>Asserted through the <b>quaternion</b> rather than the angles: two euler triples can name one
 * rotation (yaw 180 / pitch 0 is the same as yaw 0 / pitch 180 / roll 180), so comparing the numbers
 * would fail on a representation that is perfectly correct. What has to hold is that re-composing
 * them lands on the same orientation.
 */
class TransformNodeAnglesTest {

    private static final float EPS = 1e-4f;

    /** The writer, exactly as {@code SetLocalRotation} builds it. */
    private static Quaternionf written(float pitchDeg, float yawDeg, float rollDeg) {
        return new Quaternionf().rotationYXZ((float) Math.toRadians(yawDeg),
                (float) Math.toRadians(pitchDeg), (float) Math.toRadians(rollDeg));
    }

    /** The reader, exactly as {@code EsPrefabNodes.degreesOf} does it. */
    private static Vector3f read(Quaternionf rotation) {
        Vector3f radians = new Quaternionf(rotation).normalize().getEulerAnglesYXZ(new Vector3f());
        return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y),
                (float) Math.toDegrees(radians.z));
    }

    private static void closes(float pitch, float yaw, float roll) {
        Quaternionf original = written(pitch, yaw, roll);
        Vector3f angles = read(original);
        Quaternionf again = written(angles.x, angles.y, angles.z);
        // ⚠️ q and -q are the same rotation; compare the angle between them, not the components
        float between = (float) Math.toDegrees(original.difference(again, new Quaternionf()).angle());
        assertEquals(0f, Math.min(between, 360f - between), 0.05f,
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
        closes(89f, 15f, 15f);       // just short of gimbal lock, where YXZ is worst behaved
        closes(-89f, -15f, 200f);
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
