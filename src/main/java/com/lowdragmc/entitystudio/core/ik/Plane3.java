package com.lowdragmc.entitystudio.core.ik;

import org.joml.Matrix3f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>A plane as Unreal's {@code FPlane} keeps it</b>: a unit normal {@code n} and a distance
 * {@code w}, the points {@code X} on it satisfying {@code n·X = w}. Foot Placement's plant planes,
 * the ground plane under a foot and the separating plane between the feet are all these, and its
 * three geometric questions — where a ray meets one, how far a point is above one along a direction,
 * where a point lands projected onto one — are here under Unreal's names
 * ({@code AnimNode_FootPlacement.cpp:133-249}).
 */
public final class Plane3 {

    private static final float KINDA_SMALL = 1e-4f;

    public final Vector3f normal = new Vector3f(0f, 1f, 0f);
    public float w;

    public Plane3 set(Vector3fc point, Vector3fc unitNormal) {
        normal.set(unitNormal);
        w = normal.dot(point);
        return this;
    }

    public Plane3 set(Plane3 other) {
        normal.set(other.normal);
        w = other.w;
        return this;
    }

    /** Unreal's {@code PlaneDot}: the signed distance of {@code p} above the plane, along the normal. */
    public float planeDot(Vector3fc p) {
        return normal.dot(p) - w;
    }

    /** The point of the plane nearest the origin — Unreal's {@code GetOrigin}. */
    public Vector3f origin(Vector3f dest) {
        return dest.set(normal).mul(w);
    }

    /** Unreal's {@code TranslateBy}: the plane moved by {@code v}. */
    public Plane3 translateBy(Vector3fc v) {
        w += normal.dot(v);
        return this;
    }

    /**
     * Unreal's {@code TransformBy}: the plane carried by an affine matrix — the normal by the
     * matrix's normal matrix (flipped when the matrix mirrors), a point on it by the matrix itself.
     */
    public Plane3 transformBy(Matrix4fc m, Matrix3f scratchNormal, Vector3f scratchPoint) {
        origin(scratchPoint);
        m.transformPosition(scratchPoint);
        m.normal(scratchNormal);
        scratchNormal.transform(normal);
        if (m.determinant3x3() < 0f) {
            normal.negate();
        }
        IkMath.safeNormalize(normal);
        w = normal.dot(scratchPoint);
        return this;
    }

    /**
     * {@code PointDirectionPlaneIntersection}: where the line through {@code point} along
     * {@code direction} meets the plane, into {@code dest}. Unreal's own note: point-and-direction
     * rather than two points, because far from the origin two nearby points collapse to one.
     */
    public Vector3f intersect(Vector3fc point, Vector3fc direction, Vector3f dest) {
        float t = (w - point.dot(normal)) / direction.dot(normal);
        return dest.set(direction).mul(t).add(point);
    }

    /**
     * {@code GetDistanceToPlaneAlongDirection}: how far {@code location} is from the plane measured
     * along {@code approachDir}, positive on the side the direction comes <i>from</i> (a foot above
     * the ground with the approach pointing down reads positive). Unreal answers "undefined" for a
     * direction lying in the plane and every caller then takes 0, which is what is answered here.
     */
    public float distanceAlong(Vector3fc location, Vector3fc approachDir) {
        float along = approachDir.dot(normal);
        if (Math.abs(along) < KINDA_SMALL) {
            return 0f;
        }
        return (location.dot(normal) - w) / -along;
    }

    /** {@code FVector::PointPlaneProject}: {@code p} dropped onto the plane along the normal, in place. */
    public Vector3f project(Vector3f p) {
        float d = planeDot(p);
        return p.sub(normal.x * d, normal.y * d, normal.z * d);
    }

    @Override
    public String toString() {
        return "Plane3[n=" + normal + ", w=" + w + "]";
    }
}
