package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.core.physics.PhysicsShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where a ray first enters a physics shape — the editor's click on a body. Exact for every kind (the shape, not its
 * bounding box), so a click lands on the capsule under the cursor and not on the one whose box reaches past it.
 *
 * <p>A ray that starts inside a shape does not hit it: the camera inside a big body would otherwise pick that body with
 * every click, and the one being aimed at could never be reached.
 */
public final class ShapeRay {

    private ShapeRay() {}

    /**
     * The ray parameter at which {@code origin + t · direction} enters the shape placed by {@code boneWorld}, or NaN.
     * {@code t} is in the units of {@code direction}, which need not be unit length, so hits on different shapes compare.
     */
    public static float hit(PhysicsShape shape, Matrix4f boneWorld, Vector3f origin, Vector3f direction) {
        Matrix4f toShape = new Matrix4f(boneWorld)
                .translate(shape.center)
                .rotate(shape.rotation)
                .invert();
        Vector3f o = toShape.transformPosition(origin, new Vector3f());
        Vector3f d = toShape.transformDirection(direction, new Vector3f());
        return hitLocal(shape, o, d);
    }

    /** {@link #hit} in the shape's own frame: its centre at the origin, unturned. */
    static float hitLocal(PhysicsShape shape, Vector3f o, Vector3f d) {
        return switch (shape.kind) {
            case SPHERE -> sphere(o.x, o.y, o.z, d, shape.radius);
            case CAPSULE -> capsule(o, d, shape.radius, shape.halfHeight);
            case BOX -> box(o, d, shape.halfExtents);
            case CONVEX -> hull(o, d, shape.convexPoints, shape.convexTriangles);
            case TAPERED_CAPSULE -> tapered(o, d, shape.radius, shape.bottomRadius, shape.halfHeight, shape.halfWidth);
        };
    }

    /**
     * Marched along the shape's exact signed distance — the hull of its two end spheres, stretched along X — which never
     * steps past the surface. Not the cloth's own distance, which UE approximates on the cone's slope: that one can
     * overshoot.
     */
    private static float tapered(Vector3f o, Vector3f d, float top, float bottom, float halfHeight, float halfWidth) {
        if (taperedDistance(o.x, o.y, o.z, top, bottom, halfHeight, halfWidth) <= 0) {
            return Float.NaN;
        }
        float length = d.length();
        if (length < 1e-12f) {
            return Float.NaN;
        }
        float reach = 4 * (halfHeight + halfWidth + Math.max(top, bottom)) + o.length();
        float t = 0;
        for (int step = 0; step < 256 && t * length < reach; step++) {
            float distance =
                    taperedDistance(o.x + t * d.x, o.y + t * d.y, o.z + t * d.z, top, bottom, halfHeight, halfWidth);
            if (distance < 1e-5f) {
                return t;
            }
            t += distance / length;
        }
        return Float.NaN;
    }

    /** The hull of a sphere of {@code top} at +halfHeight and one of {@code bottom} at -halfHeight, then widened on X. */
    static float taperedDistance(
            float x, float y, float z, float top, float bottom, float halfHeight, float halfWidth) {
        float px = x - Math.clamp(x, -halfWidth, halfWidth);
        float span = 2 * halfHeight;
        // from the bottom sphere's centre up: a round cone, its slope's normal (a, b) in the (radial, up) plane
        float q = (float) Math.sqrt(px * px + z * z), up = y + halfHeight;
        if (span <= Math.abs(bottom - top)) {
            float lower = (float) Math.sqrt(q * q + up * up) - bottom;
            float upper = (float) Math.sqrt(q * q + (up - span) * (up - span)) - top;
            return Math.min(lower, upper);
        }
        float b = (bottom - top) / span, a = (float) Math.sqrt(1 - b * b);
        float k = -b * q + a * up;
        if (k < 0) {
            return (float) Math.sqrt(q * q + up * up) - bottom;
        }
        if (k > a * span) {
            return (float) Math.sqrt(q * q + (up - span) * (up - span)) - top;
        }
        return a * q + b * up - bottom;
    }

