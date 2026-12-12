package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.core.physics.gen.QuickHull;
import com.lowdragmc.entitystudio.runtime.collision.ShapeGeometry;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.MassData;
import org.joml.Matrix3f;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * What shapes weigh at a density of 1, worked out from what they are rather than read off a body: where a side keeps no
 * body of them (a client's root rigid body, whose body is the server's copy). Box3D's formulas, so the same to their
 * rounding as a body of them would weigh ({@code b3ComputeCapsuleMass}, a box as its hull, a sphere, a hull summed over
 * its faces).
 *
 * <p>Summed with {@link #add} into a {@link MassData} that holds, until {@link #finish}, the mass, the mass times the
 * centre, and the inertia about the frame's origin.
 */
final class ShapeMass {

    private ShapeMass() {}

    /** Sums of nothing yet. */
    static MassData begin() {
        MassData sums = new MassData().set(0, 0, 0, 0);
        sums.inertia.zero();
        return sums;
    }

    /** {@code shape}, its origin at {@code centre} and turned by {@code turn} in the frame, added to {@code sums}. */
    static void add(EsShape shape, Vector3fc centre, Quaternionfc turn, MassData sums) {
        Matrix3f inertia = new Matrix3f();
        // where its own centre of mass is in its own frame: away from its origin only for a hull
        Vector3f own = new Vector3f();
        float mass =
                switch (shape.kind) {
                    case SPHERE -> {
                        float r = ShapeGeometry.size(shape.radius);
                        float m = (float) (4.0 / 3.0 * Math.PI) * r * r * r;
                        inertia.scaling(0.4f * m * r * r);
                        yield m;
                    }
                    case CAPSULE -> {
                        float r = ShapeGeometry.size(shape.radius);
                        float length = Float.isFinite(shape.halfHeight) ? 2f * Math.max(shape.halfHeight, 0f) : 0f;
                        float cylinder = (float) Math.PI * r * r * length;
                        float sphere = (float) (4.0 / 3.0 * Math.PI) * r * r * r;
                        // the cylinder's and the sphere's own, the two halves of the sphere then moved out to the ends
                        float across = cylinder * (3f * r * r + length * length) / 12f
                                + 0.4f * sphere * r * r
                                + 0.125f * sphere * (3f * r + 2f * length) * length;
                        float along = 0.5f * cylinder * r * r + 0.4f * sphere * r * r;
                        inertia.scaling(across, along, across);
                        yield cylinder + sphere;
                    }
                    case BOX ->
                        box(
                                ShapeGeometry.size(shape.halfExtents.x),
                                ShapeGeometry.size(shape.halfExtents.y),
                                ShapeGeometry.size(shape.halfExtents.z),
                                inertia);
                    case CONVEX -> convex(shape, own, inertia);
                    // never part of a body: RigidBodyComponent leaves a mesh collider out
                    case MESH -> 0f;
                };
        if (!(mass > 0)) {
            return;
        }
        // turned into the frame, then moved to its origin
        Vector3f middle = turn.transform(own, new Vector3f()).add(centre);
        Matrix3f rotation = new Matrix3f().rotation(turn);
        inertia.set(new Matrix3f(rotation).mul(inertia).mul(rotation.transpose()));
        float cx = middle.x;
        float cy = middle.y;
        float cz = middle.z;
        float squared = cx * cx + cy * cy + cz * cz;
        inertia.m00 += mass * (squared - cx * cx);
        inertia.m11 += mass * (squared - cy * cy);
        inertia.m22 += mass * (squared - cz * cz);
        inertia.m01 -= mass * cx * cy;
        inertia.m10 -= mass * cx * cy;
        inertia.m02 -= mass * cx * cz;
        inertia.m20 -= mass * cx * cz;
        inertia.m12 -= mass * cy * cz;
        inertia.m21 -= mass * cy * cz;
        sums.mass += mass;
        sums.centerX += mass * cx;
        sums.centerY += mass * cy;
        sums.centerZ += mass * cz;
        sums.inertia.add(inertia);
    }

    /** A box of these half sizes about its middle: its mass, its inertia into {@code inertia}. */
    private static float box(float x, float y, float z, Matrix3f inertia) {
        float mass = 8f * x * y * z;
        inertia.scaling(mass / 3f * (y * y + z * z), mass / 3f * (x * x + z * z), mass / 3f * (x * x + y * y));
        return mass;
    }

    /**
     * The hull its body is made of — or the box around its points where Box3D makes none ({@link ShapeGeometry}) —
     * weighed as Box3D weighs a hull: summed over its faces from its first corner ({@code b3UpdateHullBulkProperties},
     * M. Kallay's "Computing the Moment of Inertia of a Solid Defined by a Triangle Mesh"). Its centre into
     * {@code own}, its inertia about that centre into {@code inertia}.
     */
    private static float convex(EsShape shape, Vector3f own, Matrix3f inertia) {
        Geometry made = ShapeGeometry.of(shape, null);
        if (made instanceof Geometry.Box box) {
            // the box around points is never turned
            own.set(box.cx(), box.cy(), box.cz());
            return box(box.hx(), box.hy(), box.hz(), inertia);
        }
        if (!(made instanceof Geometry.Hull hull)) {
            return 0f;
        }
        // the faces of Box3D's hull: its corners are all corners, so any triangles over them make the same solid
        QuickHull.Hull faces = QuickHull.build(hull.points(), hull.vertexCount(), Geometry.Hull.MAX_VERTICES);
        if (faces == null) {
            return 0f;
        }
        float[] p = faces.vertices();
        int[] triangles = faces.triangles();
        double ox = p[0], oy = p[1], oz = p[2];
        double volume = 0, sx = 0, sy = 0, sz = 0;
        double xx = 0, yy = 0, zz = 0, xy = 0, xz = 0, yz = 0;
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int a = 3 * triangles[t], b = 3 * triangles[t + 1], c = 3 * triangles[t + 2];
            double x1 = p[a] - ox, y1 = p[a + 1] - oy, z1 = p[a + 2] - oz;
            double x2 = p[b] - ox, y2 = p[b + 1] - oy, z2 = p[b + 2] - oz;
            double x3 = p[c] - ox, y3 = p[c + 1] - oy, z3 = p[c + 2] - oz;
            double det = x1 * (y2 * z3 - z2 * y3) - y1 * (x2 * z3 - z2 * x3) + z1 * (x2 * y3 - y2 * x3);
            double x4 = x1 + x2 + x3, y4 = y1 + y2 + y3, z4 = z1 + z2 + z3;
            volume += det;
            sx += det * x4;
            sy += det * y4;
            sz += det * z4;
            xx += det * (x1 * x1 + x2 * x2 + x3 * x3 + x4 * x4);
            yy += det * (y1 * y1 + y2 * y2 + y3 * y3 + y4 * y4);
            zz += det * (z1 * z1 + z2 * z2 + z3 * z3 + z4 * z4);
            xy += det * (x1 * y1 + x2 * y2 + x3 * y3 + x4 * y4);
            xz += det * (x1 * z1 + x2 * z2 + x3 * z3 + x4 * z4);
            yz += det * (y1 * z1 + y2 * z2 + y3 * z3 + y4 * z4);
        }
        if (!(volume > 0)) {
            return 0f;
        }
        double mass = volume / 6;
        double cx = 0.25 * sx / volume, cy = 0.25 * sy / volume, cz = 0.25 * sz / volume;
        // about the first corner, then moved to the centre
        double ixx = (yy + zz) / 120 - mass * (cy * cy + cz * cz);
        double iyy = (xx + zz) / 120 - mass * (cx * cx + cz * cz);
        double izz = (xx + yy) / 120 - mass * (cx * cx + cy * cy);
        double ixy = -xy / 120 + mass * cx * cy;
        double ixz = -xz / 120 + mass * cx * cz;
        double iyz = -yz / 120 + mass * cy * cz;
        inertia.set(
                (float) ixx,
                (float) ixy,
                (float) ixz,
                (float) ixy,
                (float) iyy,
                (float) iyz,
                (float) ixz,
                (float) iyz,
                (float) izz);
        own.set((float) (ox + cx), (float) (oy + cy), (float) (oz + cz));
        return (float) mass;
    }

    /** The sums made a body's: its centre, its inertia about it. Nothing weighed, all of it zero. */
    static void finish(MassData sums) {
        if (!(sums.mass > 0)) {
            sums.set(0, 0, 0, 0).inertia.zero();
            return;
        }
        float cx = sums.centerX / sums.mass;
        float cy = sums.centerY / sums.mass;
        float cz = sums.centerZ / sums.mass;
        float m = sums.mass;
        float squared = cx * cx + cy * cy + cz * cz;
        Matrix3f inertia = sums.inertia;
        inertia.m00 -= m * (squared - cx * cx);
        inertia.m11 -= m * (squared - cy * cy);
        inertia.m22 -= m * (squared - cz * cz);
        inertia.m01 += m * cx * cy;
        inertia.m10 += m * cx * cy;
        inertia.m02 += m * cx * cz;
        inertia.m20 += m * cx * cz;
        inertia.m12 += m * cy * cz;
        inertia.m21 += m * cy * cz;
        sums.set(m, cx, cy, cz);
    }
}
