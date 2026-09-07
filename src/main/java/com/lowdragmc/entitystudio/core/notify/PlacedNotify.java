package com.lowdragmc.entitystudio.core.notify;

import org.joml.Vector3f;

/**
 * An {@link AttachedNotify} with a transform of its own in the bone's frame — Unreal's
 * {@code LocationOffset} / {@code RotationOffset} / {@code Scale} on the particle notifies.
 *
 * <p>What the editor's viewport gizmo edits when one of these is the only thing selected: the
 * gizmo shows {@code bone × offset} and writes the offset back, so the author places the effect
 * on the body rather than typing three vectors. The rotation is euler degrees, XYZ, applied in
 * that order — the convention every other transform in the editor and Photon's own FX keep, and
 * the one an effect is spawned with.
 *
 * <p>The getters hand back the live vectors (a read-only view, as {@code ITransform}'s local rule
 * says); the setters copy, and are the only way to change one.
 */
public interface PlacedNotify extends AttachedNotify {

    Vector3f locationOffset();

    /** Euler degrees, XYZ. */
    Vector3f rotationOffset();

    Vector3f scale();

    void setLocationOffset(Vector3f offset);

    void setRotationOffset(Vector3f degrees);

    void setScale(Vector3f scale);
}
