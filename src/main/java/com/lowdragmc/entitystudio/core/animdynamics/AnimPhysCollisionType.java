package com.lowdragmc.entitystudio.core.animdynamics;

import org.joml.Vector3f;

/**
 * How big a body is when it meets a limit sphere or plane — Unreal's {@code AnimPhysCollisionType}.
 */
public enum AnimPhysCollisionType {
    /** Only the centre of mass is kept out — the body has no size against limits. */
    CoM,
    /** The authored {@code SphereCollisionRadius}. */
    CustomSphere,
    /** The largest sphere that fits inside the body's box: half its smallest extent. */
    InnerSphere,
    /** The smallest sphere that contains the body's box: half its largest extent. */
    OuterSphere;

    /** The radius this type gives a body of {@code extents} (full widths) and {@code customRadius}. */
    public float radius(Vector3f extents, float customRadius) {
        return switch (this) {
            case CoM -> 0f;
            case CustomSphere -> customRadius;
            case InnerSphere ->
                Math.min(Math.abs(extents.x), Math.min(Math.abs(extents.y), Math.abs(extents.z))) * 0.5f;
            case OuterSphere ->
                Math.max(Math.abs(extents.x), Math.max(Math.abs(extents.y), Math.abs(extents.z))) * 0.5f;
        };
    }
}
