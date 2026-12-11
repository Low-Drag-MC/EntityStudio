package com.lowdragmc.entitystudio.core.collision.gen;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.collision.Triangles;
import java.util.SplittableRandom;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * One shape fitted to a model, in the model's own space: what it is, how far a place is outside it, and places drawn
 * evenly over its surface and through its volume, which is how it is measured against the model.
 */
public sealed interface Fit permits Fit.Sphere, Fit.Capsule, Fit.Box, Fit.Hull {

    EsShape.Kind kind();

    /** How far the place is outside the shape; 0 inside. */
    double outside(double x, double y, double z);

    /**
     * A place drawn evenly over the surface, or through the volume, into {@code out}. {@code first}, in [0, 1), takes
     * the place of the first random number — which face, how high — so a caller can spread a run of draws over its
     * strata, which is what keeps two hulls of nearly the same emptiness from trading places on luck.
     */
    void sample(SplittableRandom random, double first, boolean surface, double[] out);

    /** Moves a place {@code by} further in, toward the shape's middle — and no further than it. */
    void inset(double[] at, double by);

    double volume();

    /** The shape for a collider, centred on its own origin. */
    EsShape shape();

    /** Where the collider's origin goes in the model's space. */
    Vector3f offset();

    /** The collider's turn in degrees, in the order the collider applies it — Y, then X, then Z. */
    Vector3f rotationDegrees();

    /** A sphere. */
    record Sphere(Vector3d centre, double radius) implements Fit {

        @Override
        public EsShape.Kind kind() {
            return EsShape.Kind.SPHERE;
        }

        @Override
        public double outside(double x, double y, double z) {
            return Math.max(0, centre.distance(x, y, z) - radius);
        }

        @Override
        public void sample(SplittableRandom random, double first, boolean surface, double[] out) {
            direction(first, random, out);
            double reach = surface ? radius : radius * Math.cbrt(random.nextDouble());
            out[0] = centre.x + out[0] * reach;
            out[1] = centre.y + out[1] * reach;
            out[2] = centre.z + out[2] * reach;
        }

        @Override
        public void inset(double[] at, double by) {
            toward(at, centre.x, centre.y, centre.z, by);
        }

        @Override
        public double volume() {
            return 4.0 / 3.0 * Math.PI * radius * radius * radius;
        }

        @Override
        public EsShape shape() {
            return EsShape.sphere(EsShape.clampRadius((float) radius));
        }

        @Override
        public Vector3f offset() {
            return new Vector3f((float) centre.x, (float) centre.y, (float) centre.z);
        }

        @Override
        public Vector3f rotationDegrees() {
            return new Vector3f();
        }
    }

    /** A capsule: {@code radius} about the segment {@code halfHeight} either way of the centre along the turned Y. */
    record Capsule(Vector3d centre, Quaterniond rotation, double radius, double halfHeight) implements Fit {

        @Override
        public EsShape.Kind kind() {
            return EsShape.Kind.CAPSULE;
        }

        @Override
        public double outside(double x, double y, double z) {
            Vector3d local = rotation.transformInverse(new Vector3d(x, y, z).sub(centre));
            double along = Math.max(-halfHeight, Math.min(halfHeight, local.y));
            double dy = local.y - along;
            return Math.max(0, Math.sqrt(local.x * local.x + dy * dy + local.z * local.z) - radius);
        }

        @Override
        public void sample(SplittableRandom random, double first, boolean surface, double[] out) {
            Vector3d local = new Vector3d();
            if (surface) {
                double side = 4 * Math.PI * radius * halfHeight;
                double caps = 4 * Math.PI * radius * radius;
                if (random.nextDouble() * (side + caps) < side) {
                    double angle = random.nextDouble() * 2 * Math.PI;
                    local.set(Math.cos(angle) * radius, (first * 2 - 1) * halfHeight, Math.sin(angle) * radius);
                } else {
                    direction(first, random, out);
                    local.set(out[0] * radius, out[1] * radius, out[2] * radius);
                    local.y += local.y >= 0 ? halfHeight : -halfHeight;
                }
            } else {
                // drawn from the box around it until one lands inside, which is most of them
                while (true) {
                    local.set(
                            (random.nextDouble() * 2 - 1) * radius,
                            (random.nextDouble() * 2 - 1) * (halfHeight + radius),
                            (random.nextDouble() * 2 - 1) * radius);
                    double along = Math.max(-halfHeight, Math.min(halfHeight, local.y));
                    double dy = local.y - along;
                    if (local.x * local.x + dy * dy + local.z * local.z <= radius * radius) {
                        break;
                    }
                }
            }
            rotation.transform(local).add(centre);
            out[0] = local.x;
            out[1] = local.y;
            out[2] = local.z;
        }

        @Override
        public void inset(double[] at, double by) {
            // toward the nearest point of the segment it is swept along
            Vector3d local = rotation.transformInverse(new Vector3d(at[0], at[1], at[2]).sub(centre));
            Vector3d core = rotation.transform(new Vector3d(0, Math.max(-halfHeight, Math.min(halfHeight, local.y)), 0))
                    .add(centre);
            toward(at, core.x, core.y, core.z, by);
        }

