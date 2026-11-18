package com.lowdragmc.entitystudio.runtime.camera;

import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * A view part of the way between two others: what is looked through while one shot blends to the next, or to and from
 * the game's own camera. Everything about a view that can be blended is blended here and nowhere else — where it is,
 * which way it looks, how much of the window its picture keeps, its angle, its focus — so a game's frame and an
 * editor's preview of the same moment are the same picture.
 *
 * <p>Filled in place: the two ends are written by whoever knows where they are ({@link #from}, {@link #to}), then
 * {@link #blend} works out the rest.
 *
 * @implNote Unreal's {@code FMinimalViewInfo::BlendViewInfo}, between a camera manager's view target and its pending
 *     one.
 */
public final class ViewBlend {

    /** The end blended from; not read at weight 1, or when there is none. */
    public final CameraView from = new CameraView();

    /** The end blended to. */
    public final CameraView to = new CameraView();

    /** Where the blended view is. */
    public final Vector3d position = new Vector3d();

    /** Which way it looks, as {@link CameraView#rotation}. */
    public final Quaternionf rotation = new Quaternionf();

    /** How much of the window's width and height the picture keeps, each 0..1. */
    public float pictureWidth = 1f;

    public float pictureHeight = 1f;

    /** How far in front of the lens the picture is sharp, in blocks; meaningful while {@link #aperture} is above 0. */
    public float focusDistance;

    /** The lens's f-number; 0 for a picture sharp at every distance. */
    public float aperture;

    private boolean blended;
    private float weight = 1f;
    private float fromHeight = 1f;
    private float toHeight = 1f;

    /** How far from {@link #from} towards {@link #to}, 0..1; 1 for a view that is {@link #to} alone. */
    public float weight() {
        return weight;
    }

    /** Whether the view is between two, rather than {@link #to} alone. */
    public boolean isBlended() {
        return blended;
    }

    /**
     * Works the view out from its ends.
     *
     * @param hasFrom      whether {@link #from} was filled: with none the view is {@link #to}
     * @param weight       how far towards {@link #to}
     * @param windowAspect the window's shape, width over height
     */
    public ViewBlend blend(boolean hasFrom, float weight, float windowAspect) {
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
        from.rotation.slerp(to.rotation, w, rotation);
        fromHeight = CameraView.pictureHeight(from.aspect, windowAspect);
        pictureWidth = lerp(w, CameraView.pictureWidth(from.aspect, windowAspect), toWidth);
        pictureHeight = lerp(w, fromHeight, toHeight);
        // an end with no aperture is sharp everywhere: the blur comes in from, or goes out to, nothing, at the
        // other end's focus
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

    /** How much of the lens's blur shows, 0..1: less than all while blending with a view that has none. */
    public float blur() {
        return aperture > 0f ? (blended ? blur : 1f) : 0f;
    }

    /**
     * The angle the window is drawn at, up it: each end's own angle, widened for its own bars, then blended.
     *
     * @param playersOwn the angle a view that names none (0) is drawn at
     */
    public float windowFov(float playersOwn) {
        float fov = CameraView.windowFov(to.fov > 0f ? to.fov : playersOwn, toHeight);
        if (blended) {
            fov = lerp(weight, CameraView.windowFov(from.fov > 0f ? from.fov : playersOwn, fromHeight), fov);
        }
        return fov;
    }

    /**
     * The angle the film itself sees, up it: {@link #windowFov} before any widening for bars. With the film's height,
     * how long the lens is.
     */
    public float filmFov(float playersOwn) {
        float fov = to.fov > 0f ? to.fov : playersOwn;
        return blended ? lerp(weight, from.fov > 0f ? from.fov : playersOwn, fov) : fov;
    }

    /** The height of the film the lens that blurs throws its picture on, in millimetres. */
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
