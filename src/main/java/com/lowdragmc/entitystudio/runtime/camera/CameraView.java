package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Where a camera is and which way it looks: Unreal's {@code FMinimalViewInfo} (location, rotation, field of view),
 * plus where the spring arm starts. {@link CameraComponent#view} fills it in place, like the {@code dest} arguments
 * across the camera layer, since it is asked for every frame.
 *
 * <p>No space of its own: a view is in whatever frame it was computed in (the level for a body in one, the prefab's
 * own space in the editor), and {@link #rotate} turns it into another. Positions are doubles because the level reaches
 * ±30,000,000.
 */
public final class CameraView {

    private static final float DEG_TO_RAD = (float) Math.PI / 180f;

    /** Where the arm starts: the eyes, moved by the arm's object. Also where the camera is in first person. */
    public final Vector3d pivot = new Vector3d();

    /** Where the lens is. */
    public final Vector3d position = new Vector3d();

    /**
     * The lens's orientation: camera space to this view's space, looking along −Z with +Y up and +X to the right.
     * {@code Camera.rotation}'s convention, so this is the quaternion Minecraft would build for the same camera.
     */
    public final Quaternionf rotation = new Quaternionf();

    /** Vertical, in degrees; 0 means the player's own, as {@link CameraComponent#fov} does. */
    public float fov;

    /** The shape the picture is held to, width over height; 0 for the window's own ({@code CameraComponent.filmAspect}). */
    public float aspect;

    /** How far in front of the lens the picture is sharp, in blocks; read while {@link #aperture} is above 0. */
    public float focusDistance;

    /** The lens's f-number: smaller blurs more of what is off the focus; 0 for a picture sharp at every distance. */
    public float aperture;

    /** The film's height in millimetres: with the angle, how long the lens is, which is how much it blurs. */
    public float sensorHeight = 14f;

    /**
     * How blurred a lens draws what is infinitely far off its focus: the radius of the circle a point there is thrown
     * onto, as a fraction of the picture's height. A thin lens's: a focal length {@code f} open at {@code N} and
     * focused at {@code S} throws a point at {@code d} onto a circle {@code f² / (N (S − f)) · |d − S| / d} across, and
     * this is that at its largest. A block is a metre.
     *
     * @param focus        blocks in front of the lens that are sharp
     * @param aperture     the f-number; 0 or less blurs nothing
     * @param sensorHeight the film's height in millimetres
     * @param filmFov      the angle the film sees up it, in degrees: with the film, how long the lens is
     */
    public static float blurAtInfinity(float focus, float aperture, float sensorHeight, float filmFov) {
        if (aperture <= 0f || sensorHeight <= 0f || filmFov <= 0f || filmFov >= 179f) {
            return 0f;
        }
        double film = sensorHeight / 1000.0;
        double focal = film / (2.0 * Math.tan(Math.toRadians(filmFov) / 2.0));
        double across = focal * focal / (aperture * Math.max(focus - focal, 1e-3));
        return (float) (across / film / 2.0);
    }

    /** How much of a window's height a picture of shape {@code aspect} keeps: the rest is bars above and below. */
    public static float pictureHeight(float aspect, float windowAspect) {
        return aspect <= 0f || windowAspect <= 0f ? 1f : Math.min(1f, windowAspect / aspect);
    }

    /** How much of a window's width it keeps: the rest is bars at the sides. */
    public static float pictureWidth(float aspect, float windowAspect) {
        return aspect <= 0f || windowAspect <= 0f ? 1f : Math.min(1f, aspect / windowAspect);
    }

    /**
     * The angle the whole window is drawn at so that the part of its height the picture keeps sees {@code fov}: the
     * level is drawn over the whole window and the bars laid over it, so the window sees more than the film.
     */
    public static float windowFov(float fov, float pictureHeight) {
        if (pictureHeight >= 1f || pictureHeight <= 0f) {
            return fov;
        }
        return (float) Math.toDegrees(2.0 * Math.atan(Math.tan(Math.toRadians(fov) / 2.0) / pictureHeight));
    }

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
     * The lens Minecraft builds from three angles: {@code Camera.setRotation}, transcribed as
     * {@code rotationYXZ(π − yaw, −pitch, −roll)}.
     *
     * <p>That is {@code Orientation.toQuaternion(yaw, pitch, roll)} followed by a half turn: the two conventions share
     * their angles and differ only in which way forward points (a body faces +Z, a lens looks down −Z).
     * {@code CameraViewTest} holds the transcription to the vanilla method.
     */
    public static Quaternionf lensRotation(float yaw, float pitch, float roll, Quaternionf dest) {
        return dest.rotationYXZ((float) Math.PI - yaw * DEG_TO_RAD, -pitch * DEG_TO_RAD, -roll * DEG_TO_RAD);
    }

    /**
     * The three angles Minecraft would need to build {@code lens}: the inverse of {@link #lensRotation}, for handing a
     * lens composed from matrices back to vanilla's {@code setRotation}.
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
