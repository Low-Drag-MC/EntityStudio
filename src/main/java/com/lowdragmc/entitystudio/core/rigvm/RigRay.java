package com.lowdragmc.entitystudio.core.rigvm;

import org.joml.Vector3f;

/**
 * A line from a point in a direction. The direction is meant to be one long, so that how far along the ray a point
 * is, is its distance from where the ray starts.
 *
 * @implNote Unreal's {@code FRay}.
 */
public final class RigRay {

    public final Vector3f origin = new Vector3f();
    public final Vector3f direction = new Vector3f(0f, 0f, 1f);

    public RigRay set(RigRay other) {
        origin.set(other.origin);
        direction.set(other.direction);
        return this;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RigRay ray && ray.origin.equals(origin) && ray.direction.equals(direction);
    }

    @Override
    public int hashCode() {
        return 31 * origin.hashCode() + direction.hashCode();
    }

    @Override
    public String toString() {
        return origin + " towards " + direction;
    }
}
