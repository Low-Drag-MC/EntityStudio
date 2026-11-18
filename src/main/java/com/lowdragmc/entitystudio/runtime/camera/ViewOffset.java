package com.lowdragmc.entitystudio.runtime.camera;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * What is laid over a view once it has been placed: a shake, a camera move played on top of the game's camera. Measured
 * from the lens itself, so it reads the same whichever camera is being looked through and wherever that one points.
 *
 * <p>Several are gathered into one a frame: positions and turns add up, and of the fields of view asked for the one
 * asked for hardest is taken.
 *
 * @implNote What Unreal's camera modifiers ({@code UCameraModifier::ModifyCamera}) do to the view once the view target
 *     has made it.
 */
public final class ViewOffset {

    /** In the lens's own space: +X to its right, +Y up, −Z the way it looks. */
    public final Vector3f position = new Vector3f();

    /** A turn of the lens about itself, in that same space. */
    public final Quaternionf rotation = new Quaternionf();

    /** Degrees added to the field of view. */
    public float fov;

    /** A field of view to go to, by {@link #fovWeight}; nothing at weight 0. */
    public float fovTarget;

    public float fovWeight;

    public ViewOffset reset() {
        position.zero();
        rotation.identity();
        fov = 0f;
        fovTarget = 0f;
        fovWeight = 0f;
        return this;
    }

    public boolean isNothing() {
        return position.lengthSquared() < 1e-12f
                && Math.abs(rotation.w) >= 1f - 1e-7f
                && Math.abs(fov) < 1e-6f
                && fovWeight <= 0f;
    }

    /** Moved by ({@code right}, {@code up}, {@code forward}) blocks. */
    public ViewOffset move(float right, float up, float forward) {
        position.add(right, up, -forward);
        return this;
    }

    /** Turned as Minecraft turns a view: {@code yaw} to the right, {@code pitch} down, {@code roll} leaning right. */
    public ViewOffset turn(float yaw, float pitch, float roll) {
        rotation.rotateYXZ((float) Math.toRadians(-yaw), (float) Math.toRadians(-pitch), (float) Math.toRadians(-roll));
        return this;
    }

    /** A whole pose measured from the lens, taken by {@code weight} of the way. */
    public ViewOffset add(Vector3f offset, Quaternionfc turn, float weight) {
        position.add(offset.x * weight, offset.y * weight, offset.z * weight);
        rotation.mul(new Quaternionf().slerp(turn, weight));
        return this;
    }

    /** Asks for a field of view; the hardest asked for wins. */
    public ViewOffset fovTowards(float target, float weight) {
        if (target > 0f && weight > fovWeight) {
            fovTarget = target;
            fovWeight = Math.min(1f, weight);
        }
        return this;
    }
}
