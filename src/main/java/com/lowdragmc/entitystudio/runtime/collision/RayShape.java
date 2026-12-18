package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.TriangleTree;
import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import com.lowdragmc.minebox3d.physics.Geometry;
import java.util.Arrays;
import net.minecraft.Util;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * A collider's shape as a ray meets it, worked out here rather than asked of the collision world: what Box3D's own ray
 * cast answers for the same geometry (doc 83 §14.4). A ray starting inside a sphere, capsule, box or hull meets it at
 * once; a mesh is met only on a triangle's front, unless it is two-sided. In the shape's own frame.
 */
public abstract sealed class RayShape {

    /** A sphere round the shape in its own frame: a ray passing outside it is turned away before the shape is asked. */
    final double boundX, boundY, boundZ, boundRadius;

    RayShape(double boundX, double boundY, double boundZ, double boundRadius) {
        this.boundX = boundX;
        this.boundY = boundY;
        this.boundZ = boundZ;
        this.boundRadius = boundRadius;
    }

    /**
     * Whether the ray from {@code o} along {@code d} meets the shape at a fraction of {@code d} under {@code before}
     * (at most 1).
     */
    public abstract boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before);

    /** Whether it can answer now: a mesh's tree is built away from the thread asking, and is not there at first. */
    public boolean ready() {
        return true;
    }

    /** The shape a collider's volume was made of ({@link ColliderComponent#placedShape}); null where there is none. */
    @Nullable
    public static RayShape of(EsShape placed) {
        if (placed.kind == EsShape.Kind.MESH) {
            CollisionMesh triangles = placed.collisionMesh;
            return triangles == null
                    ? null
                    : new Mesh(
                            triangles,
                            ShapeGeometry.size(placed.meshScale.x),
                            ShapeGeometry.size(placed.meshScale.y),
                            ShapeGeometry.size(placed.meshScale.z),
                            placed.meshTwoSided);
        }
        Geometry geometry = ShapeGeometry.of(placed, null);
        return geometry == null ? null : of(geometry);
    }

    /** A convex geometry's; null for a mesh or height field, which need their triangles. */
    @Nullable
    public static RayShape of(Geometry geometry) {
        return switch (geometry) {
            case Geometry.Sphere s -> new Sphere(s.cx(), s.cy(), s.cz(), s.radius());
            case Geometry.Capsule c -> new Capsule(c.ax(), c.ay(), c.az(), c.bx(), c.by(), c.bz(), c.radius());
            case Geometry.Box b -> {
                Box box = new Box(b.hx(), b.hy(), b.hz());
                boolean moved = b.cx() != 0 || b.cy() != 0 || b.cz() != 0 || b.qx() != 0 || b.qy() != 0 || b.qz() != 0;
                yield moved
                        ? new Moved(box, b.cx(), b.cy(), b.cz(), new Quaternionf(b.qx(), b.qy(), b.qz(), b.qw()))
                        : box;
            }
            case Geometry.Hull h -> Hull.of(h.points());
            default -> null;
        };
    }

    /** {@code shape} standing at {@code position}, turned by the unit {@code turn}: a ray asked in the level. */
    public static Placed at(RayShape shape, Vector3d position, Quaternionf turn) {
        return new Placed(shape, position.x, position.y, position.z, turn);
    }

    /** A shape where its volume stands; a ray in the level is turned into the shape's frame and asked there. */
    public static final class Placed {
        private final RayShape shape;
        private final double x, y, z;
        /** Level to shape: the turn's inverse, row by row */
        private final double m00, m01, m02, m10, m11, m12, m20, m21, m22;
        /** The shape's bounding sphere in the level, its radius squared a hair wide */
        private final double boundX, boundY, boundZ, reach;

        private Placed(RayShape shape, double x, double y, double z, Quaternionf turn) {
            this.shape = shape;
            this.x = x;
            this.y = y;
            this.z = z;
            double qx = -turn.x, qy = -turn.y, qz = -turn.z, qw = turn.w;
            m00 = 1 - 2 * (qy * qy + qz * qz);
            m01 = 2 * (qx * qy - qw * qz);
            m02 = 2 * (qx * qz + qw * qy);
            m10 = 2 * (qx * qy + qw * qz);
            m11 = 1 - 2 * (qx * qx + qz * qz);
            m12 = 2 * (qy * qz - qw * qx);
            m20 = 2 * (qx * qz - qw * qy);
            m21 = 2 * (qy * qz + qw * qx);
            m22 = 1 - 2 * (qx * qx + qy * qy);
            double bx = shape.boundX, by = shape.boundY, bz = shape.boundZ;
            boundX = x + m00 * bx + m10 * by + m20 * bz;
            boundY = y + m01 * bx + m11 * by + m21 * bz;
            boundZ = z + m02 * bx + m12 * by + m22 * bz;
            reach = sq(shape.boundRadius + 1.0E-6);
        }

        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            double cx = boundX - ox, cy = boundY - oy, cz = boundZ - oz;
            double along = Math.clamp((cx * dx + cy * dy + cz * dz) / (dx * dx + dy * dy + dz * dz), 0, before);
            if (sq(cx - along * dx) + sq(cy - along * dy) + sq(cz - along * dz) > reach) {
                return false;
            }
            double sx = ox - x, sy = oy - y, sz = oz - z;
            return shape.meets(
                    m00 * sx + m01 * sy + m02 * sz,
                    m10 * sx + m11 * sy + m12 * sz,
                    m20 * sx + m21 * sy + m22 * sz,
                    m00 * dx + m01 * dy + m02 * dz,
                    m10 * dx + m11 * dy + m12 * dz,
                    m20 * dx + m21 * dy + m22 * dz,
                    before);
        }
    }

    public static final class Sphere extends RayShape {
        private final double cx, cy, cz, radius;

        public Sphere(double cx, double cy, double cz, double radius) {
            super(cx, cy, cz, radius);
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.radius = radius;
        }

        @Override
        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            double sx = ox - cx, sy = oy - cy, sz = oz - cz;
            double c = sx * sx + sy * sy + sz * sz - radius * radius;
            return c < 0 || entry(sx, sy, sz, dx, dy, dz, c) < before;
        }
    }

    /** The segment {@code a → b} swept by a sphere of {@code radius}. */
    public static final class Capsule extends RayShape {
        private final double ax, ay, az, bx, by, bz, radius;

        public Capsule(double ax, double ay, double az, double bx, double by, double bz, double radius) {
            super(
                    (ax + bx) / 2,
                    (ay + by) / 2,
                    (az + bz) / 2,
                    Math.sqrt(sq(bx - ax) + sq(by - ay) + sq(bz - az)) / 2 + radius);
            this.ax = ax;
            this.ay = ay;
            this.az = az;
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.radius = radius;
        }

        @Override
        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            double rr = radius * radius;
            double ux = bx - ax, uy = by - ay, uz = bz - az;
            double ll = ux * ux + uy * uy + uz * uz;
            double sx = ox - ax, sy = oy - ay, sz = oz - az;
            double along = ll > 0 ? Math.clamp((sx * ux + sy * uy + sz * uz) / ll, 0, 1) : 0;
            double cx = sx - along * ux, cy = sy - along * uy, cz = sz - along * uz;
            if (cx * cx + cy * cy + cz * cz < rr) {
                return true;
            }
            // outside all three pieces, so the first one entered is the capsule entered
            double first = Math.min(
                    entry(sx, sy, sz, dx, dy, dz, sx * sx + sy * sy + sz * sz - rr),
                    entry(ox - bx, oy - by, oz - bz, dx, dy, dz, sq(ox - bx) + sq(oy - by) + sq(oz - bz) - rr));
            if (ll > 0) {
                double length = Math.sqrt(ll);
                ux /= length;
                uy /= length;
                uz /= length;
                double sOn = sx * ux + sy * uy + sz * uz, dOn = dx * ux + dy * uy + dz * uz;
                double px = sx - sOn * ux, py = sy - sOn * uy, pz = sz - sOn * uz;
                double qx = dx - dOn * ux, qy = dy - dOn * uy, qz = dz - dOn * uz;
                double a = qx * qx + qy * qy + qz * qz;
                double b = px * qx + py * qy + pz * qz;
                double c = px * px + py * py + pz * pz - rr;
                double disc = b * b - a * c;
                if (a > 0 && c >= 0 && b < 0 && disc >= 0) {
                    double t = (-b - Math.sqrt(disc)) / a;
                    double h = sOn + t * dOn;
                    if (h >= 0 && h <= length) {
                        first = Math.min(first, t);
                    }
                }
            }
            return first < before;
        }
    }

    /** A shape away from the origin of the frame it is asked in: Box3D's box has a centre and a turn of its own. */
    private static final class Moved extends RayShape {
        private final Placed frame;

        Moved(RayShape shape, double cx, double cy, double cz, Quaternionf turn) {
            this(new Placed(shape, cx, cy, cz, turn), shape.boundRadius);
        }

        private Moved(Placed frame, double radius) {
            super(frame.boundX, frame.boundY, frame.boundZ, radius);
            this.frame = frame;
        }

        @Override
        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            return frame.meets(ox, oy, oz, dx, dy, dz, before);
        }
    }

    /** Half extents {@code h}, at the origin. */
    public static final class Box extends RayShape {
        private final double hx, hy, hz;

        public Box(double hx, double hy, double hz) {
            super(0, 0, 0, Math.sqrt(hx * hx + hy * hy + hz * hz));
            this.hx = hx;
            this.hy = hy;
            this.hz = hz;
        }

        @Override
        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            double near = 0, far = before;
            for (int axis = 0; axis < 3; axis++) {
                double o = axis == 0 ? ox : axis == 1 ? oy : oz;
                double d = axis == 0 ? dx : axis == 1 ? dy : dz;
                double h = axis == 0 ? hx : axis == 1 ? hy : hz;
                if (d == 0) {
                    if (o < -h || o > h) {
                        return false;
                    }
                    continue;
                }
                double t0 = (-h - o) / d, t1 = (h - o) / d;
                near = Math.max(near, Math.min(t0, t1));
                far = Math.min(far, Math.max(t0, t1));
                if (near > far) {
                    return false;
                }
            }
            return near < before;
        }
    }

    /** Outward planes {@code n · p = offset}, four doubles each: inside is below them all. */
    public static final class Hull extends RayShape {
        private final double[] planes;

        Hull(double[] planes, double[] bound) {
            super(bound[0], bound[1], bound[2], bound[3]);
            this.planes = planes;
        }

        /** The hull of {@code points} ({@code [x, y, z]} each); null when they span no volume. */
        @Nullable
        public static Hull of(float[] points) {
            int count = points.length / 3;
            QuickHull.Hull hull = QuickHull.build(points, count, Math.max(count, 4));
            if (hull == null) {
                return null;
            }
            float[] v = hull.vertices();
            int[] tri = hull.triangles();
            double[] planes = new double[tri.length / 3 * 4];
            int made = 0;
            for (int t = 0; t + 2 < tri.length; t += 3) {
                int a = tri[t] * 3, b = tri[t + 1] * 3, c = tri[t + 2] * 3;
                double ux = v[b] - v[a], uy = v[b + 1] - v[a + 1], uz = v[b + 2] - v[a + 2];
                double wx = v[c] - v[a], wy = v[c + 1] - v[a + 1], wz = v[c + 2] - v[a + 2];
                double nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
                double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (!(length > 0)) {
                    continue;
                }
                nx /= length;
                ny /= length;
                nz /= length;
                double offset = nx * v[a] + ny * v[a + 1] + nz * v[a + 2];
                if (!known(planes, made, nx, ny, nz, offset)) {
                    planes[made * 4] = nx;
                    planes[made * 4 + 1] = ny;
                    planes[made * 4 + 2] = nz;
                    planes[made * 4 + 3] = offset;
                    made++;
                }
            }
            return made < 4 ? null : new Hull(Arrays.copyOf(planes, made * 4), around(v));
        }

        /** The sphere round the box round {@code points}: centre and radius. */
        private static double[] around(float[] points) {
            double[] box = {
                Double.POSITIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                Double.NEGATIVE_INFINITY
            };
            for (int i = 0; i + 2 < points.length; i += 3) {
                for (int k = 0; k < 3; k++) {
                    box[k] = Math.min(box[k], points[i + k]);
                    box[k + 3] = Math.max(box[k + 3], points[i + k]);
                }
            }
            return new double[] {
                (box[0] + box[3]) / 2,
                (box[1] + box[4]) / 2,
                (box[2] + box[5]) / 2,
                Math.sqrt(sq(box[3] - box[0]) + sq(box[4] - box[1]) + sq(box[5] - box[2])) / 2
            };
        }

        /** A face of several triangles is one plane to clip by. */
        private static boolean known(double[] planes, int count, double nx, double ny, double nz, double offset) {
            for (int i = 0; i < count; i++) {
                int at = i * 4;
                if (planes[at] * nx + planes[at + 1] * ny + planes[at + 2] * nz > 1 - 1.0E-9
                        && Math.abs(planes[at + 3] - offset) < 1.0E-7 * (1 + Math.abs(offset))) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            double lower = 0, upper = before;
            for (int at = 0; at < planes.length; at += 4) {
                double nx = planes[at], ny = planes[at + 1], nz = planes[at + 2];
                double distance = planes[at + 3] - (nx * ox + ny * oy + nz * oz);
                double towards = nx * dx + ny * dy + nz * dz;
                if (towards == 0) {
                    if (distance < 0) {
                        return false;
                    }
                    continue;
                }
                double t = distance / towards;
                if (towards < 0) {
                    lower = Math.max(lower, t);
                } else {
                    upper = Math.min(upper, t);
                }
                if (upper < lower) {
                    return false;
                }
            }
            return lower < before;
        }
    }

    /** Triangles scaled per axis; the ray is unscaled into the mesh's own space, where a fraction along it is the same. */
    public static final class Mesh extends RayShape {
        private final CollisionMesh triangles;
        private final double sx, sy, sz;
        private final boolean twoSided;

        @Nullable
        private TriangleTree tree;

        /** The tree's walk, kept: one collider's, asked only on its level's thread. */
        private final int[] stack = new int[TriangleTree.STACK];

        public Mesh(CollisionMesh triangles, double sx, double sy, double sz, boolean twoSided) {
            super(
                    (triangles.minX() + triangles.maxX()) / 2 * sx,
                    (triangles.minY() + triangles.maxY()) / 2 * sy,
                    (triangles.minZ() + triangles.maxZ()) / 2 * sz,
                    Math.sqrt(sq((triangles.maxX() - triangles.minX()) * sx)
                                    + sq((triangles.maxY() - triangles.minY()) * sy)
                                    + sq((triangles.maxZ() - triangles.minZ()) * sz))
                            / 2);
            this.triangles = triangles;
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.twoSided = twoSided;
        }

        @Override
        public boolean ready() {
            if (tree == null) {
                tree = TriangleTree.ready(triangles, Util.backgroundExecutor());
            }
            return tree != null;
        }

        @Override
        public boolean meets(double ox, double oy, double oz, double dx, double dy, double dz, double before) {
            TriangleTree built = tree;
            // two-sided is Box3D's mesh with each triangle again turned round: either side meets
            return built != null
                    && built.ray(ox / sx, oy / sy, oz / sz, dx / sx, dy / sy, dz / sz, before, twoSided, stack);
        }
    }

    /**
     * Where a ray from outside a sphere at the origin first meets it ({@code c}: the start's squared distance less the
     * squared radius); infinite when it does not.
     */
    private static double entry(double sx, double sy, double sz, double dx, double dy, double dz, double c) {
        double b = sx * dx + sy * dy + sz * dz;
        if (b >= 0) {
            return Double.POSITIVE_INFINITY; // outside and moving off
        }
        double a = dx * dx + dy * dy + dz * dz;
        double disc = b * b - a * c;
        return disc < 0 ? Double.POSITIVE_INFINITY : (-b - Math.sqrt(disc)) / a;
    }

    private static double sq(double value) {
        return value * value;
    }
}
