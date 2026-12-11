package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.minebox3d.physics.MassData;
import org.joml.Matrix3f;
import org.joml.Quaternionfc;
import org.joml.Vector3fc;

/**
 * What shapes weigh at a density of 1, worked out from what they are rather than read off a body: where a side keeps no
 * body of them (a client's root rigid body, whose body is the server's copy). Box3D's formulas, so the same to their
 * rounding as a body of them would weigh ({@code b3ComputeCapsuleMass}, a box as its hull, a sphere).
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

    /** {@code shape}, its middle at {@code centre} and turned by {@code turn} in the frame, added to {@code sums}. */
    static void add(EsShape shape, Vector3fc centre, Quaternionfc turn, MassData sums) {
        Matrix3f inertia = new Matrix3f();
        float mass;
        switch (shape.kind) {
            case SPHERE -> {
                float r = RigidBodyComponent.size(shape.radius);
                mass = (float) (4.0 / 3.0 * Math.PI) * r * r * r;
                inertia.scaling(0.4f * mass * r * r);
            }
            case CAPSULE -> {
                float r = RigidBodyComponent.size(shape.radius);
                float length = Float.isFinite(shape.halfHeight) ? 2f * Math.max(shape.halfHeight, 0f) : 0f;
                float cylinder = (float) Math.PI * r * r * length;
                float sphere = (float) (4.0 / 3.0 * Math.PI) * r * r * r;
                mass = cylinder + sphere;
                // the cylinder's and the sphere's own, the two halves of the sphere then moved out to the ends
                float across = cylinder * (3f * r * r + length * length) / 12f
                        + 0.4f * sphere * r * r
                        + 0.125f * sphere * (3f * r + 2f * length) * length;
                float along = 0.5f * cylinder * r * r + 0.4f * sphere * r * r;
                inertia.scaling(across, along, across);
            }
            default -> {
                float x = RigidBodyComponent.size(shape.halfExtents.x);
                float y = RigidBodyComponent.size(shape.halfExtents.y);
                float z = RigidBodyComponent.size(shape.halfExtents.z);
                mass = 8f * x * y * z;
                inertia.scaling(mass / 3f * (y * y + z * z), mass / 3f * (x * x + z * z), mass / 3f * (x * x + y * y));
            }
        }
        // turned into the frame, then moved to its origin
        Matrix3f rotation = new Matrix3f().rotation(turn);
        inertia.set(new Matrix3f(rotation).mul(inertia).mul(rotation.transpose()));
        float cx = centre.x();
        float cy = centre.y();
        float cz = centre.z();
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
