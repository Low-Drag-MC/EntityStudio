package com.lowdragmc.entitystudio.core.cloth;

import java.util.Arrays;
import org.jetbrains.annotations.Nullable;

/**
 * A cloth's collisions with itself, UE's two kinds on the legacy path ({@code ChaosClothConstraints.cpp:505-557,
 * 1850-1891}), each found once a substep and resolved every iteration after the colliders:
 * <ul>
 *   <li><b>Triangles</b> — {@code FPBDTriangleMeshCollisions} finds, for each free point, the cloth's triangles within
 *       reach on a spatial hash; {@code FPBDCollisionSpringConstraintsBase} keeps the three nearest that are not its
 *       neighbours and not already that close in the animation, and pushes the point and the triangle apart to twice the
 *       thickness with friction.
 *   <li><b>Spheres</b> — {@code FPBDSelfCollisionSphereConstraints}: a sphere on each of a thinned set of points, every
 *       pair within a cell of each other a spring that only pushes.
 * </ul>
 *
 * <p>Everything is sized when the cloth is built: the hash's table, its chains and the contacts (three a point, UE's
 * limit) are arrays made here, so a frame allocates nothing. The sphere pairs are the one list that can grow, the first
 * time a cloth crumples further than it ever has, and only to {@link #PAIRS_PER_SPHERE} a sphere.
 *
 * <p>A cloth collapsed to a point — a part hidden by scaling its bones to 0, the cloth reset onto that pose — has every
 * point within reach of every triangle and sphere: all against all, a hundred milliseconds a substep on a big sheet.
 * Three bounds, none of them UE's: a substep whose animation has the whole cloth that close searches nothing (for the
 * triangles that is exact: UE would drop every contact as one the animation already has that close; for the spheres it
 * leaves a hidden cloth's points where they are rather than pushing them apart), a point looks at no more than
 * {@link #VISITS_PER_POINT} triangles, and the pairs stop at their cap.
 *
 * <p>With UE's {@code bUseSelfIntersections} on, {@link ClothSelfIntersection} analyses the substep first, on the same
 * hash: its colours keep some pairs out of the search and turn others round, so a part that has gone through is pulled
 * back, and it shrinks what it cannot colour ({@link #applyIntersections}).
 */
final class ClothSelfCollision {

    /** UE's {@code BackCompatStiffness}: the legacy config does not expose the springs' stiffness */
    static final float STIFFNESS = 0.5f;
    /** UE's {@code MaxConnectionsPerPoint} */
    static final int CONTACTS_PER_POINT = 3;
    /** UE's {@code ExtraThicknessMult}: a point looks this much past the thickness on its side and on the triangle's */
    static final float EXTRA_THICKNESS = 1.5f;
    /**
     * Ours: the most triangles one point's search looks at. A flat sheet's point meets about a hundred; this is room for
     * ten layers folded onto each other, and the bound on a cloth crushed to a point while its animation is not.
     */
    static final int VISITS_PER_POINT = 1024;
    /** Ours: the most sphere pairs, per sphere. Spheres a diameter apart at rest meet a few each, crumpled a dozen or so. */
    static final int PAIRS_PER_SPHERE = 32;
    /** The hash's cell sizes are the powers of two from 2⁻¹²⁶ to 2¹²⁶ blocks: a cell's level is its exponent */
    private static final int LEVEL_LIMIT = 126;

    private static final int NOT_HASHED = Integer.MIN_VALUE;

    private final int n;
    // ---- triangles ----
    private final int[] ringStart, ringNeighbours;
    private final int[] triangles;
    private final int[] points;
    private final int triangleCount;
    private final float[] box;
    /** Each triangle's level (its cell 2^level blocks wide) and its cell there, keyed by its box's low corner */
    private final int[] level, cellX, cellY, cellZ, next;

    private final int[] head;
    private final int tableMask;
    /** The levels some triangle is at this substep, and which those are */
    private final boolean[] levelUsed = new boolean[2 * LEVEL_LIMIT + 1];

    private final int[] usedLevels = new int[2 * LEVEL_LIMIT + 1];
    private int usedLevelCount;
    /** Hash entries the last search looked at, for the cost tests */
    private long visited;
    // the contacts: point, triangle's three, the three barycentric weights, which side, and whether the intersection
    // colours turned it round (UE's EConstraintType::GIAFlipped, which has no friction)
    private final int[] contactPoint, contactA, contactB, contactC;
    private final float[] contactBary;
    private final boolean[] contactFlip, contactTurned;
    private int contacts;
    // the nearest few of one point's
    private final int[] nearTriangle = new int[CONTACTS_PER_POINT];
    private final float[] nearPhi = new float[CONTACTS_PER_POINT];
    private final float[] nearBary = new float[3 * CONTACTS_PER_POINT];
    private final float[] nearClosest = new float[3 * CONTACTS_PER_POINT];
    private final float[] bary = new float[3];
    private final float[] closest = new float[3];
    /** Which point's neighbours each particle was last marked for: a lookup a candidate, not a search */
    private final int[] neighbourOf;
    /** Null unless the cloth was built with self intersections */
    @Nullable
    private final ClothSelfIntersection intersections;
    /** {@link #intersections} when this substep's search ran it, else null */
    @Nullable
    private ClothSelfIntersection analysed;

