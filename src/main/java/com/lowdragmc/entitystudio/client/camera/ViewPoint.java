package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import net.minecraft.client.Camera;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * <b>Where the camera goes this frame</b> — Unreal's {@code FMinimalViewInfo}, the thing its
 * {@code APlayerCameraManager} calls the POV: the whole rig, placed once
 * ({@link CameraComponent#view}), for the seams Minecraft asks for the camera at.
 *
 * <table>
 *   <tr><th>seam</th><th>when</th><th>takes</th></tr>
 *   <tr><td>{@code ViewportEvent.ComputeCameraAngles}</td><td>{@code Camera.setup:53}</td>
 *       <td>{@link #yaw} {@link #pitch} {@link #roll} — and it is where this is computed</td></tr>
 *   <tr><td>{@code CameraMixin} on {@code setPosition}</td><td>{@code Camera.setup:57}</td>
 *       <td>{@link #x} {@link #y} {@link #z}</td></tr>
 *   <tr><td>{@code CameraMixin} on the pull-back and the turn-round</td><td>{@code Camera.setup:62-68}</td>
 *       <td>{@link #armPlaced}: an arm of ours reached back already, so vanilla's is skipped; with no
 *       arm they run, and third person is vanilla's</td></tr>
 *   <tr><td>{@code ViewportEvent.ComputeFov}</td><td>{@code GameRenderer:1249}, after setup</td>
 *       <td>{@link #fov}</td></tr>
 * </table>
 *
 * <p>⚠️ The arm is placed here rather than left to vanilla's {@code move(-zoom, dy, dx)}: that pulls
 * back along the <i>lens</i>, and a lens tilted on the end of an arm does not look along the arm.
 *
 * <h2>How "is this still current" is answered</h2>
 *
 * <p>By identity with the {@link Camera} it was computed for. Every setup of the main camera either
 * computes a fresh view point or {@linkplain #invalidate() clears} it, so a stamp that matches is
 * necessarily this setup's; a GUI camera matches nothing and falls through to vanilla everywhere.
 */
public final class ViewPoint {

    @Nullable
    private Camera setupFor;

    private final CameraView view = new CameraView();
    private final Vector3f angles = new Vector3f();
    private boolean armPlaced;

    /**
     * Places the rig for {@code viewer} and keeps what vanilla needs from it.
     *
     * @param vanilla the camera being set up, kept as the freshness stamp
     */
    void computeFrom(CameraComponent camera, Camera vanilla, CameraViewer viewer) {
        camera.view(viewer, view);
        armPlaced = camera.arm() != null;
        // vanilla builds its rotation from three angles and CameraMixin turns it by the body's frame
        // afterwards, so the angles are the lens with that frame taken back off
        Quaternionf local = new Quaternionf(view.rotation);
        Quaternionfc frame = viewer.frame;
        if (frame != null) {
            local.premul(new Quaternionf(frame).conjugate());
        }
        CameraView.lensAngles(local, angles);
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

    /**
     * Whether the camera hangs off an arm, which reached back already — so vanilla's own turn-round
     * and pull-back are skipped. A camera with no arm is left to them: its third person is vanilla's.
     */
    public boolean armPlaced() {
        return armPlaced;
    }
}
