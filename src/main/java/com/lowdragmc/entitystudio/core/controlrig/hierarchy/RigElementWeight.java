package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

/**
 * How much one parent of a null or a control counts, for its position, its rotation and its scale separately. A weight
 * of nothing on all three is a parent the element is not following right now, which is what a space it could switch
 * to looks like.
 *
 * @implNote Unreal's {@code FRigElementWeight}.
 */
public final class RigElementWeight {

    /** At or below this a channel is not followed at all (Unreal's {@code SMALL_NUMBER}). */
    static final float SMALL = 1e-8f;

    public float location;
    public float rotation;
    public float scale;

    public RigElementWeight() {
        this(1f);
    }

    public RigElementWeight(float weight) {
        this(weight, weight, weight);
    }

    public RigElementWeight(float location, float rotation, float scale) {
        this.location = location;
        this.rotation = rotation;
        this.scale = scale;
    }

    public RigElementWeight set(RigElementWeight other) {
        location = other.location;
        rotation = other.rotation;
        scale = other.scale;
        return this;
    }

    public RigElementWeight set(float location, float rotation, float scale) {
        this.location = location;
        this.rotation = rotation;
        this.scale = scale;
        return this;
    }

    public boolean affectsLocation() {
        return location > SMALL;
    }

    public boolean affectsRotation() {
        return rotation > SMALL;
    }

    public boolean affectsScale() {
        return scale > SMALL;
    }

    public boolean isAlmostZero() {
        return !affectsLocation() && !affectsRotation() && !affectsScale();
    }

    public boolean nearlyEquals(RigElementWeight other) {
        return Math.abs(location - other.location) <= 1e-4f
                && Math.abs(rotation - other.rotation) <= 1e-4f
                && Math.abs(scale - other.scale) <= 1e-4f;
    }

    @Override
    public String toString() {
        return "(" + location + ", " + rotation + ", " + scale + ")";
    }
}
