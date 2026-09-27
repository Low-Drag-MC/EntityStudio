package com.lowdragmc.entitystudio.client.camera;

import com.lowdragmc.entitystudio.runtime.camera.FollowCameraComponent;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * <b>Where the camera goes this frame</b> — Unreal's {@code FMinimalViewInfo}, the thing its
 * {@code APlayerCameraManager} calls the POV.
 *
 * <p>It exists because Minecraft asks for the camera in <b>four separate places</b>, at four
 * different moments, and each one wants a different slice:
 *
 * <table>
 *   <tr><th>seam</th><th>when</th><th>takes</th></tr>
 *   <tr><td>{@code ViewportEvent.ComputeCameraAngles}</td><td>{@code Camera.setup:53}</td>
 *       <td>{@link #yaw} {@link #pitch} {@link #roll}</td></tr>
 *   <tr><td>{@code CalculateDetachedCameraDistanceEvent}</td><td>{@code Camera.setup:68}</td>
 *       <td>{@link #armLength}</td></tr>
 *   <tr><td>{@code CameraMixin} on {@code Camera.move}</td><td>{@code Camera.setup:68}</td>
 *       <td>{@link #sideOffset} {@link #heightOffset}</td></tr>
 *   <tr><td>{@code ViewportEvent.ComputeFov}</td><td>{@code GameRenderer:1249}, after setup</td>
 *       <td>{@link #fov}</td></tr>
 * </table>
 *
 * <p>Before this the four seams each read the {@link FollowCameraComponent} themselves and each decided
 * on its own whether it was the camera's turn. That is fine while every field is a constant the
 * author typed, and stops being fine the moment any of them is <i>computed</i> — lag, an arm origin
 * taken from a transform, a blend between two view targets — because then four readers would each
 * have to run the same computation and agree.
 *
 * <p>So: compute once, at the first seam of the setup, and let the other three read.
 *
 * <p>⚠️ {@code FollowCameraComponent.desiredView} is the same composition all in one place, without
 * the lag and without the sweep — what the editor draws and previews. {@code es_camera} checks it
 * against the camera this produces, so a change here that is not made there shows up as the editor
 * drawing a camera the game does not have.
 *
 * <h2>⚠️ How "is this still current" is answered</h2>
 *
 * <p>By identity with the {@link Camera} it was computed for. Every setup of the main camera either
 * computes a fresh view point or {@linkplain #invalidate() clears} it, so a stamp that matches is
 * necessarily this setup's; a setup of some <i>other</i> camera — a GUI one — matches nothing and
 * falls through to vanilla everywhere.
 *
 * <p>⚠️ The stamp alone is not a freshness test, because {@code gameRenderer.mainCamera} is one
 * long-lived instance. It is only sound in company with the rule above, which is why
 * {@link ESCameraDriver#onComputeCameraAngles} invalidates on <i>every</i> path that does not
 * compute.
 */
public final class ViewPoint {

    /** The setup this was computed for, or null when there is nothing to apply. */
    @Nullable
    private Camera setupFor;

    /** Kept only for {@link #armOrigin}, which cannot be finished at compute time. */
    @Nullable
    private FollowCameraComponent source;

    private float yaw;
    private float pitch;
    private float roll;
    private float armLength;
    private float sideOffset;
    private float heightOffset;
    private float fov;
    private final Vector3f pivotOffset = new Vector3f();
    private float deltaSeconds;

    /**
     * Fills this in from an authored component, advancing whatever the component eases.
     *
     * @param vanilla       the camera being set up, kept as the freshness stamp
     * @param targetYaw     where the body is looking — the event's own value
     * @param deltaSeconds  real seconds since the previous setup, for the easing
     * @param partialTicks  where between ticks this frame falls, for the pivot
     */
    void computeFrom(FollowCameraComponent camera, Camera vanilla, float targetYaw, float targetPitch,
                     float deltaSeconds, float partialTicks) {
        // ⚠️ Where the camera points is not simply where the view points: the object it is on may
        // own some or all of the axes — see FollowCameraComponent#aimedRotation. Whatever comes back
        // is what the lag then eases toward, so a fixed-angle camera does not ease at all.
        Vector3f aimed = camera.aimedRotation(targetYaw, targetPitch, partialTicks, new Vector3f());
        camera.followTowards(aimed.x, aimed.y, deltaSeconds);
        this.yaw = camera.yaw();
        this.pitch = camera.pitch();
        // added, not replaced: `roll` is an authored tilt on top of the aim — a hit reaction, a
        // banking vehicle — and the aim can carry a roll of its own when the object supplies it
        this.roll = aimed.z + camera.roll;
        this.armLength = camera.distance;
        this.sideOffset = camera.sideOffset;
        this.heightOffset = camera.heightOffset;
        this.fov = camera.fov;
        camera.pivotOffset(partialTicks, pivotOffset);
        this.deltaSeconds = deltaSeconds;
        this.source = camera;
        this.setupFor = vanilla;
    }

    /** There is no camera component in charge; every seam must leave vanilla alone. */
    void invalidate() {
        this.setupFor = null;
        this.source = null;
    }

    /** Whether this holds something computed for {@code vanilla}'s current setup. */
    boolean isFor(@Nullable Camera vanilla) {
        return vanilla != null && this.setupFor == vanilla;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public float roll() {
        return roll;
    }

    /** Third-person arm length in blocks, before vanilla's collision pull-in. */
    public float armLength() {
        return armLength;
    }

    /** Camera-space slide at the far end of the arm, positive right. Unreal's {@code SocketOffset}. */
    public float sideOffset() {
        return sideOffset;
    }

    /** {@link #sideOffset}'s other axis, positive up. */
    public float heightOffset() {
        return heightOffset;
    }

    /** Degrees, or 0 to leave the player's own field of view alone. */
    public float fov() {
        return fov;
    }

    /**
     * <b>Where the arm is anchored</b>, given where vanilla was about to put the camera.
     *
     * <p>⚠️ <b>The one part of the view point that cannot be finished at compute time</b>, because
     * its input does not exist yet: the eye position is set inside {@code Camera.setup} <i>after</i>
     * the angles event, and it is not reproducible from outside — the eye height vanilla adds is a
     * smoothed private field of the camera, not {@code Entity.getEyeHeight()}.
     *
     * <p>So the authored part (the pivot's offset, and how long the frame was) is computed up front
     * and this adds the part only the call site knows. That is also the moment the position lag has
     * to run, which is why it runs here: Unreal lags the <i>origin</i> and everything downstream
     * follows it, including the collision sweep.
     */
    public Vec3 armOrigin(double x, double y, double z) {
        Vec3 target = new Vec3(x + pivotOffset.x, y + pivotOffset.y, z + pivotOffset.z);
        return source == null ? target : source.followPivotTowards(target, deltaSeconds);
    }
}
