package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;

/** The triangle arithmetic the cloth build and its render mapping share. Allocates; nothing here runs per frame. */
final class ClothGeometry {

    /**
     * Blocks: vertices this close are one particle. UE welds only exact duplicates ({@code SMALL_NUMBER²} on the squared
     * distance, {@code ClothingAssetFactory.cpp:356-398}); exporters write each face of a Blockbench box on its own and
     * round them separately, so a tenth of a millimetre — {@code SkinnedGeometry}'s weld — is the tolerance here.
     */
    static final float WELD = 1.0e-4f;

    /** Square blocks²: a triangle whose doubled area squared is below this has no facing. */
    static final double DEGENERATE = 1.0e-14;

    private ClothGeometry() {}

    /** A submesh's vertices merged by position, and its triangles over the merged points. */
    record Weld(int particleCount, float[] positions, int[] vertexToParticle, int[] triangles, int droppedTriangles) {}

    /**
     * Merges coincident vertices into particles, in the order their first vertex appears, and keeps only particles some
     * triangle uses: a vertex no triangle reaches has nothing to hang it and would fall for ever. Triangles that welding
     * folds to a line are dropped (UE refuses to build the cloth instead), and so is a triangle over the same three
     * particles as an earlier one, either way round: the two layers of a double-sided sheet or a Blockbench cube of no
     * depth weld onto one surface, and kept twice it would have its facing cancelled out, its bending counted twice and
     * twice its mass. The back layer's drawn vertices still follow the surface ({@link ClothRenderMapping}).
     */
    static Weld weld(float[] positions, int[] indices) {
        int vertexCount = positions.length / 3;
        int[] group = new int[vertexCount];
        IntArrayList groupFirstVertex = new IntArrayList();
        Long2ObjectOpenHashMap<IntArrayList> cells = new Long2ObjectOpenHashMap<>();
        for (int v = 0; v < vertexCount; v++) {
            float x = positions[3 * v], y = positions[3 * v + 1], z = positions[3 * v + 2];
            long cx = (long) Math.floor(x / WELD), cy = (long) Math.floor(y / WELD), cz = (long) Math.floor(z / WELD);
            int found = -1;
            search:
            for (long dx = -1; dx <= 1; dx++) {
                for (long dy = -1; dy <= 1; dy++) {
                    for (long dz = -1; dz <= 1; dz++) {
                        IntArrayList candidates = cells.get(cellKey(cx + dx, cy + dy, cz + dz));
                        if (candidates == null) {
                            continue;
                        }
                        for (int k = 0; k < candidates.size(); k++) {
                            int g = candidates.getInt(k);
                            int first = groupFirstVertex.getInt(g);
                            float ex = positions[3 * first] - x,
                                    ey = positions[3 * first + 1] - y,
                                    ez = positions[3 * first + 2] - z;
                            if (ex * ex + ey * ey + ez * ez <= WELD * WELD) {
                                found = g;
                                break search;
                            }
                        }
                    }
                }
            }
            if (found < 0) {
                found = groupFirstVertex.size();
                groupFirstVertex.add(v);
                cells.computeIfAbsent(cellKey(cx, cy, cz), k -> new IntArrayList())
                        .add(found);
            }
            group[v] = found;
        }

        IntArrayList kept = new IntArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        int dropped = 0;
        for (int t = 0; t + 2 < indices.length; t += 3) {
            int a = group[indices[t]], b = group[indices[t + 1]], c = group[indices[t + 2]];
            if (a == b || b == c || a == c || doubleAreaSquared(positions, groupFirstVertex, a, b, c) < DEGENERATE) {
                dropped++;
                continue;
            }
            if (!seen.add(triangleKey(a, b, c))) {
                dropped++;
                continue;
            }
            kept.add(a);
            kept.add(b);
            kept.add(c);
        }
        int[] groupToParticle = new int[groupFirstVertex.size()];
        Arrays.fill(groupToParticle, -1);
        boolean[] used = new boolean[groupFirstVertex.size()];
        for (int i = 0; i < kept.size(); i++) {
            used[kept.getInt(i)] = true;
        }
        int particles = 0;
        for (int g = 0; g < used.length; g++) {
            if (used[g]) {
                groupToParticle[g] = particles++;
            }
        }
        float[] particlePositions = new float[3 * particles];
        for (int g = 0; g < used.length; g++) {
            int p = groupToParticle[g];
            if (p >= 0) {
                System.arraycopy(positions, 3 * groupFirstVertex.getInt(g), particlePositions, 3 * p, 3);
            }
        }
        int[] triangles = new int[kept.size()];
        for (int i = 0; i < triangles.length; i++) {
            triangles[i] = groupToParticle[kept.getInt(i)];
        }
        int[] vertexToParticle = new int[vertexCount];
        for (int v = 0; v < vertexCount; v++) {
            vertexToParticle[v] = groupToParticle[group[v]];
        }
        return new Weld(particles, particlePositions, vertexToParticle, triangles, dropped);
    }

