package com.lowdragmc.entitystudio.core.movement.sweep;

import org.joml.Quaternionfc;
import org.joml.Vector3f;

/**
 * <b>A body's box, standing the body's way up</b> (doc 43, R9.4): the box vanilla gives an entity —
 * as wide as it is deep, as tall as it is — turned by the frame the body's angles are measured in,
 * so that it stands along the body's up.
 *
 * <p>⚠️ <b>Not turned by the body's yaw</b>, exactly as vanilla's is not: an entity's box is the same
 * box whichever way it faces, and a body that turned its collision with its facing would catch on
 * doorways it walks through side-on. Only the frame turns it.
 *
 * <p>Doubles, and centred on wherever the caller measures from — a sweep works relative to where the
 * body starts, so the numbers stay small wherever in the world it is.
 */
public final class OrientedBox {

    /** The centre. */
    public double x;
    public double y;
    public double z;
    /** The three axes, unit length, one after another: the body's +x, its up (+y), its +z. */
    public final double[] axes = new double[9];
    /** Half the box along each axis. */
    public double e0;
    public double e1;
    public double e2;

    /**
     * Stands a box of vanilla's shape along {@code frame}'s up, its feet at {@code (x, y, z)} —
     * where an entity's position is.
     */
    public OrientedBox standing(double x, double y, double z, Quaternionfc frame,
                                double halfWidth, double halfHeight) {
        Vector3f axis = new Vector3f();
        setAxis(0, frame.transform(axis.set(1f, 0f, 0f)));
        setAxis(1, frame.transform(axis.set(0f, 1f, 0f)));
        setAxis(2, frame.transform(axis.set(0f, 0f, 1f)));
        e0 = halfWidth;
        e1 = halfHeight;
        e2 = halfWidth;
        this.x = x + axes[3] * halfHeight;
        this.y = y + axes[4] * halfHeight;
        this.z = z + axes[5] * halfHeight;
        return this;
    }

    /**
     * One axis, in doubles and with float noise taken out: a frame that is a quarter turn about a
     * world axis comes out of float arithmetic a hair off it, and a box a hair off the grid is a box
     * whose edges graze every block face it slides along.
     */
    private void setAxis(int index, Vector3f v) {
        double ax = snap(v.x);
        double ay = snap(v.y);
        double az = snap(v.z);
        double length = Math.sqrt(ax * ax + ay * ay + az * az);
        axes[index * 3] = ax / length;
        axes[index * 3 + 1] = ay / length;
        axes[index * 3 + 2] = az / length;
    }

    private static double snap(float component) {
        if (Math.abs(component) < 1e-6f) {
            return 0.0;
        }
        if (Math.abs(component - 1f) < 1e-6f) {
            return 1.0;
        }
        if (Math.abs(component + 1f) < 1e-6f) {
            return -1.0;
        }
        return component;
    }

    /** Half the box's extent along world axis {@code k} (0 = x, 1 = y, 2 = z). */
    public double reach(int k) {
        return e0 * Math.abs(axes[k]) + e1 * Math.abs(axes[3 + k]) + e2 * Math.abs(axes[6 + k]);
    }

    /** Moves the centre. */
    public OrientedBox offset(double dx, double dy, double dz) {
        x += dx;
        y += dy;
        z += dz;
        return this;
    }

    public OrientedBox set(OrientedBox other) {
        x = other.x;
        y = other.y;
        z = other.z;
        System.arraycopy(other.axes, 0, axes, 0, 9);
        e0 = other.e0;
        e1 = other.e1;
        e2 = other.e2;
        return this;
    }

    /** The body's up — the box's second axis. */
    public double upX() {
        return axes[3];
    }

    public double upY() {
        return axes[4];
    }

    public double upZ() {
        return axes[5];
    }
}