        @Override
        public double volume() {
            return Math.PI * radius * radius * (2 * halfHeight) + 4.0 / 3.0 * Math.PI * radius * radius * radius;
        }

        @Override
        public EsShape shape() {
            return EsShape.capsule(EsShape.clampRadius((float) radius), EsShape.clampHalfHeight((float) halfHeight));
        }

        @Override
        public Vector3f offset() {
            return new Vector3f((float) centre.x, (float) centre.y, (float) centre.z);
        }

        @Override
        public Vector3f rotationDegrees() {
            return degrees(rotation);
        }
    }

    /** A box: {@code half} along each of the turned axes from the centre. */
    record Box(Vector3d centre, Quaterniond rotation, Vector3d half) implements Fit {

        @Override
        public EsShape.Kind kind() {
            return EsShape.Kind.BOX;
        }

        @Override
        public double outside(double x, double y, double z) {
            Vector3d local = rotation.transformInverse(new Vector3d(x, y, z).sub(centre));
            double dx = Math.max(Math.abs(local.x) - half.x, 0);
            double dy = Math.max(Math.abs(local.y) - half.y, 0);
            double dz = Math.max(Math.abs(local.z) - half.z, 0);
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        @Override
        public void sample(SplittableRandom random, double first, boolean surface, double[] out) {
            Vector3d local = new Vector3d(
                    ((surface ? random.nextDouble() : first) * 2 - 1) * half.x,
                    (random.nextDouble() * 2 - 1) * half.y,
                    (random.nextDouble() * 2 - 1) * half.z);
            if (surface) {
                double ax = half.y * half.z, ay = half.x * half.z, az = half.x * half.y;
                double pick = first * (ax + ay + az);
                double sign = random.nextBoolean() ? 1 : -1;
                if (pick < ax) {
                    local.x = sign * half.x;
                } else if (pick < ax + ay) {
                    local.y = sign * half.y;
                } else {
                    local.z = sign * half.z;
                }
            }
            rotation.transform(local).add(centre);
            out[0] = local.x;
            out[1] = local.y;
            out[2] = local.z;
        }

        @Override
        public void inset(double[] at, double by) {
            toward(at, centre.x, centre.y, centre.z, by);
        }

        @Override
        public double volume() {
            return 8 * half.x * half.y * half.z;
        }

        @Override
        public EsShape shape() {
            return EsShape.box(
                    EsShape.clampRadius((float) half.x),
                    EsShape.clampRadius((float) half.y),
                    EsShape.clampRadius((float) half.z));
        }

        @Override
        public Vector3f offset() {
            return new Vector3f((float) centre.x, (float) centre.y, (float) centre.z);
        }

        @Override
        public Vector3f rotationDegrees() {
            return degrees(rotation);
        }
    }

    /**
     * A convex hull: its corners and its faces over them, counter-clockwise from outside, already in the model's space
     * — so the collider sits at the object's origin, unturned, and a stretched object stretches it exactly.
     */
    record Hull(float[] points, int[] triangles) implements Fit {

        @Override
        public EsShape.Kind kind() {
            return EsShape.Kind.CONVEX;
        }

        @Override
        public double outside(double x, double y, double z) {
            boolean beyond = false;
            for (int t = 0; t + 2 < triangles.length && !beyond; t += 3) {
                beyond = facing(t, x, y, z) > 1.0e-9;
            }
            if (!beyond) {
                return 0;
            }
            double best = Double.MAX_VALUE;
            for (int t = 0; t + 2 < triangles.length; t += 3) {
                int a = triangles[t] * 3, b = triangles[t + 1] * 3, c = triangles[t + 2] * 3;
                best = Math.min(
                        best,
                        Triangles.distanceSqr(
                                x,
                                y,
                                z,
                                points[a],
                                points[a + 1],
                                points[a + 2],
                                points[b],
                                points[b + 1],
                                points[b + 2],
                                points[c],
                                points[c + 1],
                                points[c + 2]));
            }
            return Math.sqrt(best);
        }

        /** How far in front of face {@code t} (its first index) the place is, along its unit normal. */
        private double facing(int t, double x, double y, double z) {
            int a = triangles[t] * 3, b = triangles[t + 1] * 3, c = triangles[t + 2] * 3;
            double ux = points[b] - points[a], uy = points[b + 1] - points[a + 1], uz = points[b + 2] - points[a + 2];
            double vx = points[c] - points[a], vy = points[c + 1] - points[a + 1], vz = points[c + 2] - points[a + 2];
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length == 0) {
                return -1;
            }
            return (nx * (x - points[a]) + ny * (y - points[a + 1]) + nz * (z - points[a + 2])) / length;
        }