    private static long cellKey(long x, long y, long z) {
        return x * 73856093L ^ y * 19349663L ^ z * 83492791L;
    }

    /** Three points in any order as one key, 21 bits each: a cloth of two million points is not a cloth. */
    static long triangleKey(int a, int b, int c) {
        int lo = Math.min(a, Math.min(b, c)), hi = Math.max(a, Math.max(b, c));
        int mid = a + b + c - lo - hi;
        return ((long) lo << 42) | ((long) mid << 21) | hi;
    }

    private static double doubleAreaSquared(float[] positions, IntArrayList firstVertex, int a, int b, int c) {
        return doubleAreaSquared(positions, firstVertex.getInt(a), firstVertex.getInt(b), firstVertex.getInt(c));
    }

    /** The squared doubled area of the triangle over points {@code a b c} of a list. */
    static double doubleAreaSquared(float[] positions, int a, int b, int c) {
        int ia = 3 * a, ib = 3 * b, ic = 3 * c;
        double ux = positions[ib] - positions[ia],
                uy = positions[ib + 1] - positions[ia + 1],
                uz = positions[ib + 2] - positions[ia + 2];
        double vx = positions[ic] - positions[ia],
                vy = positions[ic + 1] - positions[ia + 1],
                vz = positions[ic + 2] - positions[ia + 2];
        double cx = uy * vz - uz * vy, cy = uz * vx - ux * vz, cz = ux * vy - uy * vx;
        return cx * cx + cy * cy + cz * cz;
    }

