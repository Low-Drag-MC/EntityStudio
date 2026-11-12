package com.lowdragmc.entitystudio.runtime.physics;

import com.lowdragmc.minebox3d.physics.MassData;
import java.util.List;
import org.joml.Matrix3f;
import org.joml.Matrix3fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>UE's inertia conditioning</b> ({@code FBodyInstance::bInertiaConditioning}, on by default; Chaos
 * {@code CalculateInertiaConditioning} in {@code MassConditioning.cpp} with the {@code p.Chaos.Solver.InertiaConditioning.*}
 * defaults): a small or thin body, or one whose joints are outside its shapes, is made harder to turn, so that a joint's
 * correction turns it at most a few times as much as it moves it — what keeps a chain of earring links or a tassel from
 * spinning up. UE changes only the solver's inertia and still reports the body's own; Box3D has one inertia, so the body's
 * is changed (doc 56 §17.13.5).
 */
final class InertiaConditioning {

    /** UE's {@code Distance}, 20 cm: the joint error to stay stable for — a body smaller than this is conditioned harder */
    static final float MAX_DISTANCE = 0.2f;
    /** UE's {@code RotationRatio}: the most of a correction that may come from turning */
    static final float MAX_ROTATION_RATIO = 2.5f;
    /** UE's tolerances in our units: 1e-4 per kg·cm² is 1 per kg·m² — a body turning harder than that is left alone */
    private static final float INV_MASS_TOLERANCE = 1e-20f;

    private static final float INV_INERTIA_TOLERANCE = 1f;
    private static final float EXTENT_TOLERANCE = 1e-10f;
    private static final int SWEEPS = 16;

    private InertiaConditioning() {}

    /**
     * UE's {@code CalculateInertiaConditioning}: each principal axis's inverse inertia scale, at most 1. {@code extents} is
     * the largest arm along each axis from the centre of mass — the shapes' and every joint's. UE's
     * {@code MaxInvInertiaComponentRatio} is 0 (off), so not here.
     */
    static Vector3f inverseInertiaScale(float invMass, Vector3fc invInertia, Vector3fc extents) {
        Vector3f scale = new Vector3f(1);
        if (invMass <= INV_MASS_TOLERANCE
                || least(invInertia) <= INV_INERTIA_TOLERANCE
                || least(extents) <= EXTENT_TOLERANCE) {
            return scale;
        }
        // how much of a correction across an arm along one axis comes from turning about another, the worst arm for
        // each
        float x2 = extents.x() * extents.x(), y2 = extents.y() * extents.y(), z2 = extents.z() * extents.z();
        float rx = invInertia.x() / invMass, ry = invInertia.y() / invMass, rz = invInertia.z() / invMass;
        Vector3f rotationRatio = new Vector3f(Math.max(y2, z2) * rx, Math.max(x2, z2) * ry, Math.max(x2, y2) * rz);
        float largest = Math.max(extents.x(), Math.max(extents.y(), extents.z()));
        float allowed = MAX_ROTATION_RATIO * Math.min(largest / MAX_DISTANCE, 1);
        return scale.set(allowed / rotationRatio.x, allowed / rotationRatio.y, allowed / rotationRatio.z)
                .min(new Vector3f(1));
    }

    private static float least(Vector3fc v) {
        return Math.min(v.x(), Math.min(v.y(), v.z()));
    }

    /**
     * {@code data}'s inertia conditioned in place — UE's {@code CalculateParticleInertiaConditioning}: the arms are the
     * shapes' bounds ({@code boundsMin}..{@code boundsMax}, body space) re-boxed in the principal frame about the centre of
     * mass and halved, and each joint's anchor on the body ({@code jointAnchors}, body space) of the joints that hold it in
     * place. Nothing for a body with no mass.
     */
    static void apply(MassData data, Vector3fc boundsMin, Vector3fc boundsMax, List<Vector3f> jointAnchors) {
        if (data.mass <= 0) {
            return;
        }
        Matrix3f axes = new Matrix3f();
        Vector3f moments = principal(data.inertia, axes);
        if (least(moments) <= 0) {
            return;
        }
        Vector3f center = new Vector3f(data.centerX, data.centerY, data.centerZ);
        Vector3f lo = new Vector3f(Float.MAX_VALUE), hi = new Vector3f(-Float.MAX_VALUE), p = new Vector3f();
        for (int corner = 0; corner < 8; corner++) {
            p.set(
                            (corner & 1) == 0 ? boundsMin.x() : boundsMax.x(),
                            (corner & 2) == 0 ? boundsMin.y() : boundsMax.y(),
                            (corner & 4) == 0 ? boundsMin.z() : boundsMax.z())
                    .sub(center);
            axes.transformTranspose(p);
            lo.min(p);
            hi.max(p);
        }
        Vector3f extents = hi.sub(lo).mul(0.5f);
        for (Vector3f anchor : jointAnchors) {
            axes.transformTranspose(p.set(anchor).sub(center)).absolute();
            extents.max(p);
        }
        Vector3f invInertia = new Vector3f(1 / moments.x, 1 / moments.y, 1 / moments.z);
        Vector3f scale = inverseInertiaScale(1 / data.mass, invInertia, extents);
        if (scale.x >= 1 && scale.y >= 1 && scale.z >= 1) {
            return;
        }
        // A · diag(I / s) · Aᵀ: each principal moment over its scale, the axes kept
        Matrix3f conditioned = new Matrix3f(axes)
                .scale(moments.x / scale.x, moments.y / scale.y, moments.z / scale.z)
                .mul(new Matrix3f(axes).transpose());
        data.inertia.set(conditioned);
    }

    /**
     * A symmetric tensor's principal moments, and its principal axes as {@code axes}' columns (Jacobi rotations: a 3×3
     * converges in a handful of sweeps).
     */
    static Vector3f principal(Matrix3fc tensor, Matrix3f axes) {
        double[][] a = new double[3][3];
        double[][] v = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                a[row][column] = tensor.get(column, row);
            }
        }
        double scale = Math.abs(a[0][0]) + Math.abs(a[1][1]) + Math.abs(a[2][2]);
        for (int sweep = 0; sweep < SWEEPS; sweep++) {
            double off = a[0][1] * a[0][1] + a[0][2] * a[0][2] + a[1][2] * a[1][2];
            if (off <= 1e-24 * scale * scale) {
                break;
            }
            for (int p = 0; p < 2; p++) {
                for (int q = p + 1; q < 3; q++) {
                    if (a[p][q] == 0) {
                        continue;
                    }
                    double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
                    double t = Math.signum(theta == 0 ? 1 : theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    double c = 1 / Math.sqrt(t * t + 1), s = t * c;
                    for (int k = 0; k < 3; k++) {
                        double kp = a[k][p], kq = a[k][q];
                        a[k][p] = c * kp - s * kq;
                        a[k][q] = s * kp + c * kq;
                    }
                    for (int k = 0; k < 3; k++) {
                        double pk = a[p][k], qk = a[q][k];
                        a[p][k] = c * pk - s * qk;
                        a[q][k] = s * pk + c * qk;
                    }
                    for (int k = 0; k < 3; k++) {
                        double kp = v[k][p], kq = v[k][q];
                        v[k][p] = c * kp - s * kq;
                        v[k][q] = s * kp + c * kq;
                    }
                }
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                axes.set(column, row, (float) v[row][column]);
            }
        }
        return new Vector3f((float) a[0][0], (float) a[1][1], (float) a[2][2]);
    }
}
