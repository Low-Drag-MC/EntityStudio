package com.lowdragmc.entitystudio.runtime.camera;

import net.minecraft.client.Camera;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The editor's camera is built with Minecraft's own arithmetic.</b>
 *
 * <p>{@link FollowCameraComponent#desiredView} is what the editor draws and looks through, and it
 * transcribes two pieces of {@code Camera}: how three angles become a lens ({@code setRotation}) and
 * how the arm moves the lens off the pivot ({@code move}). A transcription that drifts puts the gizmo
 * somewhere the game's camera is not — the very bug it exists to remove — so these hold it to the
 * vanilla methods themselves rather than to a restatement of them.
 *
 * <p>⚠️ This is the arithmetic only. That the game's camera really is composed this way — through
 * {@code ViewPoint}, {@code CameraMixin} and {@code Camera.setup} — is {@code es_camera}'s to say.
 */
class CameraViewTest {

    /** Minecraft's camera with its pose methods reachable — the reference being transcribed. */
    private static final class VanillaCamera extends Camera {
        void aim(float yaw, float pitch, float roll) {
            setRotation(yaw, pitch, roll);
        }

        void place(double x, double y, double z) {
            setPosition(x, y, z);
        }

        void arm(float zoom, float dy, float dx) {
            move(zoom, dy, dx);
        }
    }

    private static final float[][] ANGLES = {
            {0f, 0f, 0f}, {90f, 0f, 0f}, {-135f, 30f, 0f}, {30f, -10f, 12f}, {200f, 75f, -40f}};

    /** ⭐ The lens for the same three angles, looking the same way with the same up. */
    @Test
    void theLensIsTheOneMinecraftBuilds() {
        for (float[] a : ANGLES) {
            VanillaCamera vanilla = new VanillaCamera();
            vanilla.aim(a[0], a[1], a[2]);
            Quaternionf ours = CameraView.lensRotation(a[0], a[1], a[2], new Quaternionf());

            String at = "yaw " + a[0] + ", pitch " + a[1] + ", roll " + a[2];
            assertClose(vanilla.getLookVector(), ours.transform(new Vector3f(0f, 0f, -1f)), "forward at " + at);
            assertClose(vanilla.getUpVector(), ours.transform(new Vector3f(0f, 1f, 0f)), "up at " + at);
        }
    }

    /**
     * ⭐⭐ The lens ends up where {@code Camera.setup} puts it: on the pivot, then back along the arm
     * and across by the shoulder offsets — {@code move(-arm, height, side)}, the one call vanilla
     * makes and {@code CameraMixin} adds the offsets to.
     */
    @Test
    void theLensSitsWhereMinecraftMovesIt() {
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.distance = 3f;
        camera.sideOffset = 0.7f;
        camera.heightOffset = 0.4f;
        camera.roll = 12f;

        for (float[] a : ANGLES) {
            CameraView view = camera.desiredView(1f, 2f, 3f, a[0], a[1], 1f, true, 1.5f, new CameraView());

            VanillaCamera vanilla = new VanillaCamera();
            // no object, so the aim is the view's, which has no roll: the only tilt is the authored one
            vanilla.aim(a[0], a[1], camera.roll);
            vanilla.place(1, 2, 3);
            vanilla.arm(-camera.distance * 1.5f, camera.heightOffset, camera.sideOffset);

            String at = "yaw " + a[0] + ", pitch " + a[1];
            assertClose(vanilla.getPosition().toVector3f(), view.position, "lens at " + at);
            assertClose(new Vector3f(1f, 2f, 3f), view.pivot, "pivot at " + at);
        }
    }

    /** First person has no arm: the lens is on the pivot, and the offsets go with the arm. */
    @Test
    void firstPersonPutsTheLensOnThePivot() {
        FollowCameraComponent camera = new FollowCameraComponent();
        camera.distance = 3f;
        camera.sideOffset = 0.7f;

        CameraView view = camera.desiredView(1f, 2f, 3f, 40f, 10f, 1f, false, 1f, new CameraView());

        assertClose(view.pivot, view.position, "the lens");
        assertTrue(view.pivot.distance(1f, 2f, 3f) < 1e-5f, "and the pivot is the eyes");
    }

    private static void assertClose(Vector3f expected, Vector3f actual, String what) {
        assertEquals(0f, expected.distance(actual), 1e-4f, what + ": expected " + expected + ", got " + actual);
    }
}
