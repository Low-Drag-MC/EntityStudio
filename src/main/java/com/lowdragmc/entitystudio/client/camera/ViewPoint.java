package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import net.minecraft.client.Camera;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Where the camera goes this frame: Unreal's {@code FMinimalViewInfo}, what its {@code APlayerCameraManager} calls the
 * POV. The whole rig, placed once ({@link CameraComponent#view}), for the seams Minecraft asks for the camera at, in
 * this order:
 *
 * <ul>
 *   <li>{@code ViewportEvent.ComputeCameraAngles}, first in {@code Camera.setup}, takes {@link #yaw} {@link #pitch}
 *       {@link #roll}, and is where this is computed;
 *   <li>{@code CameraMixin} on {@code setPosition}, in {@code Camera.setup}, takes {@link #x} {@link #y} {@link #z};
 *   <li>{@code CameraMixin} on the pull-back and the turn-round, after that, takes {@link #armPlaced}: an arm of ours
 *       reached back already, so vanilla's is skipped; with no arm they run, and third person is vanilla's;
 *   <li>{@code ViewportEvent.ComputeFov}, in {@code GameRenderer.getFov} after setup, takes {@link #fov} for the
 *       level and {@link #firstPersonFov} for the hands' own pass.
 * </ul>
 *
 * <p>The arm is placed here rather than left to vanilla's {@code move(-zoom, dy, dx)}: that pulls back along the lens,
 * and a lens tilted on the end of an arm does not look along the arm.
 *
 * <p>"Is this still current" is answered by identity with the {@link Camera} it was computed for. Every setup of the
 * main camera either computes a fresh view point or {@linkplain #invalidate() clears} it, so a stamp that matches is
 * necessarily this setup's; a GUI camera matches nothing and falls through to vanilla everywhere.
 */
public final class ViewPoint {

    @Nullable
    private Camera setupFor;

    private final CameraView view = new CameraView();
    private final Vector3f angles = new Vector3f();
    private boolean armPlaced;
    private float firstPersonFov;

    /**
     * Places the rig for {@code viewer} and keeps what vanilla needs from it.
     *
     * @param arm     the arm the camera hangs off ({@code CameraComponent.arm}), or null
     * @param vanilla the camera being set up, kept as the freshness stamp
     */
    void computeFrom(CameraComponent camera, @Nullable SpringArmComponent arm, Camera vanilla, CameraViewer viewer) {
        camera.view(viewer, view);
        armPlaced = arm != null;
        firstPersonFov = camera.firstPersonFov;
        // vanilla builds its rotation from three angles and CameraMixin turns it by the body's frame
        // afterwards, so the angles are the lens with that frame taken back off
        CameraView.lensAngles(view.rotation, viewer.frame, angles);
        this.setupFor = vanilla;
    }

    /** There is no camera component in charge; every seam must leave vanilla alone. */
    void invalidate() {
        this.setupFor = null;
    }

    /** Whether this holds something computed for {@code vanilla}'s current setup. */
    boolean isFor(@Nullable Camera vanilla) {
        return vanilla != null && this.setupFor == vanilla;
    }

    public float yaw() {
        return angles.x;
    }

    public float pitch() {
        return angles.y;
    }

    public float roll() {
        return angles.z;
    }

    public double x() {
        return view.position.x;
    }

    public double y() {
        return view.position.y;
    }

    public double z() {
        return view.position.z;
    }

    /** Degrees, or 0 to leave the player's own field of view alone. */
    public float fov() {
        return view.fov;
    }

    /** The whole view the rig was placed at: its lens's focus, beside what the accessors here hand out. */
    public CameraView view() {
        return view;
    }

    /** The shape the picture is held to, width over height, or 0 for the window's own. */
    public float aspect() {
        return view.aspect;
    }

    /** The hands' pass: degrees, or 0 to leave Minecraft's 70 alone. */
    public float firstPersonFov() {
        return firstPersonFov;
    }

    /**
     * Whether the camera hangs off an arm, which reached back already — so vanilla's own turn-round
     * and pull-back are skipped. A camera with no arm is left to them: its third person is vanilla's.
     */
    public boolean armPlaced() {
        return armPlaced;
    }
}
