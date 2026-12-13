package com.lowdragmc.entitystudio.runtime.camera;

import com.lowdragmc.entitystudio.core.movement.Orientation;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * A view part of the way between two others: what is seen while one shot blends to the next, or to and from the
 * game's camera. Every blendable part of a view (position, facing, picture size, angle, focus) is blended here and
 * nowhere else, so a game frame and an editor preview of the same moment are the same picture.
 *
 * <p>Filled in place: whoever knows the ends writes {@link #from} and {@link #to}, then {@link #blend} works out the
 * rest.
 *
 * @implNote Unreal's {@code FMinimalViewInfo::BlendViewInfo}, between a camera manager's view target and its pending
 *     one.
 */
public final class ViewBlend {

    /** Not read at weight 1, or when there is none. */
    public final CameraView from = new CameraView();

    public final CameraView to = new CameraView();

    public final Vector3d position = new Vector3d();

    /** As {@link CameraView#rotation}. */
    public final Quaternionf rotation = new Quaternionf();

    /** Fractions of the window's width and height the picture keeps, 0..1. */
    public float pictureWidth = 1f;

    public float pictureHeight = 1f;

    /** Blocks; meaningful while {@link #aperture} is above 0. */
    public float focusDistance;

    /** The f-number; 0 for a picture sharp at every distance. */
    public float aperture;

    private boolean blended;
    private float weight = 1f;
    private float fromHeight = 1f;
    private float toHeight = 1f;

    /** 0..1 from {@link #from} towards {@link #to}; 1 when the view is {@link #to} alone. */
    public float weight() {
        return weight;
    }

    public boolean isBlended() {
        return blended;
    }

    /** {@link #blend(boolean, float, float, Quaternionfc)} for views with no body's frame. */
    public ViewBlend blend(boolean hasFrom, float weight, float windowAspect) {
        return blend(hasFrom, weight, windowAspect, null);
    }

    /**
     * @param hasFrom      whether {@link #from} was filled; without it the view is {@link #to}
     * @param weight       0..1 towards {@link #to}
     * @param windowAspect width over height
     * @param frame        the body's frame both ends are turned by ({@link CameraViewer#frame}), if any: their angles
     *                     are read against it
     */
    public ViewBlend blend(boolean hasFrom, float weight, float windowAspect, @Nullable Quaternionfc frame) {
        this.blended = hasFrom && weight < 1f;
        this.weight = blended ? Math.max(0f, weight) : 1f;
        toHeight = CameraView.pictureHeight(to.aspect, windowAspect);
        float toWidth = CameraView.pictureWidth(to.aspect, windowAspect);
        if (!blended) {
            position.set(to.position);
            rotation.set(to.rotation);
            pictureWidth = toWidth;
            pictureHeight = toHeight;
            focusDistance = to.focusDistance;
            aperture = to.aperture;
            return this;
        }
        float w = this.weight;
        from.position.lerp(to.position, w, position);
        blendFacing(w, frame);
        fromHeight = CameraView.pictureHeight(from.aspect, windowAspect);
        pictureWidth = lerp(w, CameraView.pictureWidth(from.aspect, windowAspect), toWidth);
        pictureHeight = lerp(w, fromHeight, toHeight);
        // an end with no aperture is sharp everywhere: the blur fades in or out at the other end's focus
        boolean fromFocused = from.aperture > 0f;
        boolean toFocused = to.aperture > 0f;
        if (fromFocused && toFocused) {
            focusDistance = lerp(w, from.focusDistance, to.focusDistance);
            aperture = lerp(w, from.aperture, to.aperture);
            blur = 1f;
        } else if (fromFocused || toFocused) {
            focusDistance = toFocused ? to.focusDistance : from.focusDistance;
            aperture = toFocused ? to.aperture : from.aperture;
            blur = toFocused ? w : 1f - w;
        } else {
            aperture = 0f;
            blur = 0f;
        }
        return this;
    }

    private float blur = 1f;

    private final Quaternionf unframed = new Quaternionf();
    private final Vector3f fromAngles = new Vector3f();
    private final Vector3f toAngles = new Vector3f();

    /**
     * Yaw, pitch and roll each the short way round: a turn and a tilt at once stay a turn and a tilt, where blending
     * the facing as one rotation rolls the view on the way.
     *
     * @implNote Unreal's {@code BlendViewInfo}: {@code Rotation + OtherWeight * (Other - Rotation).GetNormalized()}.
     */
    private void blendFacing(float w, @Nullable Quaternionfc frame) {
        anglesOf(from.rotation, frame, fromAngles);
        anglesOf(to.rotation, frame, toAngles);
        CameraView.lensRotation(
                Mth.rotLerp(w, fromAngles.x, toAngles.x),
                Mth.rotLerp(w, fromAngles.y, toAngles.y),
                Mth.rotLerp(w, fromAngles.z, toAngles.z),
                rotation);
        if (frame != null) {
            rotation.premul(frame);
        }
    }

    /**
     * {@link CameraView#lensAngles(Quaternionfc, Quaternionfc, Vector3f)}, with a view looking straight up or down
     * turned by its yaw alone. There yaw and roll are one turn, which {@code yawPitchRollOf} may put in the roll, and a
     * roll blended towards the other end's would tilt the horizon of a view that only tips up.
     */
    private void anglesOf(Quaternionfc lens, @Nullable Quaternionfc frame, Vector3f dest) {
        if (frame == null) {
            unframed.set(lens);
        } else {
            unframed.set(frame).conjugate().mul(lens);
        }
        Orientation.yawPitchRollOf(unframed.rotateY((float) -Math.PI), dest);
        if (Math.abs(dest.y) > 89.9f) {
            // at pitch ±90, toQuaternion(yaw, ±90, roll) is toQuaternion(yaw ± roll, ±90, 0)
            dest.x = Mth.wrapDegrees(dest.x + (dest.y > 0f ? dest.z : -dest.z));
            dest.z = 0f;
        }
    }

    /** How much of the lens's blur shows, 0..1: less than all while blending with a view that has none. */
    public float blur() {
        return aperture > 0f ? (blended ? blur : 1f) : 0f;
    }

    /**
     * Vertical fov the window is drawn at: each end's own, widened for its own bars, then blended.
     *
     * @param playersOwn degrees, for a view whose fov is 0
     */
    public float windowFov(float playersOwn) {
        float fov = CameraView.windowFov(to.fov > 0f ? to.fov : playersOwn, toHeight);
        if (blended) {
            fov = lerp(weight, CameraView.windowFov(from.fov > 0f ? from.fov : playersOwn, fromHeight), fov);
        }
        return fov;
    }

    /**
     * Vertical fov the film itself sees: {@link #windowFov} before widening for bars. With the film height it gives
     * the focal length.
     */
    public float filmFov(float playersOwn) {
        float fov = to.fov > 0f ? to.fov : playersOwn;
        return blended ? lerp(weight, from.fov > 0f ? from.fov : playersOwn, fov) : fov;
    }

    /** Millimetres; that of the end that blurs when only one does. */
    public float sensorHeight() {
        if (!blended) {
            return to.sensorHeight;
        }
        boolean fromFocused = from.aperture > 0f;
        boolean toFocused = to.aperture > 0f;
        if (fromFocused == toFocused) {
            return lerp(weight, from.sensorHeight, to.sensorHeight);
        }
        return toFocused ? to.sensorHeight : from.sensorHeight;
    }

    private static float lerp(float weight, float from, float to) {
        return from + (to - from) * weight;
    }
}
