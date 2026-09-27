package com.lowdragmc.entitystudio.runtime.camera;

import net.minecraft.client.Camera;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>The camera rig is built with Minecraft's own arithmetic.</b>
 *
 * <p>{@link SpringArmComponent#place} and {@link CameraComponent#view} are what the game places the
 * camera with and what the editor draws and looks through, and they transcribe two pieces of
 * {@code Camera}: how three angles become a lens ({@code setRotation}) and how an arm moves the lens
 * off the pivot ({@code move}). A transcription that drifts puts the camera somewhere vanilla's is
 * not — and the gizmo with it — so these hold it to the vanilla methods themselves rather than to a
 * restatement of them.
 *
 * <p>⚠️ This is the arithmetic only. That the game's camera really is placed this way — through
 * {@code ESCameraDriver}, {@code ViewPoint} and {@code CameraMixin} — is {@code es_camera}'s to say,
 * and that the lens hangs off the arm's end in a real tree is {@code CameraAimGameTest}'s.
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
     * ⭐ And back: the three angles a lens composed from matrices hands vanilla's own
     * {@code setRotation} build that same lens — which is how the driver gives the game a camera it
     * placed itself. Compared as lenses, because two sets of angles can name one rotation.
     */
    @Test
    void aLensGoesBackIntoTheAnglesThatBuildIt() {
        for (float[] a : ANGLES) {
            Quaternionf lens = CameraView.lensRotation(a[0], a[1], a[2], new Quaternionf());
            Vector3f angles = CameraView.lensAngles(lens, new Vector3f());

            VanillaCamera vanilla = new VanillaCamera();
            vanilla.aim(angles.x, angles.y, angles.z);

            String at = "yaw " + a[0] + ", pitch " + a[1] + ", roll " + a[2] + " -> " + angles;
            assertClose(lens.transform(new Vector3f(0f, 0f, -1f)), vanilla.getLookVector(), "forward at " + at);
            assertClose(lens.transform(new Vector3f(0f, 1f, 0f)), vanilla.getUpVector(), "up at " + at);
        }
    }

    /**
     * ⭐⭐ The arm ends where {@code Camera.setup} would put a lens: on the pivot, then back along the
     * aim and across by the socket offset — {@code move(-arm, dy, dx)}, the one call vanilla makes
     * for its own arm, scaled by the body the way vanilla scales it.
     */
    @Test
    void theArmEndsWhereMinecraftMovesALens() {
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = 3f;
        arm.socketOffset.set(0.7f, 0.4f, 0f);

        for (float[] a : ANGLES) {
            CameraViewer viewer = new CameraViewer().eyes(1.0, 2.0, 3.0).view(a[0], a[1]);
            viewer.armScale = 1.5f;
            CameraView placed = arm.place(viewer, new CameraView());

            VanillaCamera vanilla = new VanillaCamera();
            // the arm follows the view, which has no roll
            vanilla.aim(a[0], a[1], 0f);
            vanilla.place(1, 2, 3);
            vanilla.arm(-arm.targetArmLength * 1.5f, arm.socketOffset.y, arm.socketOffset.x);

            String at = "yaw " + a[0] + ", pitch " + a[1];
            assertClose(vanilla.getPosition().toVector3f(), placed.position, "end at " + at);
            assertClose(new Vector3f(1f, 2f, 3f), placed.pivot, "pivot at " + at);
            assertClose(vanilla.getLookVector(), placed.forward(new Vector3f()), "aim at " + at);
        }
    }

    /** ⭐ Third person from the front turns the arm round, as vanilla turns its own camera round. */
    @Test
    void theFrontViewTurnsTheArmRound() {
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = 4f;
        CameraViewer viewer = new CameraViewer().eyes(0.0, 0.0, 0.0).view(30f, 20f);
        viewer.reversed = true;

        CameraView placed = arm.place(viewer, new CameraView());

        VanillaCamera vanilla = new VanillaCamera();
        vanilla.aim(30f + 180f, -20f, 0f);
        vanilla.arm(-4f, 0f, 0f);
        assertClose(vanilla.getPosition().toVector3f(), placed.position, "in front of the eyes");
        assertClose(vanilla.getLookVector(), placed.forward(new Vector3f()), "looking back at them");
    }

    /** First person folds the arm: the end is on the pivot, and the socket offset goes with it. */
    @Test
    void firstPersonFoldsTheArm() {
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = 3f;
        arm.socketOffset.set(0.7f, 0f, 0f);
        CameraViewer viewer = new CameraViewer().eyes(1.0, 2.0, 3.0).view(40f, 10f);
        viewer.detached = false;

        CameraView placed = arm.place(viewer, new CameraView());

        assertTrue(placed.pivot.distance(placed.position) < 1e-6, "the end is on the pivot");
        assertTrue(placed.pivot.distance(1.0, 2.0, 3.0) < 1e-6, "and the pivot is the eyes");
    }

    /**
     * ⭐ The arm stops where the sweep says something is in the way, along the same line — Unreal's
     * {@code bDoCollisionTest}; and not at all when it is off.
     */
    @Test
    void theArmStopsWhereTheSweepSaysSomethingIsInTheWay() {
        SpringArmComponent arm = new SpringArmComponent();
        arm.targetArmLength = 4f;
        CameraViewer viewer = new CameraViewer().eyes(0.0, 0.0, 0.0).view(0f, 0f);
        viewer.sweep = (from, to) -> 1.5;

        CameraView blocked = arm.place(viewer, new CameraView());
        assertEquals(1.5, blocked.pivot.distance(blocked.position), 1e-6, "an arm a block and a half long");

        arm.doCollisionTest = false;
        CameraView through = arm.place(viewer, new CameraView());
        assertEquals(4.0, through.pivot.distance(through.position), 1e-6, "the whole arm, test switched off");
    }

    /**
     * A camera with no arm, in first person, is at the eyes, looking where the view does, tipped by its
     * roll about its own forward — the lens vanilla builds for the same three angles.
     */
    @Test
    void aCameraWithNoArmInFirstPersonIsTheEyesRolled() {
        CameraComponent camera = new CameraComponent();
        camera.roll = 12f;

        for (float[] a : ANGLES) {
            CameraViewer viewer = new CameraViewer().eyes(1.0, 2.0, 3.0).view(a[0], a[1]);
            viewer.detached = false;
            CameraView view = camera.view(viewer, new CameraView());

            VanillaCamera vanilla = new VanillaCamera();
            vanilla.aim(a[0], a[1], camera.roll);

            String at = "yaw " + a[0] + ", pitch " + a[1];
            assertTrue(view.position.distance(1.0, 2.0, 3.0) < 1e-6, "at the eyes, at " + at);
            assertClose(vanilla.getLookVector(), view.forward(new Vector3f()), "forward at " + at);
            assertClose(vanilla.getUpVector(), view.up(new Vector3f()), "up at " + at);
        }
    }

    /**
     * ⭐⭐ <b>A camera with no arm, in third person, is vanilla's third person</b> — {@code Camera.setup}
     * line for line: the lens set from the angles, put on the eyes, then back along it by four blocks
     * times the body's scale. No arm authored means the player's F5 is left as it was.
     */
    @Test
    void aCameraWithNoArmInThirdPersonIsVanillas() {
        CameraComponent camera = new CameraComponent();
        camera.roll = 12f;

        for (float[] a : ANGLES) {
            CameraViewer viewer = new CameraViewer().eyes(1.0, 2.0, 3.0).view(a[0], a[1]);
            viewer.armScale = 1.5f;
            CameraView view = camera.view(viewer, new CameraView());

            VanillaCamera vanilla = new VanillaCamera();
            vanilla.aim(a[0], a[1], camera.roll);
            vanilla.place(1, 2, 3);
            vanilla.arm(-CameraComponent.VANILLA_ARM_LENGTH * 1.5f, 0f, 0f);

            String at = "yaw " + a[0] + ", pitch " + a[1];
            assertClose(vanilla.getPosition().toVector3f(), view.position, "lens at " + at);
            assertClose(vanilla.getLookVector(), view.forward(new Vector3f()), "forward at " + at);
            assertClose(vanilla.getUpVector(), view.up(new Vector3f()), "up at " + at);
        }
    }

    /**
     * ⭐ And from the front: vanilla's turn-round ({@code setRotation(yRot + 180, -xRot, -roll)} on the
     * angles it was handed), then the same pull-back.
     */
    @Test
    void aCameraWithNoArmFromTheFrontIsVanillas() {
        CameraComponent camera = new CameraComponent();
        camera.roll = 12f;

        for (float[] a : ANGLES) {
            CameraViewer viewer = new CameraViewer().eyes(1.0, 2.0, 3.0).view(a[0], a[1]);
            viewer.reversed = true;
            CameraView view = camera.view(viewer, new CameraView());

            VanillaCamera vanilla = new VanillaCamera();
            vanilla.aim(a[0], a[1], camera.roll);
            vanilla.place(1, 2, 3);
            vanilla.aim(vanilla.getYRot() + 180f, -vanilla.getXRot(), -vanilla.getRoll());
            vanilla.arm(-CameraComponent.VANILLA_ARM_LENGTH, 0f, 0f);

            String at = "yaw " + a[0] + ", pitch " + a[1];
            assertClose(vanilla.getPosition().toVector3f(), view.position, "lens at " + at);
            assertClose(vanilla.getLookVector(), view.forward(new Vector3f()), "forward at " + at);
            assertClose(vanilla.getUpVector(), view.up(new Vector3f()), "up at " + at);
        }
    }

    /**
     * ⚠️ …except where vanilla is about to do it itself: the game leaves the lens on the eyes and lets
     * {@code Camera.setup} pull it back, so the distance event still fires. Pulling back here too would
     * put the camera eight blocks out.
     */
    @Test
    void theGameLeavesTheArmLessPullBackToVanilla() {
        CameraComponent camera = new CameraComponent();
        CameraViewer viewer = new CameraViewer().eyes(1.0, 2.0, 3.0).view(30f, 10f);
        viewer.vanillaPullsBack = true;

        CameraView view = camera.view(viewer, new CameraView());

        assertTrue(view.position.distance(1.0, 2.0, 3.0) < 1e-6, "left on the eyes for vanilla to move");
    }

    private static void assertClose(Vector3f expected, Vector3f actual, String what) {
        assertEquals(0f, expected.distance(actual), 1e-4f, what + ": expected " + expected + ", got " + actual);
    }

    private static void assertClose(Vector3f expected, Vector3d actual, String what) {
        assertClose(expected, new Vector3f((float) actual.x, (float) actual.y, (float) actual.z), what);
    }
}
