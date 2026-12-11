package com.lowdragmc.entitystudio.core.collision;

/** Arithmetic on one triangle, shared by the narrow phase and the collider generator. */
public final class Triangles {

    private static final double EPSILON = 1.0E-18;

    private Triangles() {}

    /** Squared distance from a point to a triangle, by the Voronoi region its nearest point lies in (Ericson 5.1.5). */
    public static double distanceSqr(
            double px,
            double py,
            double pz,
            double ax,
            double ay,
            double az,
            double bx,
            double by,
            double bz,
            double cx,
            double cy,
            double cz) {
        double abx = bx - ax, aby = by - ay, abz = bz - az;
        double acx = cx - ax, acy = cy - ay, acz = cz - az;
        double apx = px - ax, apy = py - ay, apz = pz - az;
        double d1 = abx * apx + aby * apy + abz * apz;
        double d2 = acx * apx + acy * apy + acz * apz;
        if (d1 <= 0.0 && d2 <= 0.0) {
            return apx * apx + apy * apy + apz * apz;
        }
        double bpx = px - bx, bpy = py - by, bpz = pz - bz;
        double d3 = abx * bpx + aby * bpy + abz * bpz;
        double d4 = acx * bpx + acy * bpy + acz * bpz;
        if (d3 >= 0.0 && d4 <= d3) {
            return bpx * bpx + bpy * bpy + bpz * bpz;
        }
        double qx, qy, qz;
        double vc = d1 * d4 - d3 * d2;
        if (vc <= 0.0 && d1 >= 0.0 && d3 <= 0.0) {
            double v = d1 / (d1 - d3);
            qx = ax + abx * v;
            qy = ay + aby * v;
            qz = az + abz * v;
        } else {
            double cpx = px - cx, cpy = py - cy, cpz = pz - cz;
            double d5 = abx * cpx + aby * cpy + abz * cpz;
            double d6 = acx * cpx + acy * cpy + acz * cpz;
            if (d6 >= 0.0 && d5 <= d6) {
                return cpx * cpx + cpy * cpy + cpz * cpz;
            }
            double vb = d5 * d2 - d1 * d6;
            double va = d3 * d6 - d5 * d4;
            if (vb <= 0.0 && d2 >= 0.0 && d6 <= 0.0) {
                double w = d2 / (d2 - d6);
                qx = ax + acx * w;
                qy = ay + acy * w;
                qz = az + acz * w;
            } else if (va <= 0.0 && (d4 - d3) >= 0.0 && (d5 - d6) >= 0.0) {
                double w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
                qx = bx + (cx - bx) * w;
                qy = by + (cy - by) * w;
                qz = bz + (cz - bz) * w;
            } else {
                double denominator = va + vb + vc;
                if (Math.abs(denominator) < EPSILON) {
                    // a sliver with no area: its nearest corner
                    return Math.min(apx * apx + apy * apy + apz * apz, cpx * cpx + cpy * cpy + cpz * cpz);
                }
                double v = vb / denominator;
                double w = vc / denominator;
                qx = ax + abx * v + acx * w;
                qy = ay + aby * v + acy * w;
                qz = az + abz * v + acz * w;
            }
        }
        double dx = px - qx, dy = py - qy, dz = pz - qz;
        return dx * dx + dy * dy + dz * dz;
    }
}
