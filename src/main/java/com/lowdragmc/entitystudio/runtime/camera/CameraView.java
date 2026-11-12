package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Where a camera is and which way it looks</b> — Unreal's {@code FMinimalViewInfo} (location,
 * rotation, field of view), plus the one thing a spring arm adds to it: where the arm starts.
 *
 * <p>What {@link CameraComponent#view} fills in, and what the editor draws and looks through.
 * Mutable and filled in place, like the {@code dest} arguments everywhere else in the camera layer —
 * it is asked for every frame.
 *
 * <p>⚠️ <b>No space of its own.</b> A view is in whatever frame it was computed in: the level for a
 * body in one, the prefab's own space for the editor. {@link #rotate} is how one is turned into
 * another. Positions are doubles because the level reaches ±30,000,000.
 */
public final class CameraView {

    private static final float DEG_TO_RAD = (float) Math.PI / 180f;

    /**
     * Where the arm starts — the eyes, moved by the arm's object. It is also where the camera
     * <b>is</b> in first person, where the arm folds away.
     */
    public final Vector3d pivot = new Vector3d();

    /** Where the lens is. */
    public final Vector3d position = new Vector3d();

    /**
     * The lens's orientation: camera space to this view's space, looking along <b>−Z</b> with +Y up
     * and +X to the right — {@code Camera.rotation}'s own convention, so this is the quaternion
     * Minecraft would build for the same camera.
     */
    public final Quaternionf rotation = new Quaternionf();

    /** Vertical, in degrees; <b>0 means the player's own</b>, as {@link CameraComponent#fov} does. */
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
        return dest.rotationYXZ((float) Math.PI - yaw * DEG_TO_RAD, -pitch * DEG_TO_RAD, -roll * DEG_TO_RAD);
    }

    /**
     * <b>The three angles Minecraft would need to build {@code lens}</b> — the inverse of
     * {@link #lensRotation}, for handing a lens composed from matrices back to vanilla's own
     * {@code setRotation}.
     *
     * @param dest receives {@code (yaw, pitch, roll)} in degrees
     */
    public static Vector3f lensAngles(Quaternionfc lens, Vector3f dest) {
        // lens = toQuaternion(yaw, pitch, roll) · Ry(π), so the body-convention rotation is lens · Ry(−π)
        Quaternionf body = new Quaternionf(lens).rotateY((float) -Math.PI);
        return Orientation.yawPitchRollOf(body, dest);
    }

    /**
     * The same, for a lens a body's frame has turned (doc 43, {@link CameraViewer#frame}), with the frame
     * taken back off: the angles vanilla is handed, which it builds its lens from and then turns by the
     * frame itself.
     */
    public static Vector3f lensAngles(Quaternionfc lens, @Nullable Quaternionfc frame, Vector3f dest) {
        return lensAngles(
                frame == null ? lens : new Quaternionf(frame).conjugate().mul(lens), dest);
    }
}
