package com.lowdragmc.entitystudio.core.cloth;

import java.util.Arrays;

/**
 * How each drawn vertex follows the simulated surface — UE's {@code FMeshToMeshVertData}, baked by
 * {@code ClothingMeshUtils::GenerateMeshToMeshVertData} and read back by {@code GpuSkinVertexFactory.ush}: a vertex is
 * pinned to a simulation triangle by barycentric coordinates and a distance along the triangle's interpolated normals,
 * once for its position and once for the tip of its normal. Used the same way when the drawn submesh is the simulated one
 * (each vertex then sits exactly on a triangle), so there is one reconstruction (design doc 72 §4.6).
 *
 * <p>Slot layout: {@link #influences()} slots per vertex — 1, or 5 with multiple influences — each a triangle of
 * particles, the two bary-and-distance quadruples, a weight, and how skinned it is.
 */
public final class ClothRenderMapping {

    /** UE's {@code NUM_INFLUENCES_PER_VERTEX} */
    public static final int MULTIPLE = 5;

    /** UE's {@code IsBelowThreshold} default, 0.1 cm: a particle whose max distance is below it stays skinned */
    static final float STATIC_DISTANCE = 0.001f;

    private final int vertexCount;
    private final int influences;
    /** Three particles a slot */
    final int[] triangles;
    /** b0, b1, b2, distance along the interpolated normal (mesh units) a slot — for the position */
    final float[] positionBary;
    /** The same for the position plus the vertex's unit normal */
    final float[] normalBary;
    /** Multiple influences: the kernel weight, normalised over the vertex; 1 otherwise */
    final float[] weights;
    /**
     * 0 follows the cloth, 1 stays skinned and does not count: UE's {@code SourceMeshVertIndices[3] / 0xFFFF}, the
     * static share of a part-pinned triangle, folded together with the painted skin blend as
     * {@code 1 - (1 - static)(1 - blend)}.
     */
    final float[] skinned;

    private ClothRenderMapping(int vertexCount, int influences) {
        this.vertexCount = vertexCount;
        this.influences = influences;
        int slots = vertexCount * influences;
        triangles = new int[3 * slots];
        positionBary = new float[4 * slots];
        normalBary = new float[4 * slots];
        weights = new float[slots];
        skinned = new float[slots];
    }

    public int vertexCount() {
        return vertexCount;
    }

    public int influences() {
        return influences;
    }

    /** The particles of a slot's triangle, {@code [3 * slot .. 3 * slot + 2]}. Do not write. */
    public int[] triangles() {
        return triangles;
    }

    /** b0, b1, b2, distance per slot. Do not write. */
    public float[] positionBary() {
        return positionBary;
    }

    public float[] normalBary() {
        return normalBary;
    }

    public float[] weights() {
        return weights;
    }

    public float[] skinned() {
        return skinned;
    }

