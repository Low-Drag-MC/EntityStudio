package com.lowdragmc.entitystudio.core.physics;

import com.lowdragmc.entitystudio.core.util.Rotations;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Whether two of a physics asset's shapes overlap where their bones put them — GJK on the shapes' support functions, exact for
 * every kind (a sphere and a capsule are their own support, not a hull). What UE's generator asks of each pair in the bind
 * pose to keep the overlapping ones from colliding, and what the editor warns about.
 */
public final class ShapeOverlap {

    private static final int MAX_ITERATIONS = 64;

    /** A shape placed in one space: its kind's support in a direction. */
    private static final class Placed {
        final PhysicsShape shape;
        final Vector3d center = new Vector3d();
        final Quaternionf rotation = new Quaternionf();
        final Quaternionf inverse = new Quaternionf();
        final float scale;

        Placed(PhysicsShape shape, Matrix4fc boneToSpace) {
            this.shape = shape;
            Vector3f c = boneToSpace.transformPosition(shape.center, new Vector3f());
            center.set(c.x, c.y, c.z);
            Rotations.of(boneToSpace, rotation).mul(shape.rotation);
            rotation.conjugate(inverse);
            Vector3f s = boneToSpace.getScale(new Vector3f());
            scale = Math.max(Math.abs(s.x), Math.max(Math.abs(s.y), Math.abs(s.z)));
        }

        /** The farthest point along {@code d}. */
        void support(Vector3d d, Vector3d dest) {
            Vector3f local = inverse.transform((float) d.x, (float) d.y, (float) d.z, new Vector3f());
            Vector3f p = new Vector3f();
            switch (shape.kind) {
                case SPHERE -> {
                    if (local.lengthSquared() > 0) {
                        p.set(local).normalize(shape.radius);
                    }
                }
                case CAPSULE -> {
                    p.set(0, local.y >= 0 ? shape.halfHeight : -shape.halfHeight, 0);
                    if (local.lengthSquared() > 0) {
                        p.add(new Vector3f(local).normalize(shape.radius));
                    }
                }
                case TAPERED_CAPSULE -> {
                    // the hull of its two end spheres: whichever reaches further along d, then the width's side
                    float length = local.length();
                    float top = shape.halfHeight * local.y + shape.radius * length;
                    float bottom = -shape.halfHeight * local.y + shape.bottomRadius * length;
                    boolean upper = top >= bottom;
                    p.set(0, upper ? shape.halfHeight : -shape.halfHeight, 0);
                    if (length > 0) {
                        p.add(new Vector3f(local).normalize(upper ? shape.radius : shape.bottomRadius));
                    }
                    p.x += Math.signum(local.x) * shape.halfWidth;
                }
                case BOX ->
                    p.set(
                            local.x >= 0 ? shape.halfExtents.x : -shape.halfExtents.x,
                            local.y >= 0 ? shape.halfExtents.y : -shape.halfExtents.y,
                            local.z >= 0 ? shape.halfExtents.z : -shape.halfExtents.z);
                case CONVEX -> {
                    float[] points = shape.convexPoints;
                    float best = Float.NEGATIVE_INFINITY;
                    for (int i = 0; i + 2 < points.length; i += 3) {
                        float dot = points[i] * local.x + points[i + 1] * local.y + points[i + 2] * local.z;
                        if (dot > best) {
                            best = dot;
                            p.set(points[i], points[i + 1], points[i + 2]);
                        }
                    }
                }
            }
            rotation.transform(p.mul(scale));
            dest.set(center.x + p.x, center.y + p.y, center.z + p.z);
        }
    }

    private ShapeOverlap() {}