        @Override
        public void sample(SplittableRandom random, double first, boolean surface, double[] out) {
            double cx = 0, cy = 0, cz = 0;
            int corners = points.length / 3;
            for (int i = 0; i < corners; i++) {
                cx += points[i * 3];
                cy += points[i * 3 + 1];
                cz += points[i * 3 + 2];
            }
            cx /= corners;
            cy /= corners;
            cz /= corners;
            int faces = triangles.length / 3;
            double[] weight = new double[faces];
            double total = 0;
            for (int f = 0; f < faces; f++) {
                int a = triangles[f * 3] * 3, b = triangles[f * 3 + 1] * 3, c = triangles[f * 3 + 2] * 3;
                double ux = points[b] - points[a],
                        uy = points[b + 1] - points[a + 1],
                        uz = points[b + 2] - points[a + 2];
                double vx = points[c] - points[a],
                        vy = points[c + 1] - points[a + 1],
                        vz = points[c + 2] - points[a + 2];
                double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
                weight[f] = surface
                        ? Math.sqrt(nx * nx + ny * ny + nz * nz)
                        // the cone from the middle to the face: its volume, six times over
                        : Math.max(0, nx * (points[a] - cx) + ny * (points[a + 1] - cy) + nz * (points[a + 2] - cz));
                total += weight[f];
            }
            double pick = first * total;
            int f = 0;
            while (f < faces - 1 && pick > weight[f]) {
                pick -= weight[f];
                f++;
            }
            int a = triangles[f * 3] * 3, b = triangles[f * 3 + 1] * 3, c = triangles[f * 3 + 2] * 3;
            double s = random.nextDouble(), t = random.nextDouble();
            if (s + t > 1) {
                s = 1 - s;
                t = 1 - t;
            }
            double px = points[a] + s * (points[b] - points[a]) + t * (points[c] - points[a]);
            double py = points[a + 1] + s * (points[b + 1] - points[a + 1]) + t * (points[c + 1] - points[a + 1]);
            double pz = points[a + 2] + s * (points[b + 2] - points[a + 2]) + t * (points[c + 2] - points[a + 2]);
            if (!surface) {
                // evenly through the cone: a distance from the apex that grows as the cube root
                double reach = Math.cbrt(random.nextDouble());
                px = cx + (px - cx) * reach;
                py = cy + (py - cy) * reach;
                pz = cz + (pz - cz) * reach;
            }
            out[0] = px;
            out[1] = py;
            out[2] = pz;
        }

        @Override
        public void inset(double[] at, double by) {
            double cx = 0, cy = 0, cz = 0;
            int corners = points.length / 3;
            for (int i = 0; i < corners; i++) {
                cx += points[i * 3];
                cy += points[i * 3 + 1];
                cz += points[i * 3 + 2];
            }
            toward(at, cx / corners, cy / corners, cz / corners, by);
        }

        @Override
        public double volume() {
            double sum = 0;
            for (int t = 0; t + 2 < triangles.length; t += 3) {
                int a = triangles[t] * 3, b = triangles[t + 1] * 3, c = triangles[t + 2] * 3;
                double bx = points[b], by = points[b + 1], bz = points[b + 2];
                double cx = points[c], cy = points[c + 1], cz = points[c + 2];
                sum += points[a] * (by * cz - bz * cy)
                        + points[a + 1] * (bz * cx - bx * cz)
                        + points[a + 2] * (bx * cy - by * cx);
            }
            return sum / 6;
        }

        @Override
        public EsShape shape() {
            return EsShape.convex(points, triangles);
        }

        @Override
        public Vector3f offset() {
            return new Vector3f();
        }

        @Override
        public Vector3f rotationDegrees() {
            return new Vector3f();
        }
    }

    private static void toward(double[] at, double x, double y, double z, double by) {
        double dx = x - at[0], dy = y - at[1], dz = z - at[2];
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double f = length <= by ? 1 : by / length;
        at[0] += dx * f;
        at[1] += dy * f;
        at[2] += dz * f;
    }

    /** A direction drawn evenly over the sphere, {@code first} its height, into the first three of {@code out}. */
    private static void direction(double first, SplittableRandom random, double[] out) {
        double z = first * 2 - 1;
        double angle = random.nextDouble() * 2 * Math.PI;
        double ring = Math.sqrt(Math.max(0, 1 - z * z));
        out[0] = ring * Math.cos(angle);
        out[1] = ring * Math.sin(angle);
        out[2] = z;
    }

    /** The turn as the collider stores it: degrees, Y then X then Z, with a hair's breadth read as none. */
    private static Vector3f degrees(Quaterniond rotation) {
        Vector3f radians = new Quaternionf(rotation).getEulerAnglesYXZ(new Vector3f());
        Vector3f out = new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y), (float)
                Math.toDegrees(radians.z));
        if (Math.abs(out.x) < 1.0e-3f) out.x = 0;
        if (Math.abs(out.y) < 1.0e-3f) out.y = 0;
        if (Math.abs(out.z) < 1.0e-3f) out.z = 0;
        return out;
    }
}