    private static float sphere(float ox, float oy, float oz, Vector3f d, float radius) {
        float a = d.lengthSquared();
        float b = ox * d.x + oy * d.y + oz * d.z;
        float c = ox * ox + oy * oy + oz * oz - radius * radius;
        if (c <= 0 || a <= 0) {
            return Float.NaN;
        }
        float disc = b * b - a * c;
        if (disc < 0) {
            return Float.NaN;
        }
        float t = (-b - (float) Math.sqrt(disc)) / a;
        return t >= 0 ? t : Float.NaN;
    }

    /** Along local Y: the side of the cylinder between the two caps, and the two cap spheres — the first entry of the three. */
    private static float capsule(Vector3f o, Vector3f d, float radius, float halfHeight) {
        float along = Math.max(-halfHeight, Math.min(halfHeight, o.y));
        float dx = o.x, dy = o.y - along, dz = o.z;
        if (dx * dx + dy * dy + dz * dz <= radius * radius) {
            return Float.NaN;
        }
        float best = Float.NaN;
        float a = d.x * d.x + d.z * d.z;
        if (a > 1e-12f) {
            float b = o.x * d.x + o.z * d.z;
            float c = o.x * o.x + o.z * o.z - radius * radius;
            float disc = b * b - a * c;
            if (disc >= 0) {
                float t = (-b - (float) Math.sqrt(disc)) / a;
                float y = o.y + t * d.y;
                if (t >= 0 && y >= -halfHeight && y <= halfHeight) {
                    best = t;
                }
            }
        }
        best = nearer(best, sphere(o.x, o.y - halfHeight, o.z, d, radius));
        return nearer(best, sphere(o.x, o.y + halfHeight, o.z, d, radius));
    }

    private static float box(Vector3f o, Vector3f d, Vector3f half) {
        float near = Float.NEGATIVE_INFINITY, far = Float.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) {
            float oi = o.get(axis), di = d.get(axis), hi = half.get(axis);
            if (Math.abs(di) < 1e-12f) {
                if (oi < -hi || oi > hi) {
                    return Float.NaN;
                }
                continue;
            }
            float t1 = (-hi - oi) / di, t2 = (hi - oi) / di;
            near = Math.max(near, Math.min(t1, t2));
            far = Math.min(far, Math.max(t1, t2));
        }
        return near <= far && near >= 0 ? near : Float.NaN;
    }

    /** A hull is the half-spaces behind its faces: the ray is inside all of them between its last entry and first exit. */
    private static float hull(Vector3f o, Vector3f d, float[] points, int[] triangles) {
        float near = Float.NEGATIVE_INFINITY, far = Float.POSITIVE_INFINITY;
        Vector3f u = new Vector3f(), w = new Vector3f(), n = new Vector3f();
        boolean anyFace = false;
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int a = 3 * triangles[t], b = 3 * triangles[t + 1], c = 3 * triangles[t + 2];
            u.set(points[b] - points[a], points[b + 1] - points[a + 1], points[b + 2] - points[a + 2]);
            w.set(points[c] - points[a], points[c + 1] - points[a + 1], points[c + 2] - points[a + 2]);
            u.cross(w, n);
            if (n.lengthSquared() < 1e-20f) {
                continue;
            }
            anyFace = true;
            float facing = n.dot(d);
            float room = n.x * (points[a] - o.x) + n.y * (points[a + 1] - o.y) + n.z * (points[a + 2] - o.z);
            if (Math.abs(facing) < 1e-12f) {
                if (room < 0) {
                    return Float.NaN;
                }
                continue;
            }
            float at = room / facing;
            if (facing < 0) {
                near = Math.max(near, at);
            } else {
                far = Math.min(far, at);
            }
        }
        return anyFace && near <= far && near >= 0 ? near : Float.NaN;
    }

    private static float nearer(float a, float b) {
        if (Float.isNaN(a)) {
            return b;
        }
        return Float.isNaN(b) || a <= b ? a : b;
    }
}