    // ---- spheres ----
    private final int[] spheres;
    private final int[] sphereCellX, sphereCellY, sphereCellZ, sphereNext, sphereHead;
    private final int sphereMask;
    private int[] pairA, pairB;
    private int pairs;
    private final int maxPairs;

    ClothSelfCollision(ClothBuild build) {
        n = build.particleCount;
        ringStart = build.ringStart;
        ringNeighbours = build.ringNeighbours;
        triangles = build.selfTriangles;
        points = build.selfPoints;
        triangleCount = triangles == null ? 0 : triangles.length / 3;
        box = new float[6 * triangleCount];
        level = new int[triangleCount];
        cellX = new int[triangleCount];
        cellY = new int[triangleCount];
        cellZ = new int[triangleCount];
        next = new int[triangleCount];
        int table = tableSize(triangleCount);
        head = new int[table];
        tableMask = table - 1;
        int capacity = points == null ? 0 : CONTACTS_PER_POINT * points.length;
        contactPoint = new int[capacity];
        contactA = new int[capacity];
        contactB = new int[capacity];
        contactC = new int[capacity];
        contactBary = new float[3 * capacity];
        contactFlip = new boolean[capacity];
        contactTurned = new boolean[capacity];
        neighbourOf = new int[n];
        Arrays.fill(neighbourOf, -1);
        intersections = build.selfIntersectionTopology == null
                ? null
                : new ClothSelfIntersection(build.selfIntersectionTopology, triangles, n);

        spheres = build.sphereParticles;
        int sphereCount = spheres == null ? 0 : spheres.length;
        sphereCellX = new int[sphereCount];
        sphereCellY = new int[sphereCount];
        sphereCellZ = new int[sphereCount];
        sphereNext = new int[sphereCount];
        int sphereTable = tableSize(sphereCount);
        sphereHead = new int[sphereTable];
        sphereMask = sphereTable - 1;
        // UE reserves MaxNumExpectedConnectionsPerParticle (3) a sphere; thinned points packed in a plane meet more
        maxPairs = Math.max(16, PAIRS_PER_SPHERE * sphereCount);
        pairA = new int[Math.max(16, 8 * sphereCount)];
        pairB = new int[pairA.length];
    }

    private static int tableSize(int entries) {
        int size = 16;
        while (size < 2 * entries) {
            size <<= 1;
        }
        return size;
    }

    boolean hasTriangles() {
        return triangleCount > 0 && points.length > 0;
    }

    boolean hasSpheres() {
        return spheres != null && spheres.length > 1;
    }

    int contactCount() {
        return contacts;
    }

    int pairCount() {
        return pairs;
    }

    int sphereCount() {
        return spheres == null ? 0 : spheres.length;
    }

    long visited() {
        return visited;
    }

    /** The intersection analysis, null unless the cloth was built with it. */
    @Nullable
    ClothSelfIntersection intersections() {
        return intersections;
    }

