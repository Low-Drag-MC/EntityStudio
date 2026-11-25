package com.lowdragmc.entitystudio.core.cloth;

import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * How each drawn vertex follows the simulated surface — UE's {@code FMeshToMeshVertData}, baked by
 * {@code ClothingMeshUtils::GenerateMeshToMeshVertData} and read back by {@code GpuSkinVertexFactory.ush}: a vertex is
 * pinned to a simulation triangle by barycentric coordinates and a distance along the triangle's interpolated normals,
 * once for its position and once for the tip of its normal. One reconstruction for both cases (design doc 72 §4.6):
 *
 * <ul>
 *   <li>The drawn submesh is the simulated one: every drawn vertex is a welded particle, so it is put on a corner of one
 *       triangle round that particle, exactly, with nothing searched for; only its normal's tip is solved, on that one
 *       triangle. One slot, whatever {@link ClothAsset#useMultipleInfluences} says: an exact corner is not improved by
 *       averaging it with its neighbours.
 *   <li>Another submesh drawn by a simulated one: the nearest triangle, or the five nearest with multiple influences,
 *       found through a grid over the simulated triangles.
 * </ul>
 *
 * <p>The normal's tip is baked {@link #NORMAL_TIP} along the drawn normal (UE's {@code VertPosition + VertNormal}, a
 * centimetre), and stored as its difference from the position's coordinates, so rebuilding the normal never subtracts
 * two nearly equal points.
 *
 * <p>Slot layout: {@link #influences()} slots per vertex, each a triangle of particles, the position's barycentric
 * coordinates and distance, the tip's less those, a weight, and how skinned it is.
 */
public final class ClothRenderMapping {

    /** UE's {@code NUM_INFLUENCES_PER_VERTEX} */
    public static final int MULTIPLE = 5;

    /** UE's {@code IsBelowThreshold} default, 0.1 cm: a particle whose max distance is below it stays skinned */
    static final float STATIC_DISTANCE = 0.001f;

    /**
     * Mesh units along the drawn normal its tip is baked at: UE's 1 cm. Far enough out that the solve is well defined,
     * near enough that the tip moves with the triangle's own frame — the corner's edges and normal — rather than with
     * the far corners' normals: one a whole unit out, bent, swung the drawn normal tens of degrees off.
     */
    static final double NORMAL_TIP = 0.01;

    private final int vertexCount;
    private final int influences;
    /** Three particles a slot */
    final int[] triangles;
    /** b0, b1, b2, distance along the interpolated normal (mesh units) a slot — for the position */
    final float[] positionBary;
    /** The tip of the drawn normal: its b0, b1, b2 and distance, each less the position's */
    final float[] normalBary;
    /** Multiple influences: the kernel weight, normalised over the vertex; 1 otherwise */
    final float[] weights;
    /**
     * 0 follows the cloth, 1 stays skinned: UE's {@code SourceMeshVertIndices[3] / 0xFFFF}, the static share of a
     * part-pinned triangle, folded together with the painted skin blend as {@code 1 - (1 - static)(1 - blend)}.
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

    /** The normal's tip per slot, each of the four less {@link #positionBary()}'s. Do not write. */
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
     * <p>UE's shader ({@code ClothingPosition}), with the normal rebuilt as the tip less the position directly:
     * {@code Σ Δbᵢ xᵢ + (bᵢ Δd + Δbᵢ (d + Δd)) s nᵢ}. The cloth share is the influences' weighted mean of
     * {@code 1 - skinned}, a slot that stays skinned (all three particles pinned, or painted skinned) counting in it with
     * nothing; UE divides by the fixed 5 instead, so a vertex with fewer than five triangles in reach of its kernel was
     * drawn partly skinned for no reason. Its position is the mean over the slots that follow the cloth, as UE's. And a
     * vertex counts as cloth as soon as any slot does, where UE looks at the first slot only.
     *
     * @param positions particles, any space; {@code normals} unit, the same space
     * @param scale     the mesh's scale in that space: distances are baked in mesh units (UE's {@code WorldScale})
     * @param out       position xyz then normal xyz
     * @return the cloth share, 0 when the vertex stays skinned
     */
    public float reconstruct(float[] positions, float[] normals, float scale, int vertex, float[] out) {
        float px = 0, py = 0, pz = 0, nx = 0, ny = 0, nz = 0, sum = 0, all = 0, cloth = 0;
        for (int k = 0; k < influences; k++) {
            int slot = vertex * influences + k;
            float w = influences > 1 ? weights[slot] : 1f;
            all += w;
            if (skinned[slot] >= 1f) {
                continue;
            }
            int a = 3 * triangles[3 * slot], b = 3 * triangles[3 * slot + 1], c = 3 * triangles[3 * slot + 2];
            int at = 4 * slot;
            float d = positionBary[at + 3] * scale;
            float b0 = positionBary[at], b1 = positionBary[at + 1], b2 = positionBary[at + 2];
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
            float db0 = normalBary[at], db1 = normalBary[at + 1], db2 = normalBary[at + 2];
            float dd = normalBary[at + 3] * scale;
            float tip = d + dd;
            float ka = b0 * dd + db0 * tip, kb = b1 * dd + db1 * tip, kc = b2 * dd + db2 * tip;
            nx += w
                    * (db0 * positions[a]
                            + db1 * positions[b]
                            + db2 * positions[c]
                            + ka * normals[a]
                            + kb * normals[b]
                            + kc * normals[c]);
            ny += w
                    * (db0 * positions[a + 1]
                            + db1 * positions[b + 1]
                            + db2 * positions[c + 1]
                            + ka * normals[a + 1]
                            + kb * normals[b + 1]
                            + kc * normals[c + 1]);
            nz += w
                    * (db0 * positions[a + 2]
                            + db1 * positions[b + 2]
                            + db2 * positions[c + 2]
                            + ka * normals[a + 2]
                            + kb * normals[b + 2]
                            + kc * normals[c + 2]);
            sum += w;
            cloth += w * (1 - skinned[slot]);
        }
        if (!(sum > 1.0e-4f)) {
            out[0] = out[1] = out[2] = out[3] = out[4] = 0;
            out[5] = 1;
            return 0;
        }
        float inverse = 1 / sum;
        out[0] = px * inverse;
        out[1] = py * inverse;
        out[2] = pz * inverse;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length > 1.0e-12f) {
            out[3] = nx / length;
            out[4] = ny / length;
            out[5] = nz / length;
        } else {
            out[3] = out[4] = 0;
            out[5] = 1;
        }
        return cloth / all;
    }

    // ---- the bake ----

    /**
     * @param simPositions     particles, mesh space; {@code simNormals} their averaged normals
     *                         ({@link ClothGeometry#averagedNormals})
     * @param pinned           particles below {@link #STATIC_DISTANCE} of max distance, for the static share
     * @param renderToParticle each drawn vertex's particle when the drawn submesh is the simulated one, else null
     * @param skinBlend        per render vertex, or empty for all cloth
     */
    static ClothRenderMapping bake(
            float[] simPositions,
            float[] simNormals,
            int[] simTriangles,
            boolean[] pinned,
            float[] renderPositions,
            float[] renderNormals,
            @Nullable int[] renderToParticle,
            boolean multiple,
            float kernelRadius,
            boolean smoothTransition,
            float[] skinBlend) {
        int vertexCount = renderPositions.length / 3;
        boolean corners = renderToParticle != null;
        int influences = multiple && !corners ? MULTIPLE : 1;
        ClothRenderMapping mapping = new ClothRenderMapping(vertexCount, influences);
        int triangleCount = simTriangles.length / 3;
        if (triangleCount == 0) {
            Arrays.fill(mapping.skinned, 1f);
            Arrays.fill(mapping.weights, 1f);
            return mapping;
        }
        Bake bake = new Bake(simPositions, simNormals, simTriangles);
        if (corners) {
            mapping.bakeCorners(bake, renderNormals, renderToParticle);
        } else {
            mapping.bakeNearest(bake, renderPositions, renderNormals, multiple, kernelRadius);
        }
        mapping.contributions(pinned, influences > 1, smoothTransition, skinBlend);
        return mapping;
    }

    /** Each drawn vertex on the corner of its particle's broadest triangle: exact, nothing searched. */
    private void bakeCorners(Bake bake, float[] renderNormals, int[] renderToParticle) {
        int[] incident = broadestIncident(bake.positions, bake.triangles, bake.normals.length / 3);
        double[] point = new double[3], tip = new double[3];
        double[] solved = bake.solved;
        for (int v = 0; v < vertexCount; v++) {
            int particle = renderToParticle[v];
            int triangle = particle < 0 ? -1 : incident[particle];
            weights[v] = 1;
            if (triangle < 0) {
                skinned[v] = 1; // used by no triangle the weld kept: drawn as skinned
                continue;
            }
            int corner =
                    bake.triangles[3 * triangle] == particle ? 0 : bake.triangles[3 * triangle + 1] == particle ? 1 : 2;
            ClothGeometry.load(bake.positions, particle, point);
            tipOf(point, renderNormals, v, bake.normals, particle, tip);
            bake.baryAndDistance(triangle, tip, Bake.TIP);
            System.arraycopy(bake.triangles, 3 * triangle, triangles, 3 * v, 3);
            positionBary[4 * v + corner] = 1;
            for (int i = 0; i < 3; i++) {
                normalBary[4 * v + i] = (float) (solved[Bake.TIP + i] - (i == corner ? 1 : 0));
            }
            normalBary[4 * v + 3] = (float) solved[Bake.TIP + 3];
        }
    }

    /** UE's nearest triangle, or its five nearest weighted by the kernel; through a grid, not by trying every one. */
    private void bakeNearest(
            Bake bake, float[] renderPositions, float[] renderNormals, boolean multiple, float kernelRadius) {
        Grid grid = new Grid(bake);
        double[] point = new double[3], tip = new double[3];
        for (int v = 0; v < vertexCount; v++) {
            ClothGeometry.load(renderPositions, v, point);
            tipOf(point, renderNormals, v, null, -1, tip);
            if (!multiple) {
                grid.nearest(point, 1);
                fill(v, bake, grid.best[0], point, tip, 1f);
                continue;
            }
            // UE's GetNBestTrianglesBaseIndices + Kernel + normalise (ClothingMeshUtils.cpp:334-437, 565-576)
            int found = grid.nearest(point, MULTIPLE);
            float sum = 0;
            for (int k = 0; k < MULTIPLE; k++) {
                int slot = v * MULTIPLE + k;
                if (k >= found) {
                    weights[slot] = 0;
                    skinned[slot] = 1;
                    continue;
                }
                float distance = (float) Math.sqrt(grid.bestDistance[k]);
                fill(slot, bake, grid.best[k], point, tip, kernel(distance, kernelRadius));
                sum += weights[slot];
            }
            if (sum > 0) {
                for (int k = 0; k < MULTIPLE; k++) {
                    weights[v * MULTIPLE + k] /= sum;
                }
            } else {
                // UE's FixZeroWeightVertices: nothing in reach, so the nearest triangle alone
                fill(v * MULTIPLE, bake, grid.best[0], point, tip, 1f);
                for (int k = 1; k < MULTIPLE; k++) {
                    weights[v * MULTIPLE + k] = 0;
                    skinned[v * MULTIPLE + k] = 1;
                }
            }
        }
    }

    /**
     * The tip of a drawn vertex's normal, {@link #NORMAL_TIP} out from {@code point}; along its particle's normal when it
     * has none of its own.
     */
    private static void tipOf(
            double[] point,
            float[] renderNormals,
            int vertex,
            @Nullable float[] particleNormals,
            int particle,
            double[] tip) {
        double nx = renderNormals[3 * vertex], ny = renderNormals[3 * vertex + 1], nz = renderNormals[3 * vertex + 2];
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (!(length > 1.0e-8) && particleNormals != null) {
            nx = particleNormals[3 * particle];
            ny = particleNormals[3 * particle + 1];
            nz = particleNormals[3 * particle + 2];
            length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        }
        double scale = length > 1.0e-8 ? NORMAL_TIP / length : 0;
        tip[0] = point[0] + nx * scale;
        tip[1] = point[1] + ny * scale;
        tip[2] = point[2] + nz * scale;
    }

    /** Per particle, the triangle round it with the largest area, -1 for none: the steadiest to solve a tip on. */
    private static int[] broadestIncident(float[] positions, int[] triangles, int particleCount) {
        int[] best = new int[particleCount];
        double[] area = new double[particleCount];
        Arrays.fill(best, -1);
        for (int t = 0; t < triangles.length / 3; t++) {
            double doubled = ClothGeometry.doubleAreaSquared(
                    positions, triangles[3 * t], triangles[3 * t + 1], triangles[3 * t + 2]);
            for (int k = 0; k < 3; k++) {
                int p = triangles[3 * t + k];
                if (best[p] < 0 || doubled > area[p]) {
                    best[p] = t;
                    area[p] = doubled;
                }
            }
        }
        return best;
    }

    private void fill(int slot, Bake bake, int triangle, double[] point, double[] tip, float weight) {
        System.arraycopy(bake.triangles, 3 * triangle, triangles, 3 * slot, 3);
        bake.baryAndDistance(triangle, point, Bake.POSITION);
        bake.baryAndDistance(triangle, tip, Bake.TIP);
        double[] solved = bake.solved;
        for (int i = 0; i < 4; i++) {
            positionBary[4 * slot + i] = (float) solved[Bake.POSITION + i];
            // the difference taken in doubles, before either is rounded
            normalBary[4 * slot + i] = (float) (solved[Bake.TIP + i] - solved[Bake.POSITION + i]);
        }
        weights[slot] = weight;
        skinned[slot] = 0;
    }

    /**
     * UE's {@code ComputeVertexContributions} ({@code ClothingMeshUtils.cpp:1150-1201}): a slot whose three particles are
     * all pinned (or, with multiple influences, whose weight is zero) stays skinned; one with all three free, or any slot
     * without smooth transitions, is all cloth; otherwise its pinned particles' share of the barycentric coordinates. Then
     * the painted blend on top. A slot that stays skinned keeps its weight: it still counts against the cloth's share.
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

    /**
     * The simulated triangles bucketed by a uniform grid over their bounds, each in every cell its box touches; a query
     * widens ring by ring round the point's cell until nothing further out can be nearer. The same answers as trying
     * every triangle, ties to the lower one included.
     */
    private static final class Grid {
        /** Cells at most: a mesh many times finer than that shares cells, which only costs a little more per query */
        private static final int MAX_CELLS = 1 << 18;

        private final Bake bake;
        private final double minX, minY, minZ, cell;
        private final int nx, ny, nz;
        private final int[] start;
        private final int[] items;
        private final int[] seen;
        private int query;

        /** The query's nearest, nearest first, and their squared distances */
        final int[] best = new int[MULTIPLE];

        final double[] bestDistance = new double[MULTIPLE];
        private int found;
        private int wanted;

        Grid(Bake bake) {
            this.bake = bake;
            float[] p = bake.positions;
            int[] t = bake.triangles;
            int count = t.length / 3;
            double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, z0 = Double.MAX_VALUE;
            double x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
            double extent = 0;
            for (int i = 0; i < count; i++) {
                double tx0 = Double.MAX_VALUE, ty0 = Double.MAX_VALUE, tz0 = Double.MAX_VALUE;
                double tx1 = -Double.MAX_VALUE, ty1 = -Double.MAX_VALUE, tz1 = -Double.MAX_VALUE;
                for (int k = 0; k < 3; k++) {
                    int at = 3 * t[3 * i + k];
                    tx0 = Math.min(tx0, p[at]);
                    ty0 = Math.min(ty0, p[at + 1]);
                    tz0 = Math.min(tz0, p[at + 2]);
                    tx1 = Math.max(tx1, p[at]);
                    ty1 = Math.max(ty1, p[at + 1]);
                    tz1 = Math.max(tz1, p[at + 2]);
                }
                extent += Math.max(tx1 - tx0, Math.max(ty1 - ty0, tz1 - tz0));
                x0 = Math.min(x0, tx0);
                y0 = Math.min(y0, ty0);
                z0 = Math.min(z0, tz0);
                x1 = Math.max(x1, tx1);
                y1 = Math.max(y1, ty1);
                z1 = Math.max(z1, tz1);
            }
            double size = Math.max(x1 - x0, Math.max(y1 - y0, z1 - z0));
            // about a triangle a cell; never so fine that the grid outgrows its budget
            double c = Math.max(extent / Math.max(count, 1), Math.max(size * 1.0e-3, 1.0e-6));
            while (cells(x1 - x0, c) * cells(y1 - y0, c) * cells(z1 - z0, c) > MAX_CELLS) {
                c *= 1.5;
            }
            cell = c;
            minX = x0;
            minY = y0;
            minZ = z0;
            nx = (int) cells(x1 - x0, c);
            ny = (int) cells(y1 - y0, c);
            nz = (int) cells(z1 - z0, c);
            // twice over the triangles' boxes of cells: count each cell's, then place them
            start = new int[nx * ny * nz + 1];
            int[] box = new int[6];
            for (int i = 0; i < count; i++) {
                box(i, box);
                for (int iz = box[2]; iz <= box[5]; iz++) {
                    for (int iy = box[1]; iy <= box[4]; iy++) {
                        for (int ix = box[0]; ix <= box[3]; ix++) {
                            start[(iz * ny + iy) * nx + ix + 1]++;
                        }
                    }
                }
            }
            for (int i = 1; i < start.length; i++) {
                start[i] += start[i - 1];
            }
            items = new int[start[start.length - 1]];
            int[] cursor = Arrays.copyOf(start, start.length - 1);
            for (int i = 0; i < count; i++) {
                box(i, box);
                for (int iz = box[2]; iz <= box[5]; iz++) {
                    for (int iy = box[1]; iy <= box[4]; iy++) {
                        for (int ix = box[0]; ix <= box[3]; ix++) {
                            items[cursor[(iz * ny + iy) * nx + ix]++] = i;
                        }
                    }
                }
            }
            seen = new int[count];
        }

        /** The cells a triangle's box covers: lowest x y z, then highest. */
        private void box(int triangle, int[] out) {
            out[0] = out[1] = out[2] = Integer.MAX_VALUE;
            out[3] = out[4] = out[5] = Integer.MIN_VALUE;
            for (int k = 0; k < 3; k++) {
                int at = 3 * bake.triangles[3 * triangle + k];
                int ix = index(bake.positions[at], minX, nx),
                        iy = index(bake.positions[at + 1], minY, ny),
                        iz = index(bake.positions[at + 2], minZ, nz);
                out[0] = Math.min(out[0], ix);
                out[1] = Math.min(out[1], iy);
                out[2] = Math.min(out[2], iz);
                out[3] = Math.max(out[3], ix);
                out[4] = Math.max(out[4], iy);
                out[5] = Math.max(out[5], iz);
            }
        }

        private static long cells(double extent, double cell) {
            return Math.max(1, (long) Math.ceil(extent / cell));
        }

        private int index(double value, double min, int count) {
            return Math.clamp((int) Math.floor((value - min) / cell), 0, count - 1);
        }

        /**
         * The {@code k} triangles nearest {@code point} into {@link #best}, nearest first, the lower one first in a
         * tie (UE's stable sort over the triangle list); how many there were.
         */
        int nearest(double[] point, int k) {
            query++;
            found = 0;
            wanted = k;
            int cx = index(point[0], minX, nx), cy = index(point[1], minY, ny), cz = index(point[2], minZ, nz);
            int reach =
                    Math.max(Math.max(Math.max(cx, nx - 1 - cx), Math.max(cy, ny - 1 - cy)), Math.max(cz, nz - 1 - cz));
            for (int ring = 0; ring <= reach; ring++) {
                for (int ix = cx - ring; ix <= cx + ring; ix++) {
                    for (int iy = cy - ring; iy <= cy + ring; iy++) {
                        if (Math.abs(ix - cx) == ring || Math.abs(iy - cy) == ring) {
                            for (int iz = cz - ring; iz <= cz + ring; iz++) {
                                visit(point, ix, iy, iz);
                            }
                        } else {
                            visit(point, ix, iy, cz - ring);
                            visit(point, ix, iy, cz + ring);
                        }
                    }
                }
                // anything not met yet lies in cells at least this ring's width further out
                double clear = ring * cell;
                if (found == k && bestDistance[k - 1] <= clear * clear) {
                    break;
                }
            }
            return found;
        }

        private void visit(double[] point, int ix, int iy, int iz) {
            if (ix < 0 || iy < 0 || iz < 0 || ix >= nx || iy >= ny || iz >= nz) {
                return;
            }
            int at = (iz * ny + iy) * nx + ix;
            for (int i = start[at]; i < start[at + 1]; i++) {
                int triangle = items[i];
                if (seen[triangle] == query) {
                    continue;
                }
                seen[triangle] = query;
                offer(triangle, bake.distanceSquared(point, triangle));
            }
        }

        private void offer(int triangle, double distance) {
            int at = found;
            while (at > 0
                    && (bestDistance[at - 1] > distance
                            || (bestDistance[at - 1] == distance && best[at - 1] > triangle))) {
                if (at < wanted) {
                    best[at] = best[at - 1];
                    bestDistance[at] = bestDistance[at - 1];
                }
                at--;
            }
            if (at < wanted) {
                best[at] = triangle;
                bestDistance[at] = distance;
                found = Math.min(found + 1, wanted);
            }
        }
    }

    /** The source surface being baked against, with the scratch its arithmetic needs: nothing allocated per vertex. */
    private static final class Bake {
        final float[] positions;
        final float[] normals;
        final int[] triangles;
        final double[] a = new double[3], b = new double[3], c = new double[3];
        final double[] na = new double[3], nb = new double[3], nc = new double[3];
        final double[] closest = new double[3];
        final double[] roots = new double[MAX_ROOTS];
        final double[] aw = new double[3], bw = new double[3], cw = new double[3];
        final double[] projected = new double[3], bary = new double[3];
        final double[] pa = new double[3], pb = new double[3], pc = new double[3];
        final double[] extrema = new double[2], cubicRoots = new double[3];
        /** Where in {@link #solved} the position's solve goes, and the tip's */
        static final int POSITION = 0, TIP = 4;
        /** The last solves in doubles, b0 b1 b2 d each, the position's then the tip's */
        final double[] solved = new double[8];

        Bake(float[] positions, float[] normals, int[] triangles) {
            this.positions = positions;
            this.normals = normals;
            this.triangles = triangles;
        }

        void load(int triangle) {
            ClothGeometry.load(positions, triangles[3 * triangle], a);
            ClothGeometry.load(positions, triangles[3 * triangle + 1], b);
            ClothGeometry.load(positions, triangles[3 * triangle + 2], c);
            ClothGeometry.load(normals, triangles[3 * triangle], na);
            ClothGeometry.load(normals, triangles[3 * triangle + 1], nb);
            ClothGeometry.load(normals, triangles[3 * triangle + 2], nc);
        }

        double distanceSquared(double[] point, int triangle) {
            ClothGeometry.load(positions, triangles[3 * triangle], a);
            ClothGeometry.load(positions, triangles[3 * triangle + 1], b);
            ClothGeometry.load(positions, triangles[3 * triangle + 2], c);
            ClothGeometry.closestPointOnTriangle(point, a, b, c, closest);
            return ClothGeometry.distanceSquared(point, closest);
        }

        /**
         * UE's {@code GetPointBaryAndDistWithNormals} ({@code ClothingMeshUtils.cpp:1035-1148}), after Bridson et al.
         * 2002: the {@code w} for which the point lies in the plane of {@code A + w NA, B + w NB, C + w NC}, a root of a
         * cubic; of the roots no further than three times the point's distance from the triangle, the first whose
         * coordinates are all in [0, 1], else the one nearest (½, ½, ½); the flat projection when nothing reprojects to
         * within a hundredth of a millimetre. Into {@link #solved} at {@code half}.
         */
        void baryAndDistance(int triangle, double[] point, int half) {
            load(triangle);
            int count = coplanarity(point);
            if (count == 0) {
                planar(point, half);
                return;
            }
            ClothGeometry.closestPointOnTriangle(point, a, b, c, closest);
            double distanceToTriangle = Math.sqrt(ClothGeometry.distanceSquared(point, closest));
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
                    put(half, bestB0, bestB1, bestB2, bestW);
                    return;
                }
            }
            planar(point, half);
        }

        /** UE's {@code GetPointBaryAndDist}: flat onto the triangle's plane, the distance along its normal. */
        private void planar(double[] point, int half) {
            double tx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]);
            double ty = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]);
            double tz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
            double length = Math.sqrt(tx * tx + ty * ty + tz * tz);
            double nx = tx / length, ny = ty / length, nz = tz / length;
            double height = nx * (point[0] - a[0]) + ny * (point[1] - a[1]) + nz * (point[2] - a[2]);
            projected[0] = point[0] - height * nx;
            projected[1] = point[1] - height * ny;
            projected[2] = point[2] - height * nz;
            ClothGeometry.barycentric(projected, a, b, c, bary);
            put(half, bary[0], bary[1], bary[2], height);
        }

        private void put(int half, double b0, double b1, double b2, double d) {
            solved[half] = b0;
            solved[half + 1] = b1;
            solved[half + 2] = b2;
            solved[half + 3] = d;
        }

        /**
         * UE's {@code CoplanarityParam}: the roots and near-double roots of
         * {@code [(A + w NA) - P, (B + w NB) - P, (C + w NC) - P] = 0}, smallest first, into {@link #roots}.
         */
        int coplanarity(double[] point) {
            for (int i = 0; i < 3; i++) {
                pa[i] = a[i] - point[i];
                pb[i] = b[i] - point[i];
                pc[i] = c[i] - point[i];
            }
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
            int extremaCount = quadratic(3 * c0, 2 * c1, c2, extrema);
            int count = 0;
            for (int i = 0; i < extremaCount; i++) {
                double x = extrema[i];
                double value = c0 * x * x * x + c1 * x * x + c2 * x + c3;
                if (Math.abs(value) <= tolerance) {
                    roots[count++] = x;
                }
            }
            int rootCount = cubic(c0, c1, c2, c3, cubicRoots);
            for (int i = 0; i < rootCount; i++) {
                roots[count++] = cubicRoots[i];
            }
            sortByMagnitude(roots, count);
            return count;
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