    /**
     * UE's {@code ComputeAveragedNormals} ({@code ClothingMeshUtils.cpp:178-209}), which the runtime repeats
     * ({@code TriangleMesh.cpp:441-536}): every face counts the same whatever its area, degenerate faces not at all, and a
     * point with no facing left points along X.
     *
     * <p>The face normal is {@code (p1 - p0) × (p2 - p0)}, the front of a glTF triangle. UE writes
     * {@code (p2 - p0) × (p1 - p0)} because its triangles are the other way round in its left-handed space — its pressure
     * pushes towards the front for a positive value with that formula ({@code ChaosClothConfig.h}, Pressure) — and then
     * negates the result before the mapping and the shader use it. The two signs cancel; ours is the front throughout.
     */
    static void averagedNormals(float[] positions, int[] triangles, int count, float[] out) {
        Arrays.fill(out, 0, 3 * count, 0f);
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int a = 3 * triangles[t], b = 3 * triangles[t + 1], c = 3 * triangles[t + 2];
            float ux = positions[b] - positions[a],
                    uy = positions[b + 1] - positions[a + 1],
                    uz = positions[b + 2] - positions[a + 2];
            float vx = positions[c] - positions[a],
                    vy = positions[c + 1] - positions[a + 1],
                    vz = positions[c + 2] - positions[a + 2];
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(length > 1.0e-12f)) {
                continue;
            }
            nx /= length;
            ny /= length;
            nz /= length;
            out[a] += nx;
            out[a + 1] += ny;
            out[a + 2] += nz;
            out[b] += nx;
            out[b + 1] += ny;
            out[b + 2] += nz;
            out[c] += nx;
            out[c + 1] += ny;
            out[c + 2] += nz;
        }
        for (int i = 0; i < count; i++) {
            float x = out[3 * i], y = out[3 * i + 1], z = out[3 * i + 2];
            float length = (float) Math.sqrt(x * x + y * y + z * z);
            if (length > 1.0e-12f) {
                out[3 * i] = x / length;
                out[3 * i + 1] = y / length;
                out[3 * i + 2] = z / length;
            } else {
                out[3 * i] = 1;
                out[3 * i + 1] = 0;
                out[3 * i + 2] = 0;
            }
        }
    }

    /** The point of triangle abc nearest p (Ericson, Real-Time Collision Detection 5.1.5), into {@code out}. */
    static void closestPointOnTriangle(double[] p, double[] a, double[] b, double[] c, double[] out) {
        double abx = b[0] - a[0], aby = b[1] - a[1], abz = b[2] - a[2];
        double acx = c[0] - a[0], acy = c[1] - a[1], acz = c[2] - a[2];
        double apx = p[0] - a[0], apy = p[1] - a[1], apz = p[2] - a[2];
        double d1 = abx * apx + aby * apy + abz * apz, d2 = acx * apx + acy * apy + acz * apz;
        if (d1 <= 0 && d2 <= 0) {
            copy(a, out);
            return;
        }
        double bpx = p[0] - b[0], bpy = p[1] - b[1], bpz = p[2] - b[2];
        double d3 = abx * bpx + aby * bpy + abz * bpz, d4 = acx * bpx + acy * bpy + acz * bpz;
        if (d3 >= 0 && d4 <= d3) {
            copy(b, out);
            return;
        }
        double vc = d1 * d4 - d3 * d2;
        if (vc <= 0 && d1 >= 0 && d3 <= 0) {
            double v = d1 / (d1 - d3);
            out[0] = a[0] + v * abx;
            out[1] = a[1] + v * aby;
            out[2] = a[2] + v * abz;
            return;
        }
        double cpx = p[0] - c[0], cpy = p[1] - c[1], cpz = p[2] - c[2];
        double d5 = abx * cpx + aby * cpy + abz * cpz, d6 = acx * cpx + acy * cpy + acz * cpz;
        if (d6 >= 0 && d5 <= d6) {
            copy(c, out);
            return;
        }
        double vb = d5 * d2 - d1 * d6;
        if (vb <= 0 && d2 >= 0 && d6 <= 0) {
            double w = d2 / (d2 - d6);
            out[0] = a[0] + w * acx;
            out[1] = a[1] + w * acy;
            out[2] = a[2] + w * acz;
            return;
        }
        double va = d3 * d6 - d5 * d4;
        if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0) {
            double w = (d4 - d3) / ((d4 - d3) + (d5 - d6));
            out[0] = b[0] + w * (c[0] - b[0]);
            out[1] = b[1] + w * (c[1] - b[1]);
            out[2] = b[2] + w * (c[2] - b[2]);
            return;
        }
        double denominator = 1 / (va + vb + vc);
        double v = vb * denominator, w = vc * denominator;
        out[0] = a[0] + abx * v + acx * w;
        out[1] = a[1] + aby * v + acy * w;
        out[2] = a[2] + abz * v + acz * w;
    }

    /** Point {@code index} of an xyz list, into {@code to}. */
    static void load(float[] from, int index, double[] to) {
        to[0] = from[3 * index];
        to[1] = from[3 * index + 1];
        to[2] = from[3 * index + 2];
    }

    static double distanceSquared(double[] a, double[] b) {
        double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
        return x * x + y * y + z * z;
    }

    /**
     * UE's {@code FMath::ComputeBaryCentric2D}: the barycentric coordinates of {@code p}, assumed in the triangle's
     * plane, by signed sub-areas along the triangle's normal; the third is one minus the others.
     */
    static void barycentric(double[] p, double[] a, double[] b, double[] c, double[] out) {
        double nx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]);
        double ny = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]);
        double nz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        double ux = nx / length, uy = ny / length, uz = nz / length;
        double areaInverse = 1 / (ux * nx + uy * ny + uz * nz);
        out[0] = (ux * cross(b, c, p, 0) + uy * cross(b, c, p, 1) + uz * cross(b, c, p, 2)) * areaInverse;
        out[1] = (ux * cross(c, a, p, 0) + uy * cross(c, a, p, 1) + uz * cross(c, a, p, 2)) * areaInverse;
        out[2] = 1 - out[0] - out[1];
    }

    /** Component {@code axis} of {@code (u - p) × (v - p)}. */
    private static double cross(double[] u, double[] v, double[] p, int axis) {
        double ux = u[0] - p[0], uy = u[1] - p[1], uz = u[2] - p[2];
        double vx = v[0] - p[0], vy = v[1] - p[1], vz = v[2] - p[2];
        return switch (axis) {
            case 0 -> uy * vz - uz * vy;
            case 1 -> uz * vx - ux * vz;
            default -> ux * vy - uy * vx;
        };
    }

    private static void copy(double[] from, double[] to) {
        to[0] = from[0];
        to[1] = from[1];
        to[2] = from[2];
    }

    /** A cheap fingerprint of a vertex list: positions to a tenth of a millimetre, in order (design doc 72 §4.1). */
    static long positionHash(float[] positions) {
        long hash = 0xcbf29ce484222325L;
        for (float value : positions) {
            hash ^= Math.round(value / WELD);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
