package com.lowdragmc.entitystudio.runtime.ability.target;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * A camera kept in the look's frame: the frame's forward is Minecraft's own look, a camera made local and placed back
 * lands where it was, and a shoulder camera turns with the view — so the server, applying it to its own look, puts it
 * where the client's crosshair is.
 */
class PlayerViewPointsTest {

    private static final double EPS = 1e-5;

    /** {@code Entity.calculateViewVector}, transcribed — its sine table is good to about 1e-4. */
    private static Vec3 minecraftLook(float yaw, float pitch) {
        float f = pitch * Mth.DEG_TO_RAD;
        float g = -yaw * Mth.DEG_TO_RAD;
        float h = Mth.cos(g);
        float i = Mth.sin(g);
        float j = Mth.cos(f);
        float k = Mth.sin(f);
        return new Vec3(i * j, -k, h * j);
    }

    private static void assertNear(Vec3 expected, Vec3 actual, String what) {
        assertEquals(0.0, expected.distanceTo(actual), EPS, what + ": " + expected + " vs " + actual);
    }

    @Test
    void withNoCameraTheViewIsTheLookFromTheEyes() {
        Vec3 eyes = new Vec3(3, 70, -5);
        for (float[] angles : new float[][] {{0, 0}, {90, 0}, {-135, 30}, {200, -60}}) {
            var view = PlayerViewPoints.at(eyes, angles[0], angles[1], null);
            assertNear(eyes, view.origin(), "from the eyes");
            Vec3 look = minecraftLook(angles[0], angles[1]);
            assertEquals(0.0, look.distanceTo(view.direction()), 1e-4, "along Minecraft's look: " + look);
        }
    }

    @Test
    void aCameraMadeLocalAndPlacedBackIsWhereItWas() {
        Vec3 eyes = new Vec3(10.5, 64.6, -2.25);
        float yaw = 37f;
        float pitch = -12f;
        Vec3 camera = new Vec3(12, 66, -6);
        Vec3 facing = new Vec3(0.2, -0.1, 0.9).normalize();
        PlayerViewPoints.LocalCamera local = PlayerViewPoints.toLocal(eyes, yaw, pitch, camera, facing);
        assertNotNull(local);
        var view = PlayerViewPoints.at(eyes, yaw, pitch, local);
        assertNear(camera, view.origin(), "where it was");
        assertNear(facing, view.direction(), "looking where it looked");
        assertNull(PlayerViewPoints.toLocal(eyes, yaw, pitch, camera, Vec3.ZERO), "looking nowhere is no camera");
    }

    /** Over the right shoulder, three back: turned to look east, the camera is west of the eyes and to their south. */
    @Test
    void aShoulderCameraTurnsWithTheView() {
        Vec3 eyes = new Vec3(0, 64, 0);
        // looking south (+z) the right shoulder is west (-x): a block that way, three back
        PlayerViewPoints.LocalCamera local =
                new PlayerViewPoints.LocalCamera(new Vector3f(-1f, 0f, -3f), new Vector3f(0f, 0f, 1f));
        var south = PlayerViewPoints.at(eyes, 0f, 0f, local);
        assertNear(new Vec3(-1, 64, -3), south.origin(), "looking south");
        // yaw -90 looks east (+x): three back is -x, and the right shoulder is south (+z)
        var east = PlayerViewPoints.at(eyes, -90f, 0f, local);
        assertNear(new Vec3(1, 0, 0), east.direction(), "looking east");
        assertNear(new Vec3(-3, 64, 1), east.origin(), "three back from the east, the same shoulder");
    }
}
