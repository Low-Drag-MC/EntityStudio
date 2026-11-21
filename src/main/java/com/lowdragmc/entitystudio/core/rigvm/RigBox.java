package com.lowdragmc.entitystudio.core.rigvm;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A box with its sides along the axes: its least corner and its most. A box nothing has been put in yet is not
 * valid, and holds no point.
 *
 * @implNote Unreal's {@code FBox}.
 */
public final class RigBox {

    public final Vector3f min = new Vector3f();
    public final Vector3f max = new Vector3f();
    public boolean valid;

    /** Makes this the box that holds nothing. */
    public RigBox clear() {
        min.zero();
        max.zero();
        valid = false;
        return this;
    }

    public RigBox set(RigBox other) {
        min.set(other.min);
        max.set(other.max);
        valid = other.valid;
        return this;
    }

    public RigBox set(Vector3fc min, Vector3fc max) {
        this.min.set(min);
        this.max.set(max);
        valid = true;
        return this;
    }

    /** Grows the box, if it has to, to hold a point. */
    public RigBox add(float x, float y, float z) {
        if (valid) {
            min.set(Math.min(min.x, x), Math.min(min.y, y), Math.min(min.z, z));
            max.set(Math.max(max.x, x), Math.max(max.y, y), Math.max(max.z, z));
        } else {
            min.set(x, y, z);
            max.set(x, y, z);
            valid = true;
        }
        return this;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RigBox box && box.valid == valid && box.min.equals(min) && box.max.equals(max);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * min.hashCode() + max.hashCode()) + Boolean.hashCode(valid);
    }

    @Override
    public String toString() {
        return valid ? "[" + min + " to " + max + "]" : "[no box]";
    }
}