    /**
     * Rebuilds one drawn vertex from the simulated particles: its position, its normal, and how much of it is cloth
     * (the weight the skinned position is blended towards these by, before the renderer's own blend weight).
     *
     * <p>UE's shader ({@code ClothingPosition}) with two changes. The cloth share is the influences' weighted mean of
     * {@code 1 - skinned}; UE sums {@code 1 - static} and divides by the fixed 5, so a vertex with fewer than five
     * triangles in reach of its kernel was drawn partly skinned for no reason. And a vertex counts as cloth as soon as any
     * influence does, where UE looks at the first slot only.
     *
     * @param positions particles, any space; {@code normals} unit, the same space
     * @param scale     the mesh's scale in that space: distances are baked in mesh units (UE's {@code WorldScale})
     * @param out       position xyz then normal xyz
     * @return the cloth share, 0 when the vertex stays skinned
     */
    public float reconstruct(float[] positions, float[] normals, float scale, int vertex, float[] out) {
        float px = 0, py = 0, pz = 0, ex = 0, ey = 0, ez = 0, sum = 0, cloth = 0;
        for (int k = 0; k < influences; k++) {
            int slot = vertex * influences + k;
            if (skinned[slot] >= 1f) {
                continue;
            }
            float w = influences > 1 ? weights[slot] : 1f;
            int a = 3 * triangles[3 * slot], b = 3 * triangles[3 * slot + 1], c = 3 * triangles[3 * slot + 2];
            float d = positionBary[4 * slot + 3] * scale;
            float b0 = positionBary[4 * slot], b1 = positionBary[4 * slot + 1], b2 = positionBary[4 * slot + 2];
            px += w
                    * (b0 * (positions[a] + normals[a] * d)
                            + b1 * (positions[b] + normals[b] * d)
                            + b2 * (positions[c] + normals[c] * d));
            py += w
                    * (b0 * (positions[a + 1] + normals[a + 1] * d)
                            + b1 * (positions[b + 1] + normals[b + 1] * d)
                            + b2 * (positions[c + 1] + normals[c + 1] * d));
            pz += w
                    * (b0 * (positions[a + 2] + normals[a + 2] * d)
                            + b1 * (positions[b + 2] + normals[b + 2] * d)
                            + b2 * (positions[c + 2] + normals[c + 2] * d));
            d = normalBary[4 * slot + 3] * scale;
            b0 = normalBary[4 * slot];
            b1 = normalBary[4 * slot + 1];
            b2 = normalBary[4 * slot + 2];
            ex += w
                    * (b0 * (positions[a] + normals[a] * d)
                            + b1 * (positions[b] + normals[b] * d)
                            + b2 * (positions[c] + normals[c] * d));
            ey += w
                    * (b0 * (positions[a + 1] + normals[a + 1] * d)
                            + b1 * (positions[b + 1] + normals[b + 1] * d)
                            + b2 * (positions[c + 1] + normals[c + 1] * d));
            ez += w
                    * (b0 * (positions[a + 2] + normals[a + 2] * d)
                            + b1 * (positions[b + 2] + normals[b + 2] * d)
                            + b2 * (positions[c + 2] + normals[c + 2] * d));
            sum += w;
            cloth += w * (1 - skinned[slot]);
        }
        if (!(sum > 1.0e-4f)) {
            out[0] = out[1] = out[2] = out[3] = out[4] = 0;
            out[5] = 1;
            return 0;
        }
        float inverse = 1 / sum;
        px *= inverse;
        py *= inverse;
        pz *= inverse;
        out[0] = px;
        out[1] = py;
        out[2] = pz;
        // the normal's tip was baked at one unit along the drawn normal; scaled with the mesh, so normalise
        float nx = ex * inverse - px, ny = ey * inverse - py, nz = ez * inverse - pz;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length > 1.0e-8f) {
            out[3] = nx / length;
            out[4] = ny / length;
            out[5] = nz / length;
        } else {
            out[3] = out[4] = 0;
            out[5] = 1;
        }
        return cloth * inverse;
    }

    // ---- the bake ----

    /**
     * @param simPositions particles, mesh space; {@code simNormals} their averaged normals ({@link ClothGeometry#averagedNormals})
     * @param pinned       particles below {@link #STATIC_DISTANCE} of max distance, for the static share
     * @param skinBlend    per render vertex, or empty for all cloth
     */
    static ClothRenderMapping bake(
            float[] simPositions,
            float[] simNormals,
            int[] simTriangles,
            boolean[] pinned,
            float[] renderPositions,
            float[] renderNormals,
            boolean multiple,
            float kernelRadius,
            boolean smoothTransition,
            float[] skinBlend) {
        int vertexCount = renderPositions.length / 3;
        int influences = multiple ? MULTIPLE : 1;
        ClothRenderMapping mapping = new ClothRenderMapping(vertexCount, influences);
        Bake bake = new Bake(simPositions, simNormals, simTriangles);
        int triangleCount = simTriangles.length / 3;
        double[] distances = new double[triangleCount];
        Integer[] order = new Integer[triangleCount];
        for (int v = 0; v < vertexCount; v++) {
            double[] point = {renderPositions[3 * v], renderPositions[3 * v + 1], renderPositions[3 * v + 2]};
            double[] tip = {
                point[0] + renderNormals[3 * v],
                point[1] + renderNormals[3 * v + 1],
                point[2] + renderNormals[3 * v + 2]
            };
            if (triangleCount == 0) {
                Arrays.fill(mapping.skinned, v * influences, (v + 1) * influences, 1f);
                continue;
            }
            if (!multiple) {
                mapping.fill(v, bake, bake.closestTriangle(point), point, tip, 1f);
                continue;
            }
            // UE's GetNBestTrianglesBaseIndices + Kernel + normalise (ClothingMeshUtils.cpp:334-437, 565-576)
            for (int t = 0; t < triangleCount; t++) {
                distances[t] = Math.sqrt(bake.distanceSquared(point, t));
                order[t] = t;
            }
            Arrays.sort(order, (x, y) -> Double.compare(distances[x], distances[y]));
            float sum = 0;
            for (int k = 0; k < MULTIPLE; k++) {
                int slot = v * MULTIPLE + k;
                if (k >= triangleCount) {
                    mapping.weights[slot] = 0;
                    mapping.skinned[slot] = 1;
                    continue;
                }
                int triangle = order[k];
                mapping.fill(slot, bake, triangle, point, tip, kernel((float) distances[triangle], kernelRadius));
                sum += mapping.weights[slot];
            }
            if (sum > 0) {
                for (int k = 0; k < MULTIPLE; k++) {
                    mapping.weights[v * MULTIPLE + k] /= sum;
                }
            } else {
                // UE's FixZeroWeightVertices: nothing in reach, so the nearest triangle alone
                mapping.fill(v * MULTIPLE, bake, bake.closestTriangle(point), point, tip, 1f);
                for (int k = 1; k < MULTIPLE; k++) {
                    mapping.weights[v * MULTIPLE + k] = 0;
                    mapping.skinned[v * MULTIPLE + k] = 1;
                }
            }
        }
        mapping.contributions(pinned, multiple, smoothTransition, skinBlend);
        return mapping;
    }

    private void fill(int slot, Bake bake, int triangle, double[] point, double[] tip, float weight) {
        int a = bake.triangles[3 * triangle],
                b = bake.triangles[3 * triangle + 1],
                c = bake.triangles[3 * triangle + 2];
        triangles[3 * slot] = a;
        triangles[3 * slot + 1] = b;
        triangles[3 * slot + 2] = c;
        bake.baryAndDistance(triangle, point, positionBary, 4 * slot);
        bake.baryAndDistance(triangle, tip, normalBary, 4 * slot);
        weights[slot] = weight;
        skinned[slot] = 0;
    }

    /**
     * UE's {@code ComputeVertexContributions} ({@code ClothingMeshUtils.cpp:1150-1201}): a slot whose three particles are
     * all pinned (or, with multiple influences, whose weight is zero) stays skinned; one with all three free, or any slot
     * without smooth transitions, is all cloth; otherwise its pinned particles' share of the barycentric coordinates. Then
     * the painted blend on top.
     */
    private void contributions(boolean[] pinned, boolean multiple, boolean smooth, float[] skinBlend) {
        for (int v = 0; v < vertexCount; v++) {
            float blend = skinBlend.length == vertexCount ? Math.clamp(skinBlend[v], 0f, 1f) : 0f;
            for (int k = 0; k < influences; k++) {
                int slot = v * influences + k;
                if (skinned[slot] >= 1f) {
                    continue; // an empty slot
                }
                boolean s0 = pinned[triangles[3 * slot]],
                        s1 = pinned[triangles[3 * slot + 1]],
                        s2 = pinned[triangles[3 * slot + 2]];
                float staticShare;
                if ((s0 && s1 && s2) || (multiple && weights[slot] == 0f)) {
                    staticShare = 1;
                } else if ((!s0 && !s1 && !s2) || !smooth) {
                    staticShare = 0;
                } else {
                    staticShare = Math.clamp(
                            (s0 ? positionBary[4 * slot] : 0)
                                    + (s1 ? positionBary[4 * slot + 1] : 0)
                                    + (s2 ? positionBary[4 * slot + 2] : 0),
                            0f,
                            1f);
                }
                skinned[slot] = 1 - (1 - staticShare) * (1 - blend);
            }
        }
    }

    /** UE's {@code (1 - R²)³}, {@code R = clamp(d / radius, 0, 1)}; 0 for a zero radius. */
    static float kernel(float distance, float radius) {
        if (radius == 0) {
            return 0;
        }
        float r = Math.clamp(distance / radius, 0f, 1f);
        float oneMinus = 1 - r * r;
        return oneMinus * oneMinus * oneMinus;
    }

    /** The source surface being baked against, with the scratch its arithmetic needs. */
    private static final class Bake {
        final float[] positions;
        final float[] normals;
        final int[] triangles;
        final double[] a = new double[3], b = new double[3], c = new double[3];
        final double[] na = new double[3], nb = new double[3], nc = new double[3];
        final double[] closest = new double[3];
        final double[] roots = new double[MAX_ROOTS];

        Bake(float[] positions, float[] normals, int[] triangles) {
            this.positions = positions;
            this.normals = normals;
            this.triangles = triangles;
        }

        void load(int triangle) {
            load(positions, triangles[3 * triangle], a);
            load(positions, triangles[3 * triangle + 1], b);
            load(positions, triangles[3 * triangle + 2], c);
            load(normals, triangles[3 * triangle], na);
            load(normals, triangles[3 * triangle + 1], nb);
            load(normals, triangles[3 * triangle + 2], nc);
        }

        double distanceSquared(double[] point, int triangle) {
            load(triangle);
            ClothGeometry.closestPointOnTriangle(point, a, b, c, closest);
            return ClothGeometry.distanceSquared(point, closest);
        }

        /** UE's {@code GetBestTriangleBaseIndex}: the nearest triangle, the first of a tie. */
        int closestTriangle(double[] point) {
            int best = 0;
            double bestDistance = Double.MAX_VALUE;
            for (int t = 0; t < triangles.length / 3; t++) {
                double d = distanceSquared(point, t);
                if (d < bestDistance) {
                    bestDistance = d;
                    best = t;
                }
            }
            return best;
        }

        /**
         * UE's {@code GetPointBaryAndDistWithNormals} ({@code ClothingMeshUtils.cpp:1035-1148}), after Bridson et al.
         * 2002: the {@code w} for which the point lies in the plane of {@code A + w NA, B + w NB, C + w NC}, a root of a
         * cubic; of the roots no further than three times the point's distance from the triangle, the first whose
         * coordinates are all in [0, 1], else the one nearest (½, ½, ½); the flat projection when nothing reprojects to
         * within a hundredth of a millimetre.
         */
        void baryAndDistance(int triangle, double[] point, float[] out, int offset) {
            load(triangle);
            int count = coplanarity(point);
            if (count == 0) {
                planar(point, out, offset);
                return;
            }
            ClothGeometry.closestPointOnTriangle(point, a, b, c, closest);
            double distanceToTriangle = Math.sqrt(ClothGeometry.distanceSquared(point, closest));
            double[] aw = new double[3],
                    bw = new double[3],
                    cw = new double[3],
                    projected = new double[3],
                    bary = new double[3];
            double bestW = 0, bestB0 = 0, bestB1 = 0, bestB2 = 0;
            double minDistance = Double.MAX_VALUE;
            boolean any = false;
            for (int i = 0; i < count; i++) {
                double w = roots[i];
                if (Math.abs(w) > 3.0 * distanceToTriangle) {
                    continue;
                }
                for (int axis = 0; axis < 3; axis++) {
                    aw[axis] = a[axis] + w * na[axis];
                    bw[axis] = b[axis] + w * nb[axis];
                    cw[axis] = c[axis] + w * nc[axis];
                }
                double tx = (bw[1] - aw[1]) * (cw[2] - aw[2]) - (bw[2] - aw[2]) * (cw[1] - aw[1]);
                double ty = (bw[2] - aw[2]) * (cw[0] - aw[0]) - (bw[0] - aw[0]) * (cw[2] - aw[2]);
                double tz = (bw[0] - aw[0]) * (cw[1] - aw[1]) - (bw[1] - aw[1]) * (cw[0] - aw[0]);
                double lengthSquared = tx * tx + ty * ty + tz * tz;
                // UE_DOUBLE_SMALL_NUMBER on a squared doubled area in cm⁴, in blocks⁴
                if (lengthSquared <= 1.0e-16) {
                    continue;
                }
                double length = Math.sqrt(lengthSquared);
                double nx = tx / length, ny = ty / length, nz = tz / length;
                double height = nx * (point[0] - aw[0]) + ny * (point[1] - aw[1]) + nz * (point[2] - aw[2]);
                projected[0] = point[0] - height * nx;
                projected[1] = point[1] - height * ny;
                projected[2] = point[2] - height * nz;
                ClothGeometry.barycentric(projected, aw, bw, cw, bary);
                any = true;
                if (bary[0] >= 0 && bary[0] <= 1 && bary[1] >= 0 && bary[1] <= 1 && bary[2] >= 0 && bary[2] <= 1) {
                    bestW = w;
                    bestB0 = bary[0];
                    bestB1 = bary[1];
                    bestB2 = bary[2];
                    break;
                }
                double off = (bary[0] - 0.5) * (bary[0] - 0.5)
                        + (bary[1] - 0.5) * (bary[1] - 0.5)
                        + (bary[2] - 0.5) * (bary[2] - 0.5);
                if (off < minDistance) {
                    minDistance = off;
                    bestW = w;
                    bestB0 = bary[0];
                    bestB1 = bary[1];
                    bestB2 = bary[2];
                }
            }
            if (any) {
                double rx = bestB0 * (a[0] + na[0] * bestW)
                        + bestB1 * (b[0] + nb[0] * bestW)
                        + bestB2 * (c[0] + nc[0] * bestW);
                double ry = bestB0 * (a[1] + na[1] * bestW)
                        + bestB1 * (b[1] + nb[1] * bestW)
                        + bestB2 * (c[1] + nc[1] * bestW);
                double rz = bestB0 * (a[2] + na[2] * bestW)
                        + bestB1 * (b[2] + nb[2] * bestW)
                        + bestB2 * (c[2] + nc[2] * bestW);
                double error = Math.sqrt((point[0] - rx) * (point[0] - rx)
                        + (point[1] - ry) * (point[1] - ry)
                        + (point[2] - rz) * (point[2] - rz));
                // UE's KINDA_SMALL_NUMBER, 1e-4 cm
                if (error <= 1.0e-6) {
                    out[offset] = (float) bestB0;
                    out[offset + 1] = (float) bestB1;
                    out[offset + 2] = (float) bestB2;
                    out[offset + 3] = (float) bestW;
                    return;
                }
            }
            planar(point, out, offset);
        }

        /** UE's {@code GetPointBaryAndDist}: flat onto the triangle's plane, the distance along its normal. */
        void planar(double[] point, float[] out, int offset) {
            double tx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]);
            double ty = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]);
            double tz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
            double length = Math.sqrt(tx * tx + ty * ty + tz * tz);
            double nx = tx / length, ny = ty / length, nz = tz / length;
            double height = nx * (point[0] - a[0]) + ny * (point[1] - a[1]) + nz * (point[2] - a[2]);
            double[] projected = {point[0] - height * nx, point[1] - height * ny, point[2] - height * nz};
            double[] bary = new double[3];
            ClothGeometry.barycentric(projected, a, b, c, bary);
            out[offset] = (float) bary[0];
            out[offset + 1] = (float) bary[1];
            out[offset + 2] = (float) bary[2];
            out[offset + 3] = (float) height;
        }

        /**
         * UE's {@code CoplanarityParam}: the roots and near-double roots of
         * {@code [(A + w NA) - P, (B + w NB) - P, (C + w NC) - P] = 0}, smallest first, into {@link #roots}.
         */
        int coplanarity(double[] point) {
            double[] pa = {a[0] - point[0], a[1] - point[1], a[2] - point[2]};
            double[] pb = {b[0] - point[0], b[1] - point[1], b[2] - point[2]};
            double[] pc = {c[0] - point[0], c[1] - point[1], c[2] - point[2]};
            double c0 = triple(na, nb, nc);
            double c1 = triple(pa, nb, nc) + triple(na, pb, nc) + triple(na, nb, pc);
            double c2 = triple(pa, pb, nc) + triple(pa, nb, pc) + triple(na, pb, pc);
            double c3 = triple(pa, pb, pc);
            // UE's SMALL_NUMBER on a volume in cm³, in blocks³: the point is in the triangle's own plane
            if (Math.abs(c3) <= 1.0e-14) {
                double tx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]);
                double ty = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]);
                double tz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
                double length = Math.sqrt(tx * tx + ty * ty + tz * tz);
                roots[0] = -((tx * (point[0] - a[0]) + ty * (point[1] - a[1]) + tz * (point[2] - a[2])) / length);
                return 1;
            }
            double tolerance = 0.1 * (Math.abs(c0) + Math.abs(c1) + Math.abs(c2) + Math.abs(c3));
            double[] extrema = new double[2];
            int extremaCount = quadratic(3 * c0, 2 * c1, c2, extrema);
            int count = 0;
            for (int i = 0; i < extremaCount; i++) {
                double x = extrema[i];
                double value = c0 * x * x * x + c1 * x * x + c2 * x + c3;
                if (Math.abs(value) <= tolerance) {
                    roots[count++] = x;
                }
            }
            double[] cubicRoots = new double[3];
            int rootCount = cubic(c0, c1, c2, c3, cubicRoots);
            for (int i = 0; i < rootCount; i++) {
                roots[count++] = cubicRoots[i];
            }
            sortByMagnitude(roots, count);
            return count;
        }

        private static void load(float[] from, int index, double[] to) {
            to[0] = from[3 * index];
            to[1] = from[3 * index + 1];
            to[2] = from[3 * index + 2];
        }
    }

    private static final int MAX_ROOTS = 5;

    private static double triple(double[] a, double[] b, double[] c) {
        return a[0] * (b[1] * c[2] - b[2] * c[1])
                + a[1] * (b[2] * c[0] - b[0] * c[2])
                + a[2] * (b[0] * c[1] - b[1] * c[0]);
    }

    private static boolean nearlyZero(double value) {
        return Math.abs(value) <= 1.0e-8; // UE's SMALL_NUMBER default for IsNearlyZero
    }

    /** UE's {@code QuadraticSolve}: real roots of {@code a x² + b x + c}, linear when a vanishes. */
    private static int quadratic(double a, double b, double c, double[] out) {
        if (nearlyZero(a)) {
            if (nearlyZero(b)) {
                return 0;
            }
            out[0] = -c / b;
            return 1;
        }
        double p = b / a, q = c / a;
        double d = 0.25 * p * p - q;
        if (d >= 0) {
            d = Math.sqrt(d);
            out[0] = -0.5 * p - d;
            out[1] = -0.5 * p + d;
            return 2;
        }
        return 0;
    }

    /** UE's {@code CubicSolve} / {@code CubicRoots} (Viète): real roots of {@code a x³ + b x² + c x + d}. */
    private static int cubic(double a, double b, double c, double d, double[] out) {
        if (nearlyZero(a)) {
            return quadratic(b, c, d, out);
        }
        double ra = b / a, rb = c / a, rc = d / a;
        double a2 = ra * ra;
        double p = (a2 - 3.0 * rb) / 9.0;
        double q = (ra * (2.0 * a2 - 9.0 * rb) + 27.0 * rc) / 54.0;
        double p3 = p * p * p;
        double q2 = q * q;
        if (q2 <= p3 + 1.0e-8) {
            double t = Math.acos(Math.clamp(q / Math.sqrt(p3), -1.0, 1.0));
            ra /= 3.0;
            p = -2.0 * Math.sqrt(p);
            out[0] = p * Math.cos(t / 3.0) - ra;
            out[1] = p * Math.cos((t + 2.0 * Math.PI) / 3.0) - ra;
            out[2] = p * Math.cos((t - 2.0 * Math.PI) / 3.0) - ra;
            return 3;
        }
        double r1 = Math.pow(Math.abs(q) + Math.sqrt(q2 - p3), 1.0 / 3.0);
        if (q > 0) {
            r1 = -r1;
        }
        // Numerical Recipes guards the division by r1; UE tests the cubic's own x² coefficient there
        // (ClothingMeshUtils.cpp CubicRoots), which drops the second term whenever that coefficient is small
        double r2 = nearlyZero(r1) ? 0 : p / r1;
        ra /= 3.0;
        out[0] = (r1 + r2) - ra;
        if (!nearlyZero(0.8660254037844386 * (r1 - r2))) {
            return 1;
        }
        out[1] = -0.5 * (r1 + r2) - ra;
        return 2;
    }

    private static void sortByMagnitude(double[] values, int count) {
        for (int i = 1; i < count; i++) {
            double value = values[i];
            int j = i - 1;
            while (j >= 0 && Math.abs(values[j]) > Math.abs(value)) {
                values[j + 1] = values[j];
                j--;
            }
            values[j + 1] = value;
        }
    }
}
