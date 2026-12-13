package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.camera.ViewBlend;
import net.minecraft.client.Camera;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionfc;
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
 *   <li>{@code CameraMixin} on the pull-back and the turn-round, after that, takes {@link #placedInFull}: an arm of
 *       ours reached back already, or a blend placed both ends, so vanilla's is skipped; with no arm they run, and
 *       third person is vanilla's;
 *   <li>{@code ViewportEvent.ComputeFov}, in {@code GameRenderer.getFov} after setup, takes {@link #fov} for the
 *       level and {@link #firstPersonFov} for the hands' own pass.
 * </ul>
 *
 * <p>The arm is placed here rather than left to vanilla's {@code move(-zoom, dy, dx)}: that pulls back along the lens,
 * and a lens tilted on the end of an arm does not look along the arm.
 *
 * <p>"Is this still current" is answered by identity with the {@link Camera} it was computed for. Every setup of the
 * main camera either computes a fresh view point or {@linkplain #invalidate() clears} it, so after a setup a stamp that
 * matches is that setup's (before it, the last frame's, which is what a blend reads); a GUI camera matches nothing and
 * falls through to vanilla everywhere.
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
        blend = null;
        // vanilla builds its rotation from three angles and CameraMixin turns it by the body's frame
        // afterwards, so the angles are the lens with that frame taken back off
        CameraView.lensAngles(view.rotation, viewer.frame, angles);
        this.setupFor = vanilla;
    }

    /**
     * Takes a view part of the way between two cameras, both placed in full: vanilla neither turns it round nor pulls
     * it back. {@link #view}'s field of view and bars stay the incoming camera's; the blended angle and bars are
     * {@link #blend()}'s.
     */
    void computeBlended(ViewBlend blend, float firstPersonFov, @Nullable Quaternionfc frame, Camera vanilla) {
        view.fov = blend.to.fov;
        view.aspect = blend.to.aspect;
        view.sensorHeight = blend.sensorHeight();
        view.focusDistance = blend.focusDistance;
        view.aperture = blend.aperture;
        view.position.set(blend.position);
        view.pivot.set(blend.position);
        view.rotation.set(blend.rotation);
        armPlaced = false;
        this.firstPersonFov = firstPersonFov;
        this.blend = blend;
        CameraView.lensAngles(view.rotation, frame, angles);
        this.setupFor = vanilla;
    }

    @Nullable
    private ViewBlend blend;

    /** The blend this frame is part of, or null when it is one camera's. */
    @Nullable
    public ViewBlend blend() {
        return blend;
    }

    /**
     * Whether the view is placed in full already, so vanilla's own turn-round and pull-back are skipped: an arm of the
     * rig's reached back, or the view is a blend.
     */
    public boolean placedInFull() {
        return armPlaced || blend != null;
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

    /** The whole view, for the lens settings the accessors here leave out. */
    public CameraView view() {
        return view;
    }

    /** Picture aspect (width over height), or 0 for the window's own. */
    public float aspect() {
        return view.aspect;
    }

    /** The hands' pass: degrees, or 0 to leave Minecraft's 70 alone. */
    public float firstPersonFov() {
        return firstPersonFov;
    }

    /** Whether the camera hangs off an arm; for the debugger. What vanilla skips is {@link #placedInFull}'s. */
    public boolean armPlaced() {
        return armPlaced;
    }
}