    /**
     * Whether the animation has every particle within {@code reach} of each other this substep — the cloth collapsed to
     * a point: its box's diagonal is under it.
     */
    private boolean animationWithin(float[] animation, float reach) {
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 3 * n; i += 3) {
            minX = Math.min(minX, animation[i]);
            maxX = Math.max(maxX, animation[i]);
            minY = Math.min(minY, animation[i + 1]);
            maxY = Math.max(maxY, animation[i + 1]);
            minZ = Math.min(minZ, animation[i + 2]);
            maxZ = Math.max(maxZ, animation[i + 2]);
        }
        float dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;
        return dx * dx + dy * dy + dz * dz < reach * reach;
    }

    // =====================================================================================================
    // Triangles
    // =====================================================================================================

    /**
     * UE's {@code FPBDTriangleMeshCollisions::Init} then {@code FPBDCollisionSpringConstraintsBase::Init} ({@code
     * PBDCollisionSpringConstraintsBase.cpp:137-341}), on the substep's start {@code x}: the triangles hashed, then for
     * each free point every triangle whose nearest point is within one and a half thicknesses each side of it, its
     * neighbours left out, the three nearest kept, and of those the ones the animation does not already have that close.
     * Which side the point is on decides which way it is pushed.
     *
     * @param animation where the animation has every particle this substep (UE's interpolated animation positions)
     */
    void findContacts(float[] x, float[] invM, float[] animation, float thickness) {
        findContacts(x, invM, animation, thickness, false);
    }

    /**
     * As above, and with {@code intersections} (and a build that made it) the intersection analysis first, on the same
     * hash, as UE's {@code Init} runs it before handing its colours to the springs' ({@code ChaosClothConstraints.cpp:
     * 1860-1861}). The analysis runs whatever the thickness and the animation: it looks for edges through triangles,
     * not for anything near.
     */
    void findContacts(float[] x, float[] invM, float[] animation, float thickness, boolean intersections) {
        contacts = 0;
        visited = 0;
        analysed = null;
        if (!hasTriangles()) {
            return;
        }
        ClothSelfIntersection analysis = intersections ? this.intersections : null;
        float doubleThickness = 2 * thickness;
        // every contact would be dropped below as one the animation already has that close
        boolean springs = thickness > 0 && !animationWithin(animation, doubleThickness);
        if (!springs && analysis == null) {
            return;
        }
        hashTriangles(x, thickness);
        if (analysis != null) {
            analysis.analyse(x, invM, this);
            analysed = analysis;
        }
        if (!springs) {
            return;
        }
        // one and a half on the point's side and on the triangle's: UE's PointProximityQuery's TotalThickness
        float reach = EXTRA_THICKNESS * thickness + EXTRA_THICKNESS * thickness;
        for (int pointIndex : points) {
            if (invM[pointIndex] == 0) {
                continue;
            }
            int k = 3 * pointIndex;
            float px = x[k], py = x[k + 1], pz = x[k + 2];
            for (int r = ringStart[pointIndex]; r < ringStart[pointIndex + 1]; r++) {
                neighbourOf[ringNeighbours[r]] = pointIndex;
            }
            int near = nearest(x, pointIndex, px, py, pz, reach, analysed);
            for (int j = 0; j < near; j++) {
                int t = nearTriangle[j];
                int a = triangles[3 * t], b = triangles[3 * t + 1], c = triangles[3 * t + 2];
                float b0 = nearBary[3 * j], b1 = nearBary[3 * j + 1], b2 = nearBary[3 * j + 2];
                // already this close in the animation: a layer laid on another, not one fallen through it
                float rx = animation[k] - b0 * animation[3 * a] - b1 * animation[3 * b] - b2 * animation[3 * c];
                float ry = animation[k + 1]
                        - b0 * animation[3 * a + 1]
                        - b1 * animation[3 * b + 1]
                        - b2 * animation[3 * c + 1];
                float rz = animation[k + 2]
                        - b0 * animation[3 * a + 2]
                        - b1 * animation[3 * b + 2]
                        - b2 * animation[3 * c + 2];
                if (rx * rx + ry * ry + rz * rz < doubleThickness * doubleThickness) {
                    continue;
                }
                // which side of the triangle the point is on now: it is pushed further that way
                float[] normal = triangleNormal(x, a, b, c, closest);
                float side = (px - nearClosest[3 * j]) * normal[0]
                        + (py - nearClosest[3 * j + 1]) * normal[1]
                        + (pz - nearClosest[3 * j + 2]) * normal[2];
                // on the other side of a contour from the triangle: pulled back through it instead
                boolean turned = analysed != null && analysed.flips(pointIndex, a, b, c, t);
                boolean flip = (side < 0) != turned;
                int i = contacts++;
                contactPoint[i] = pointIndex;
                contactA[i] = a;
                contactB[i] = b;
                contactC[i] = c;
                contactBary[3 * i] = b0;
                contactBary[3 * i + 1] = b1;
                contactBary[3 * i + 2] = b2;
                contactFlip[i] = flip;
                contactTurned[i] = turned;
            }
        }
    }

    /**
     * UE's {@code FPBDTriangleMeshIntersections::Apply} on the prediction, the contours this substep's analysis could
     * not colour shrunk: after the springs are found and before the tethers ({@code ChaosClothConstraints.cpp:
     * 1893-1906}). Nothing when the search did not run the analysis.
     */
    void applyIntersections(float[] p, float[] invM) {
        if (analysed != null) {
            analysed.applyMinimization(p, invM);
        }
    }

    /**
     * UE's {@code THierarchicalSpatialHash} ({@code HierarchicalSpatialHash.h:213-241}, built at {@code
     * PBDTriangleMeshCollisions.cpp:1402-1405}): each triangle at the level whose cells are as wide as its box's longest
     * side, never below {@code 2 · 2 · thickness} (UE's MinLodSize), so one stretched triangle does not make every cell
     * as wide as it. UE adds a triangle to every cell its box covers; this keys it by its box's low corner alone and a
     * search reaches one cell further back — the same triangles, one entry each, so the arrays are the triangle count.
     */
    private void hashTriangles(float[] x, float thickness) {
        int lowest = Math.clamp(ceilLog2(4 * thickness), -LEVEL_LIMIT, LEVEL_LIMIT);
        for (int i = 0; i < usedLevelCount; i++) {
            levelUsed[usedLevels[i] + LEVEL_LIMIT] = false;
        }
        usedLevelCount = 0;
        Arrays.fill(head, -1);
        for (int t = 0; t < triangleCount; t++) {
            int a = 3 * triangles[3 * t], b = 3 * triangles[3 * t + 1], c = 3 * triangles[3 * t + 2];
            float extent = 0;
            for (int axis = 0; axis < 3; axis++) {
                float lo = Math.min(x[a + axis], Math.min(x[b + axis], x[c + axis]));
                float hi = Math.max(x[a + axis], Math.max(x[b + axis], x[c + axis]));
                box[6 * t + axis] = lo;
                box[6 * t + 3 + axis] = hi;
                extent = Math.max(extent, hi - lo);
            }
            int l = Math.max(lowest, ceilLog2(extent));
            // a point gone to infinity or NaN, or a triangle wider than any cell: no cell holds it
            if (!(extent < Float.POSITIVE_INFINITY) || l > LEVEL_LIMIT) {
                level[t] = NOT_HASHED;
                continue;
            }
            float inverse = Math.scalb(1f, -l);
            int cx = floor(box[6 * t] * inverse),
                    cy = floor(box[6 * t + 1] * inverse),
                    cz = floor(box[6 * t + 2] * inverse);
            level[t] = l;
            cellX[t] = cx;
            cellY[t] = cy;
            cellZ[t] = cz;
            int slot = hash(cx, cy, cz, l) & tableMask;
            next[t] = head[slot];
            head[slot] = t;
            if (!levelUsed[l + LEVEL_LIMIT]) {
                levelUsed[l + LEVEL_LIMIT] = true;
                usedLevels[usedLevelCount++] = l;
            }
        }
    }

    /**
     * The point's nearest few triangles within {@code reach}, its neighbours (marked in {@link #neighbourOf}) and those
     * the intersection analysis keeps it from left out: at each level in use, the cells from one back of the point's
     * reach to its top. At most {@link #VISITS_PER_POINT} entries looked at.
     */
    private int nearest(
            float[] x, int pointIndex, float px, float py, float pz, float reach, @Nullable ClothSelfIntersection gia) {
        float loX = px - reach, loY = py - reach, loZ = pz - reach;
        float hiX = px + reach, hiY = py + reach, hiZ = pz + reach;
        int near = 0;
        int budget = VISITS_PER_POINT;
        for (int i = 0; i < usedLevelCount; i++) {
            int l = usedLevels[i];
            float cell = Math.scalb(1f, l), inverse = Math.scalb(1f, -l);
            // a triangle's box is no wider than its cell: one starting a cell before the reach can still reach in
            int x0 = floor((loX - cell) * inverse), x1 = floor(hiX * inverse);
            int y0 = floor((loY - cell) * inverse), y1 = floor(hiY * inverse);
            int z0 = floor((loZ - cell) * inverse), z1 = floor(hiZ * inverse);
            // counted in long: a cell index that saturated at the end of an int must not wrap round
            for (long cx = x0; cx <= x1; cx++) {
                for (long cy = y0; cy <= y1; cy++) {
                    for (long cz = z0; cz <= z1; cz++) {
                        int slot = hash((int) cx, (int) cy, (int) cz, l) & tableMask;
                        for (int t = head[slot]; t >= 0; t = next[t]) {
                            if (--budget < 0) {
                                return near;
                            }
                            visited++;
                            if (level[t] != l || cellX[t] != cx || cellY[t] != cy || cellZ[t] != cz) {
                                continue; // another cell sharing the slot
                            }
                            if (box[6 * t] > hiX
                                    || box[6 * t + 3] < loX
                                    || box[6 * t + 1] > hiY
                                    || box[6 * t + 4] < loY
                                    || box[6 * t + 2] > hiZ
                                    || box[6 * t + 5] < loZ) {
                                continue;
                            }
                            int a = triangles[3 * t], b = triangles[3 * t + 1], c = triangles[3 * t + 2];
                            if (neighbourOf[a] == pointIndex
                                    || neighbourOf[b] == pointIndex
                                    || neighbourOf[c] == pointIndex) {
                                continue; // UE's DisabledCollisionElements: within five rings
                            }
                            if (gia != null && gia.excludes(pointIndex, a, b, c, t)) {
                                continue;
                            }
                            closestOnTriangle(x, a, b, c, px, py, pz, bary, closest);
                            float dx = px - closest[0], dy = py - closest[1], dz = pz - closest[2];
                            float distanceSquared = dx * dx + dy * dy + dz * dz;
                            if (distanceSquared > reach * reach) {
                                continue;
                            }
                            near = keepNearest(near, t, (float) Math.sqrt(distanceSquared));
                        }
                    }
                }
            }
        }
        return near;
    }

    /**
     * The hashed triangles whose boxes meet the box {@code lo .. hi}, each once, into {@code out} — UE's {@code
     * FindAllIntersections} on the hash the springs search, which its edge search shares ({@code
     * PBDTriangleMeshCollisions.cpp:1438}). At most {@code out.length} cells and entries looked at between them: a long
     * edge in small cells is many empty cells, and a cloth crumpled into a ball is every triangle in a few.
     *
     * @return how many were put in {@code out}
     */
    int trianglesInBox(float loX, float loY, float loZ, float hiX, float hiY, float hiZ, int[] out) {
        int found = 0;
        int budget = out.length;
        for (int i = 0; i < usedLevelCount; i++) {
            int l = usedLevels[i];
            float cell = Math.scalb(1f, l), inverse = Math.scalb(1f, -l);
            // a triangle's box is no wider than its cell: one starting a cell before the box can still reach in
            int x0 = floor((loX - cell) * inverse), x1 = floor(hiX * inverse);
            int y0 = floor((loY - cell) * inverse), y1 = floor(hiY * inverse);
            int z0 = floor((loZ - cell) * inverse), z1 = floor(hiZ * inverse);
            for (long cx = x0; cx <= x1; cx++) {
                for (long cy = y0; cy <= y1; cy++) {
                    for (long cz = z0; cz <= z1; cz++) {
                        if (--budget < 0) {
                            return found;
                        }
                        int slot = hash((int) cx, (int) cy, (int) cz, l) & tableMask;
                        for (int t = head[slot]; t >= 0; t = next[t]) {
                            if (--budget < 0) {
                                return found;
                            }
                            if (level[t] != l || cellX[t] != cx || cellY[t] != cy || cellZ[t] != cz) {
                                continue;
                            }
                            if (box[6 * t] > hiX
                                    || box[6 * t + 3] < loX
                                    || box[6 * t + 1] > hiY
                                    || box[6 * t + 4] < loY
                                    || box[6 * t + 2] > hiZ
                                    || box[6 * t + 5] < loZ) {
                                continue;
                            }
                            out[found++] = t;
                        }
                    }
                }
            }
        }
        return found;
    }

    /** UE's {@code LodForCellSize}: the least power of two at least {@code size} wide, as its exponent. */
    private static int ceilLog2(float size) {
        if (!(size >= Float.MIN_NORMAL)) {
            return -LEVEL_LIMIT - 1;
        }
        int exponent = Math.getExponent(size);
        return size > Math.scalb(1f, exponent) ? exponent + 1 : exponent;
    }

    /**
     * The point's few nearest so far, by distance — UE keeps all within reach and then the three smallest ({@code
     * :248-259}); the same three.
     */
    private int keepNearest(int count, int triangle, float phi) {
        int at = count;
        if (count == CONTACTS_PER_POINT) {
            if (phi >= nearPhi[count - 1]) {
                return count;
            }
            at = count - 1;
        } else {
            count++;
        }
        while (at > 0 && nearPhi[at - 1] > phi) {
            nearTriangle[at] = nearTriangle[at - 1];
            nearPhi[at] = nearPhi[at - 1];
            System.arraycopy(nearBary, 3 * (at - 1), nearBary, 3 * at, 3);
            System.arraycopy(nearClosest, 3 * (at - 1), nearClosest, 3 * at, 3);
            at--;
        }
        nearTriangle[at] = triangle;
        nearPhi[at] = phi;
        System.arraycopy(bary, 0, nearBary, 3 * at, 3);
        System.arraycopy(closest, 0, nearClosest, 3 * at, 3);
        return count;
    }

    /**
     * UE's {@code ApplyDynamicConstraints} ({@code PBDCollisionSpringConstraintsBase.cpp:503-576}): each contact's point
     * closer to its triangle than twice the thickness, along the triangle's normal turned to the point's side, pushed
     * apart by half (the stiffness) of what is missing, shared by inverse mass and barycentric weight; the friction
     * takes off their relative sliding this substep up to the push times the coefficient — except on a contact the
     * intersection colours turned round, which UE gives none ({@code GetConstraintFrictionCoefficient},
     * {@code PBDCollisionSpringConstraintsBase.h:161-171}, read at {@code .cpp:555}).
     */
    void applyContacts(float[] p, float[] x, float[] invM, float thickness, float friction) {
        float height = 2 * thickness;
        float[] normal = closest;
        for (int i = 0; i < contacts; i++) {
            int i1 = contactPoint[i], i2 = contactA[i], i3 = contactB[i], i4 = contactC[i];
            float b0 = contactBary[3 * i], b1 = contactBary[3 * i + 1], b2 = contactBary[3 * i + 2];
            float triangleInvM = invM[i2] * b0 + invM[i3] * b1 + invM[i4] * b2;
            float combined = invM[i1] + triangleInvM;
            if (combined <= 1.0e-7f) {
                continue;
            }
            triangleNormal(p, i2, i3, i4, normal);
            float nx = normal[0], ny = normal[1], nz = normal[2];
            if (contactFlip[i]) {
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
            int k1 = 3 * i1, k2 = 3 * i2, k3 = 3 * i3, k4 = 3 * i4;
            float qx = b0 * p[k2] + b1 * p[k3] + b2 * p[k4];
            float qy = b0 * p[k2 + 1] + b1 * p[k3 + 1] + b2 * p[k4 + 1];
            float qz = b0 * p[k2 + 2] + b1 * p[k3 + 2] + b2 * p[k4 + 2];
            float along = (p[k1] - qx) * nx + (p[k1 + 1] - qy) * ny + (p[k1 + 2] - qz) * nz;
            if (along > height) {
                continue;
            }
            float missing = height - along;
            float push = STIFFNESS * missing / combined;
            float dx = push * nx, dy = push * ny, dz = push * nz;
            float contactFriction = contactTurned[i] ? 0 : friction;
            if (contactFriction > 0) {
                float xqx = b0 * x[k2] + b1 * x[k3] + b2 * x[k4];
                float xqy = b0 * x[k2 + 1] + b1 * x[k3 + 1] + b2 * x[k4 + 1];
                float xqz = b0 * x[k2 + 2] + b1 * x[k3 + 2] + b2 * x[k4 + 2];
                float spread = invM[i1] - triangleInvM;
                float rx = (p[k1] - x[k1]) - (qx - xqx) + spread * dx;
                float ry = (p[k1 + 1] - x[k1 + 1]) - (qy - xqy) + spread * dy;
                float rz = (p[k1 + 2] - x[k1 + 2]) - (qz - xqz) + spread * dz;
                float normalPart = rx * nx + ry * ny + rz * nz;
                float tx = rx - normalPart * nx, ty = ry - normalPart * ny, tz = rz - normalPart * nz;
                float tangent = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
                // UE_SMALL_NUMBER in cm: 1e-10 blocks
                float ratio = tangent < 1.0e-10f ? 0 : Math.min(missing * contactFriction, tangent) / tangent;
                dx -= ratio * tx / combined;
                dy -= ratio * ty / combined;
                dz -= ratio * tz / combined;
            }
            p[k1] += invM[i1] * dx;
            p[k1 + 1] += invM[i1] * dy;
            p[k1 + 2] += invM[i1] * dz;
            p[k2] -= invM[i2] * b0 * dx;
            p[k2 + 1] -= invM[i2] * b0 * dy;
            p[k2 + 2] -= invM[i2] * b0 * dz;
            p[k3] -= invM[i3] * b1 * dx;
            p[k3 + 1] -= invM[i3] * b1 * dy;
            p[k3 + 2] -= invM[i3] * b1 * dz;
            p[k4] -= invM[i4] * b2 * dx;
            p[k4 + 1] -= invM[i4] * b2 * dy;
            p[k4 + 2] -= invM[i4] * b2 * dz;
        }
    }

    /**
     * Chaos's {@code TTriangle::GetNormal}: {@code (B - A) × (C - A)} made unit, the zero vector below {@code
     * UE_SMALL_NUMBER} on its squared length (cm⁴, here blocks⁴).
     */
    static float[] triangleNormal(float[] q, int a, int b, int c, float[] out) {
        int ka = 3 * a, kb = 3 * b, kc = 3 * c;
        float ux = q[kb] - q[ka], uy = q[kb + 1] - q[ka + 1], uz = q[kb + 2] - q[ka + 2];
        float vx = q[kc] - q[ka], vy = q[kc + 1] - q[ka + 1], vz = q[kc + 2] - q[ka + 2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float squared = nx * nx + ny * ny + nz * nz;
        if (squared < 1.0e-16f) {
            out[0] = out[1] = out[2] = 0;
        } else {
            float length = (float) Math.sqrt(squared);
            out[0] = nx / length;
            out[1] = ny / length;
            out[2] = nz / length;
        }
        return out;
    }

    /**
     * Chaos's {@code FindClosestPointAndBaryOnTriangle} ({@code Plane.h:218-386}), which copes with a degenerate triangle:
     * the nearest point of triangle {@code a b c} in {@code q} to {@code (px, py, pz)} into {@code at}, and its
     * barycentric weights into {@code weights}. Its small numbers are on squared lengths (cm², 1e-12 blocks²) and on
     * their products (cm⁴, 1e-16 blocks⁴); the 1e-4 has no unit.
     */
    static void closestOnTriangle(
            float[] q, int a, int b, int c, float px, float py, float pz, float[] weights, float[] at) {
        int ka = 3 * a, kb = 3 * b, kc = 3 * c;
        float p0x = q[ka], p0y = q[ka + 1], p0z = q[ka + 2];
        float p1x = q[kb], p1y = q[kb + 1], p1z = q[kb + 2];
        float p2x = q[kc], p2y = q[kc + 1], p2z = q[kc + 2];
        float e10x = p1x - p0x, e10y = p1y - p0y, e10z = p1z - p0z;
        float e20x = p2x - p0x, e20y = p2y - p0y, e20z = p2z - p0z;
        float e21x = p2x - p1x, e21y = p2y - p1y, e21z = p2z - p1z;
        float wx = px - p0x, wy = py - p0y, wz = pz - p0z;
        float size10 = e10x * e10x + e10y * e10y + e10z * e10z;
        float size20 = e20x * e20x + e20y * e20y + e20z * e20z;
        float size21 = e21x * e21x + e21y * e21y + e21z * e21z;
        float proj1 = wx * e10x + wy * e10y + wz * e10z;
        float proj2 = wx * e20x + wy * e20y + wz * e20z;
        final float small = 1.0e-12f;
        if (size10 < small) {
            if (size20 < small) {
                weights[0] = 1;
                weights[1] = weights[2] = 0;
            } else {
                onP02(proj2, size20, weights);
            }
        } else if (size20 < small) {
            onP01(proj1, size10, weights);
        } else {
            float sides = e10x * e20x + e10y * e20y + e10z * e20z;
            float denominator = size10 * size20 - sides * sides;
            if (denominator < 1.0e-16f) {
                if (size21 > size20) {
                    onP12(q, kb, kc, px, py, pz, size21, weights);
                } else if (size20 > size10) {
                    onP02(proj2, size20, weights);
                } else {
                    onP01(proj1, size10, weights);
                }
            } else {
                float yNum = size20 * proj1 - sides * proj2;
                float zNum = size10 * proj2 - sides * proj1;
                float epsilon = 1.0e-4f * denominator;
                if (yNum + zNum > denominator * (1 + 1.0e-4f)) {
                    if (yNum < -epsilon && proj2 < size20) {
                        onP02(proj2, size20, weights);
                    } else if (yNum >= -epsilon && zNum < -epsilon && proj1 < size10) {
                        onP01(proj1, size10, weights);
                    } else {
                        onP12(q, kb, kc, px, py, pz, size21, weights);
                    }
                } else if (yNum < -epsilon) {
                    if (zNum < -epsilon && proj1 > 0) {
                        onP01(proj1, size10, weights);
                    } else {
                        onP02(proj2, size20, weights);
                    }
                } else if (zNum < -epsilon) {
                    onP01(proj1, size10, weights);
                } else {
                    weights[1] = yNum / denominator;
                    weights[2] = zNum / denominator;
                    weights[0] = 1 - weights[1] - weights[2];
                }
            }
        }
        at[0] = weights[0] * p0x + weights[1] * p1x + weights[2] * p2x;
        at[1] = weights[0] * p0y + weights[1] * p1y + weights[2] * p2y;
        at[2] = weights[0] * p0z + weights[1] * p1z + weights[2] * p2z;
    }

    private static void onP01(float proj1, float size10, float[] weights) {
        weights[2] = 0;
        weights[1] = Math.clamp(proj1 / size10, 0f, 1f);
        weights[0] = 1 - weights[1];
    }

    private static void onP02(float proj2, float size20, float[] weights) {
        weights[1] = 0;
        weights[2] = Math.clamp(proj2 / size20, 0f, 1f);
        weights[0] = 1 - weights[2];
    }

    private static void onP12(float[] q, int kb, int kc, float px, float py, float pz, float size21, float[] weights) {
        float dx = q[kc] - q[kb], dy = q[kc + 1] - q[kb + 1], dz = q[kc + 2] - q[kb + 2];
        float projected = dx * (px - q[kb]) + dy * (py - q[kb + 1]) + dz * (pz - q[kb + 2]);
        weights[0] = 0;
        weights[2] = Math.clamp(projected / size21, 0f, 1f);
        weights[1] = 1 - weights[2];
    }

    // =====================================================================================================
    // Spheres
    // =====================================================================================================

    /**
     * UE's {@code FPBDSelfCollisionSphereConstraintsBase::Init} ({@code PBDSelfCollisionSphereConstraints.cpp:50-107}):
     * the sphere points hashed on {@code x} in cells one diameter wide, and every pair within a cell of each other that
     * has something free — whether they are close is asked each iteration, as UE asks it. None while the animation has
     * the whole cloth within a diameter (collapsed: a hidden part), and no more than {@link #maxPairs}.
     *
     * @param animation where the animation has every particle this substep
     */
    void findPairs(float[] x, float[] invM, float[] animation, float radius, float stiffness) {
        pairs = 0;
        visited = 0;
        float diameter = 2 * radius;
        if (!hasSpheres() || !(diameter > 0) || stiffness <= 0 || animationWithin(animation, diameter)) {
            return;
        }
        float inverse = 1 / diameter;
        Arrays.fill(sphereHead, -1);
        for (int s = 0; s < spheres.length; s++) {
            int k = 3 * spheres[s];
            int cx = floor(x[k] * inverse), cy = floor(x[k + 1] * inverse), cz = floor(x[k + 2] * inverse);
            sphereCellX[s] = cx;
            sphereCellY[s] = cy;
            sphereCellZ[s] = cz;
            int slot = hash(cx, cy, cz) & sphereMask;
            sphereNext[s] = sphereHead[slot];
            sphereHead[slot] = s;
        }
        for (int s = 0; s < spheres.length; s++) {
            int i1 = spheres[s];
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int cx = sphereCellX[s] + dx, cy = sphereCellY[s] + dy, cz = sphereCellZ[s] + dz;
                        for (int o = sphereHead[hash(cx, cy, cz) & sphereMask]; o >= 0; o = sphereNext[o]) {
                            visited++;
                            // each pair once; and only the slot's own cell
                            if (o <= s || sphereCellX[o] != cx || sphereCellY[o] != cy || sphereCellZ[o] != cz) {
                                continue;
                            }
                            int i2 = spheres[o];
                            if (invM[i1] + invM[i2] < 1.0e-7f) {
                                continue;
                            }
                            if (pairs == pairA.length) {
                                if (pairs == maxPairs) {
                                    return; // crushed together: the first this many pairs are pushed apart
                                }
                                pairA = Arrays.copyOf(pairA, Math.min(2 * pairs, maxPairs));
                                pairB = Arrays.copyOf(pairB, pairA.length);
                            }
                            pairA[pairs] = i1;
                            pairB[pairs] = i2;
                            pairs++;
                        }
                    }
                }
            }
        }
    }

    /**
     * UE's {@code FPBDSelfCollisionSphereConstraintsBase::Apply} ({@code :112-142}): two points nearer than a diameter
     * pushed apart along the line between them by the stiffness times what is missing, shared by inverse mass. Two on
     * the same spot are left — UE divides by their distance there.
     */
    void applyPairs(float[] p, float[] invM, float radius, float stiffness) {
        float diameter = 2 * radius;
        float diameterSquared = diameter * diameter;
        for (int i = 0; i < pairs; i++) {
            int k1 = 3 * pairA[i], k2 = 3 * pairB[i];
            float w1 = invM[pairA[i]], w2 = invM[pairB[i]];
            float dx = p[k1] - p[k2], dy = p[k1 + 1] - p[k2 + 1], dz = p[k1 + 2] - p[k2 + 2];
            float squared = dx * dx + dy * dy + dz * dz;
            if (squared >= diameterSquared || !(squared > 0)) {
                continue;
            }
            float distance = (float) Math.sqrt(squared);
            float f = stiffness * (distance - diameter) / ((w1 + w2) * distance);
            p[k1] -= w1 * f * dx;
            p[k1 + 1] -= w1 * f * dy;
            p[k1 + 2] -= w1 * f * dz;
            p[k2] += w2 * f * dx;
            p[k2 + 1] += w2 * f * dy;
            p[k2 + 2] += w2 * f * dz;
        }
    }

    // =====================================================================================================

    private static int floor(float value) {
        return (int) Math.floor(value);
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return h ^ (h >>> 16);
    }

    /** UE's {@code FHashIndex::GetTypeHash}, the level its fourth term. */
    private static int hash(int x, int y, int z, int level) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791 ^ level * 67867979;
        return h ^ (h >>> 16);
    }
}
