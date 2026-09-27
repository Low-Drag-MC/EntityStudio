package com.lowdragmc.entitystudio.runtime.camera;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * <b>Where a camera is and which way it looks</b> — Unreal's {@code FMinimalViewInfo} (location,
 * rotation, field of view), plus the one thing a spring arm adds to it: where the arm starts.
 *
 * <p>What {@link FollowCameraComponent#desiredView} fills in, and what the editor draws and looks
 * through. Mutable and filled in place, like the {@code dest} arguments everywhere else in the
 * camera layer — it is asked for every frame.
 *
 * <p>⚠️ <b>No space of its own.</b> A view is in whatever frame it was computed in: the world for a
 * body in a level, the prefab's own space for the editor. {@link #rotate} is how one is moved into
 * another.
 */
public final class CameraView {

    private static final float DEG_TO_RAD = (float) Math.PI / 180f;

    /**
     * Where the arm starts — the eyes, moved by the camera's object. It is also where the camera
     * <b>is</b> in first person, which has no arm.
     */
    public final Vector3f pivot = new Vector3f();

    /** Where the lens is. */
    public final Vector3f position = new Vector3f();

    /**
     * The lens's orientation: camera space to this view's space, looking along <b>−Z</b> with +Y up
     * and +X to the right — {@code Camera.rotation}'s own convention, so this is the quaternion
     * Minecraft would build for the same camera.
     */
    public final Quaternionf rotation = new Quaternionf();

    /** Vertical, in degrees; <b>0 means the player's own</b>, as {@link FollowCameraComponent#fov} does. */
    public float fov;

    /** Which way the lens looks. */
    public Vector3f forward(Vector3f dest) {
        return rotation.transform(dest.set(0f, 0f, -1f));
    }

    /** Which way is up on the picture — the vector a roll moves. */
    public Vector3f up(Vector3f dest) {
        return rotation.transform(dest.set(0f, 1f, 0f));
    }

    /** Turns the whole view about the origin — how a view computed in one frame is put in another. */
    public CameraView rotate(Quaternionfc turn) {
        turn.transform(pivot);
        turn.transform(position);
        rotation.premul(turn);
        return this;
    }

    public CameraView set(CameraView other) {
        pivot.set(other.pivot);
        position.set(other.position);
        rotation.set(other.rotation);
        fov = other.fov;
        return this;
    }

    /**
     * <b>The lens Minecraft builds from three angles</b> — {@code Camera.setRotation}
     * ({@code Camera.java:121}), transcribed: {@code rotationYXZ(π − yaw, −pitch, −roll)}.
     *
     * <p>⚠️ It is {@code Orientation.toQuaternion(yaw, pitch, roll)} followed by a half turn: the two
     * conventions share their angles and differ only in which way their "forward" axis points (a
     * body faces +Z, a lens looks down −Z). {@code CameraViewTest} holds the transcription to the
     * vanilla method itself.
     */
    public static Quaternionf lensRotation(float yaw, float pitch, float roll, Quaternionf dest) {
        return dest.rotationYXZ((float) Math.PI - yaw * DEG_TO_RAD, -pitch * DEG_TO_RAD,
                -roll * DEG_TO_RAD);
    }
}