    /** Whether shape {@code a} on a bone at {@code aToSpace} and {@code b} at {@code bToSpace} overlap; touching counts. */
    public static boolean overlaps(PhysicsShape a, Matrix4fc aToSpace, PhysicsShape b, Matrix4fc bToSpace) {
        Placed first = new Placed(a, aToSpace);
        Placed second = new Placed(b, bToSpace);
        Vector3d[] simplex = {new Vector3d(), new Vector3d(), new Vector3d(), new Vector3d()};
        Vector3d d = new Vector3d(second.center).sub(first.center);
        if (d.lengthSquared() < 1.0e-12) {
            d.set(1, 0, 0);
        }
        Vector3d point = new Vector3d();
        support(first, second, d, point);
        simplex[0].set(point);
        int size = 1;
        d.set(point).negate();
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            if (d.lengthSquared() < 1.0e-20) {
                return true;
            }
            support(first, second, d, point);
            if (point.dot(d) < 0) {
                return false;
            }
            for (int k = size; k > 0; k--) {
                simplex[k].set(simplex[k - 1]);
            }
            simplex[0].set(point);
            size++;
            size = nearest(simplex, size, d);
            if (size == 0) {
                return true;
            }
        }
        // still closing in on the origin after all that: as good as touching
        return true;
    }

    /** The Minkowski difference's support: a's farthest along d less b's farthest against it. */
    private static void support(Placed a, Placed b, Vector3d d, Vector3d dest) {
        Vector3d p = new Vector3d();
        a.support(d, dest);
        b.support(new Vector3d(d).negate(), p);
        dest.sub(p);
    }

    /**
     * Keeps the part of the simplex nearest the origin, newest point first, and the direction toward the origin from it;
     * returns its size, 0 once the origin is inside.
     */
    private static int nearest(Vector3d[] s, int size, Vector3d d) {
        Vector3d a = s[0];
        Vector3d ao = new Vector3d(a).negate();
        if (size == 2) {
            Vector3d ab = new Vector3d(s[1]).sub(a);
            if (ab.dot(ao) > 0) {
                ab.cross(ao, d).cross(ab);
                return 2;
            }
            d.set(ao);
            return 1;
        }
        if (size == 3) {
            return triangle(s, a, ao, d);
        }
        // a tetrahedron: the origin is inside unless outside one of the three faces at a
        Vector3d b = s[1], c = s[2], e = s[3];
        Vector3d ab = new Vector3d(b).sub(a), ac = new Vector3d(c).sub(a), ae = new Vector3d(e).sub(a);
        Vector3d abc = ab.cross(ac, new Vector3d());
        Vector3d ace = ac.cross(ae, new Vector3d());
        Vector3d aeb = ae.cross(ab, new Vector3d());
        // the faces' normals point away from the fourth point
        if (abc.dot(ae) > 0) {
            abc.negate();
        }
        if (ace.dot(ab) > 0) {
            ace.negate();
        }
        if (aeb.dot(ac) > 0) {
            aeb.negate();
        }
        // s holds its own vectors, so a point moved over another is copied out first
        if (abc.dot(ao) > 0) {
            return triangle(s, a, ao, d);
        }
        if (ace.dot(ao) > 0) {
            s[1].set(c);
            s[2].set(e);
            return triangle(s, a, ao, d);
        }
        if (aeb.dot(ao) > 0) {
            Vector3d oldB = new Vector3d(b);
            s[1].set(e);
            s[2].set(oldB);
            return triangle(s, a, ao, d);
        }
        return 0;
    }

    private static int triangle(Vector3d[] s, Vector3d a, Vector3d ao, Vector3d d) {
        Vector3d b = s[1], c = s[2];
        Vector3d ab = new Vector3d(b).sub(a), ac = new Vector3d(c).sub(a);
        Vector3d abc = ab.cross(ac, new Vector3d());
        if (new Vector3d(abc).cross(ac).dot(ao) > 0) {
            if (ac.dot(ao) > 0) {
                s[1].set(c);
                ac.cross(ao, d).cross(ac);
                return 2;
            }
            return edge(s, a, ab, ao, d);
        }
        if (new Vector3d(ab).cross(abc).dot(ao) > 0) {
            return edge(s, a, ab, ao, d);
        }
        if (abc.dot(ao) > 0) {
            d.set(abc);
            return 3;
        }
        // below the triangle: keep it, wound the other way round
        Vector3d swap = new Vector3d(b);
        s[1].set(c);
        s[2].set(swap);
        d.set(abc).negate();
        return 3;
    }

    private static int edge(Vector3d[] s, Vector3d a, Vector3d ab, Vector3d ao, Vector3d d) {
        if (ab.dot(ao) > 0) {
            ab.cross(ao, d).cross(ab);
            return 2;
        }
        d.set(ao);
        return 1;
    }
}
