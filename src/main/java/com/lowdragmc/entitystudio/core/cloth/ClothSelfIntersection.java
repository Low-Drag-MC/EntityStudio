package com.lowdragmc.entitystudio.core.cloth;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.Arrays;

/**
 * Repair of a cloth that has already passed through itself: UE's {@code bUseSelfIntersections} on the legacy path,
 * the part of {@code FPBDTriangleMeshCollisions::Init} that runs when it is on, and {@code FPBDTriangleMeshIntersections}.
 * Once a substep, on the substep's start {@code x}, before the self collision springs are found:
 * <ol>
 *   <li>every edge of the cloth that goes through one of its triangles is found ({@code FindEdgeFaceIntersections});
 *   <li>the crossings are walked into contours, each a pair — the line the crossing draws on the one layer and on the
 *       other ({@code GIA::ContourBuilding});
 *   <li>a contour closed on itself splits its layer in two; the smaller side is given a colour, the two layers of a pair
 *       opposite ones ({@code GIA::FloodFill}). A spring between a point and a triangle of opposite colours is turned
 *       round, so instead of holding the point on the wrong side it pulls it back through. A contour that ends at the
 *       cloth's edge marks its smaller side as past the edge, which no spring touches, and a pinch (a contour through a
 *       shared point) marks its side as a loop, which does not collide with itself;
 *   <li>a contour that is not a simple closed one is shrunk instead: every point of its crossings moved by up to
 *       {@link #MAX_DELTA} along the contour's length gradient ({@code ContourMinimization}, then
 *       {@code FPBDTriangleMeshIntersections::Apply} on the prediction, before the tethers).
 * </ol>
 *
 * <p>Everything is sized when the cloth is built. UE preallocates three crossings an edge and grows past them; here
 * the crossings share one pool of three an edge, filled in the edges' order, and once it is full the edges after it go
 * unsearched — the same last edges every substep for as long as the cloth stays that tangled. Kept in that order, not
 * started at another edge each substep, so that the contours found are the same ones from one substep to the next:
 * their colours hold, they go on being repaired, and the pool frees up from the first edges on. Each edge's search
 * looks at no more than {@link ClothSelfCollision#VISITS_PER_POINT} cells and entries, as a point's does. The flood
 * fills share a budget of {@link #FLOOD_STEPS_PER_PARTICLE} steps a particle a substep; a contour that would need more
 * is left open, which shrinks it rather than colouring it. UE has none of these three caps: they bound a cloth crumpled
 * through itself everywhere, which nothing real does but a bad frame can.
 *
 * <p>UE walks the crossings in the order its parallel search happened to find them; here in the order of their edges,
 * so a substep is the same every time.
 *
 * <p>A fold through itself within five edges of the face it crosses is found and coloured like any other, but the
 * springs its colours would turn round are ones UE never makes between neighbours, so they do not repair it, and what
 * does depends on how its contour closed. Closed simply, nothing: a simple closed contour is left to the colours and
 * not shrunk ({@code PBDTriangleMeshCollisions.cpp:1232}). Open or closed by loops, the shrinking alone. Closed on the
 * cloth's edge, the shrinking — and its smaller side is marked past the edge, so those points lose every self collision
 * spring, not only the ones against the fold, for as long as it lasts ({@code PBDCollisionSpringConstraintsBase.cpp:
 * 199-206}). All as in UE. A cape hanging down a walking body does not fold like that (the cost test's: no crossing in
 * a thousand frames); there the analysis costs its edge search alone, one and a half to two times what the springs
 * cost.
 *
 * @implNote UE 5.8 {@code PBDTriangleMeshCollisions.cpp:25-1269,1380-1466}; wired at
 *     {@code ChaosClothConstraints.cpp:1850-1922} (its {@code NumContourMinimizationPostSteps} is 0 on the legacy
 *     config, {@code PBDTriangleMeshCollisions.h:206-210}, so the post-step pass never runs and is not here).
 */
final class ClothSelfIntersection {

    /** UE's {@code PreallocatedIntersectionsPerEdge}; here the cap, on one pool all the edges share */
    static final int INTERSECTIONS_PER_EDGE = 3;
    /** UE's {@code p.Chaos.TriangleIntersections.MaxDelta}, 0.01 cm: the most a crossing moves a point a substep */
    static final float MAX_DELTA = 1.0e-4f;
    /** Ours: the flood fills' shared budget, steps a particle a substep */
    static final int FLOOD_STEPS_PER_PARTICLE = 16;

    // UE's FIntersectionContourPair::EClosedStatus
    static final int OPEN = 0;
    static final int SIMPLE_CLOSED = 1;
    static final int LOOP_CLOSED = 2;
    static final int BOUNDARY_CLOSED = 3;

    /** UE's {@code FGIAColor::LoopContourIndex} and {@code BoundaryContourIndex}: the same bit, told apart by colour */
    static final int LOOP_CONTOUR = 0;

    // UE's EFloodFillRegion
    private static final byte UNTOUCHED = 0, LOOP = 1, REGION_0 = 2, REGION_1 = 3;

    /**
     * UE's {@code UE_SMALL_NUMBER} on a squared length (cm², 1e-12 blocks²) and on a cross product's length (cm²) or a
     * length (cm, 1e-10 blocks): where {@code LineIntersection} calls a segment a point and a ray parallel
     */
    private static final float SMALL_AREA = 1.0e-12f, SMALL_LENGTH = 1.0e-10f;
    /** {@code UE_SMALL_NUMBER} where it has no unit: a normalised vector's squared length, a gradient's length */
    private static final float SMALL = 1.0e-8f;
    /**
     * Ours: an edge within this many radians of a triangle's plane is parallel to it. UE's test is only the absolute one
     * above, and an edge lying in the plane of a tilted flat patch (a fold, a sheet at an angle) misses it by float
     * noise; what is left is noise over noise, which lands inside often enough to make crossings that are not there.
     * Float rounding of the normal is about 1e-7 of its length, so this is a hundred times clear of it.
     */
    private static final float PARALLEL = 1.0e-5f;

    /**
     * The dynamic triangles' edges and adjacency, as UE's {@code FTriangleMesh} builds them for its dynamic submesh:
     * made with the cloth, shared by every simulation of it.
     *
     * @param edges          two particles an edge, the smaller first ({@code GetOrdered})
     * @param edgeFaces      the first two triangles on each edge, -1 for none (a third is UE's non-manifold skip)
     * @param faceEdges      each triangle's three edges, edge {@code j} from its point {@code j} to {@code j + 1}
     * @param pointFaceStart each particle's triangles are {@code pointFaces[pointFaceStart[i] .. pointFaceStart[i + 1])}
     * @implNote {@code FTriangleMesh::GetSegmentMesh}, {@code GetPointToTriangleMap} ({@code TriangleMesh.cpp:316-330,
     *     836-909}).
     */
    record Topology(int[] edges, int[] edgeFaces, int[] faceEdges, int[] pointFaceStart, int[] pointFaces) {

        static Topology of(int[] triangles, int n) {
            int faces = triangles.length / 3;
            Long2IntOpenHashMap index = new Long2IntOpenHashMap(3 * faces);
            index.defaultReturnValue(-1);
            IntArrayList edges = new IntArrayList(), edgeFaces = new IntArrayList();
            int[] faceEdges = new int[3 * faces];
            for (int f = 0; f < faces; f++) {
                for (int j = 0; j < 3; j++) {
                    int a = triangles[3 * f + j], b = triangles[3 * f + (j + 1) % 3];
                    int lo = Math.min(a, b), hi = Math.max(a, b);
                    long key = ((long) lo << 32) | hi;
                    int e = index.get(key);
                    if (e < 0) {
                        e = edges.size() / 2;
                        edges.add(lo);
                        edges.add(hi);
                        edgeFaces.add(-1);
                        edgeFaces.add(-1);
                        index.put(key, e);
                    }
                    faceEdges[3 * f + j] = e;
                    if (edgeFaces.getInt(2 * e) < 0) {
                        edgeFaces.set(2 * e, f);
                    } else if (edgeFaces.getInt(2 * e + 1) < 0) {
                        edgeFaces.set(2 * e + 1, f);
                    }
                }
            }
            int[] start = new int[n + 1];
            for (int corner : triangles) {
                start[corner + 1]++;
            }
            for (int i = 0; i < n; i++) {
                start[i + 1] += start[i];
            }
            int[] fill = Arrays.copyOf(start, n);
            int[] pointFaces = new int[triangles.length];
            for (int f = 0; f < faces; f++) {
                for (int j = 0; j < 3; j++) {
                    pointFaces[fill[triangles[3 * f + j]]++] = f;
                }
            }
            return new Topology(edges.toIntArray(), edgeFaces.toIntArray(), faceEdges, start, pointFaces);
        }

        int edgeCount() {
            return edges.length / 2;
        }
    }

    private final int n;
    private final int[] triangles;
    private final int faceCount, edgeCount;
    private final int[] edges, edgeFaces, faceEdges, pointFaceStart, pointFaces;

    // ---- UE's FGIAColor, as two bit sets: which contours, and on which side of each ----
    private final int[] vertexContours, vertexColours, faceContours, faceColours;

    // ---- the crossings: UE's FEdgeFaceIntersection, in edge order ----
    private final int capacity;
    private final int[] hitEdge, hitFace;
    private final float[] hitNormal;
    private final boolean[] hitUsed;
    private int hitCount;
    /** Edge e's crossings are {@code [edgeHitStart[e], edgeHitStart[e + 1])}: UE's map keyed by (edge, face) */
    private final int[] edgeHitStart;
    /** One edge's candidate triangles from the hash */
    private final int[] candidates = new int[ClothSelfCollision.VISITS_PER_POINT];

    // ---- the contour pairs: UE's FIntersectionContourPair ----
    private final byte[] pairStatus;
    private final int[] pairLoops, pairBoundary0, pairBoundary1;
    private final int[] pairSectionStart, pairSectionEnd, pairConsumedStart, pairConsumedEnd;
    private int pairCount;
    // their sections, both colours' in one pool: UE's FIntersectionContourTriangleSection and which contour it is in
    private final int[] sectionTriangle;
    private final byte[] sectionLoop, sectionCross0, sectionCross1, sectionOwner;
    private final boolean[] sectionRemoved;
    private int sectionCount;
    // the crossings each pair consumed, in the order its walk did: UE's ContourPair.Intersections
    private final int[] consumed;
    private final boolean[] consumedFlip;
    private int consumedCount;

    // ---- one flood fill's scratch ----
    private final int[] segments;
    private int segmentCount;
    /**
     * Which flood fill last saw triangle t, and then its first segment (a place in {@link #segments}) and its simplified
     * section
     */
    private final int[] faceStamp, faceHead, faceSimplified;
    /** The next segment on the same triangle, by place in {@link #segments} */
    private final int[] segmentNext;

    private int stamp;
    private final int[] uniqueFaces;
    private int uniqueCount;
    private final int[] simplifiedFace;
    private final byte[] simplifiedLoop, simplifiedCross0, simplifiedCross1;
    private int simplifiedCount;
    private final int[] thinFaces, seeds;
    private int thinCount, seedCount;
    private int loopVertex0, loopVertex1;
    private final byte[] region;
    private final int[] touched, queue0, queue1;
    private int touchedCount, queue0Count, queue1Count;
    private final int[] regionSize = new int[2];
    private int floodBudget;

    // ---- the contour minimisation: UE's FContourMinimizationIntersection ----
    private final int[] minimizationEdge, minimizationFace;
    private final float[] minimizationGradient;
    private int minimizationCount;

    private final float[] normalScratch = new float[3];

    ClothSelfIntersection(Topology topology, int[] triangles, int n) {
        this.n = n;
        this.triangles = triangles;
        faceCount = triangles.length / 3;
        edges = topology.edges();
        edgeFaces = topology.edgeFaces();
        faceEdges = topology.faceEdges();
        pointFaceStart = topology.pointFaceStart();
        pointFaces = topology.pointFaces();
        edgeCount = topology.edgeCount();

        vertexContours = new int[n];
        vertexColours = new int[n];
        faceContours = new int[faceCount];
        faceColours = new int[faceCount];

        capacity = Math.max(16, INTERSECTIONS_PER_EDGE * edgeCount);
        hitEdge = new int[capacity];
        hitFace = new int[capacity];
        hitNormal = new float[3 * capacity];
        hitUsed = new boolean[capacity];
        edgeHitStart = new int[edgeCount + 1];

        // The bounds, so that nothing grows. A pair consumes its first crossing and each crossing its walk steps to,
        // every crossing once in all: pairs <= crossings <= capacity. Its sections are the two it starts with, one for
        // each crossing it steps to without ending there, and one to walk back from (once at most: the next end met is
        // its last), so at most its crossings + 2; over all pairs, crossings + 2 pairs <= 3 capacity.
        pairStatus = new byte[capacity];
        pairLoops = new int[capacity];
        pairBoundary0 = new int[capacity];
        pairBoundary1 = new int[capacity];
        pairSectionStart = new int[capacity];
        pairSectionEnd = new int[capacity];
        pairConsumedStart = new int[capacity];
        pairConsumedEnd = new int[capacity];
        int sections = 3 * capacity;
        sectionTriangle = new int[sections];
        sectionLoop = new byte[sections];
        sectionCross0 = new byte[sections];
        sectionCross1 = new byte[sections];
        sectionOwner = new byte[sections];
        sectionRemoved = new boolean[sections];
        consumed = new int[capacity];
        consumedFlip = new boolean[capacity];

        // One flood fill's segments are one pair's sections: its crossings + 2 at most. Their distinct triangles are no
        // more than those and no more than the cloth's; each gives one simplified section or one thin triangle, and the
        // seeds are simplified sections (those a thin part was pinched off at, or failing any, the one picked).
        int segmentBound = capacity + 2;
        int faceBound = Math.min(faceCount, segmentBound);
        segments = new int[segmentBound];
        segmentNext = new int[segmentBound];
        faceStamp = new int[faceCount];
        faceHead = new int[faceCount];
        faceSimplified = new int[faceCount];
        uniqueFaces = new int[faceBound];
        simplifiedFace = new int[faceBound];
        simplifiedLoop = new byte[faceBound];
        simplifiedCross0 = new byte[faceBound];
        simplifiedCross1 = new byte[faceBound];
        thinFaces = new int[faceBound];
        seeds = new int[faceBound];
        region = new byte[n];
        touched = new int[n];
        queue0 = new int[n + 2];
        queue1 = new int[n + 2];

        minimizationEdge = new int[capacity];
        minimizationFace = new int[capacity];
        minimizationGradient = new float[3 * capacity];
    }

    // =====================================================================================================
    // The analysis
    // =====================================================================================================

    /**
     * UE's {@code FPBDTriangleMeshCollisions::Init} with global intersection analysis and contour minimisation on, both
     * its defaults: the colours cleared, the crossings found on {@code x}, walked, flooded, and the open contours'
     * gradients made. {@code hash} holds {@code x}'s triangles this substep.
     *
     * @implNote {@code PBDTriangleMeshCollisions.cpp:1417-1465}.
     */
    void analyse(float[] x, float[] invM, ClothSelfCollision hash) {
        Arrays.fill(vertexContours, 0);
        Arrays.fill(vertexColours, 0);
        Arrays.fill(faceContours, 0);
        Arrays.fill(faceColours, 0);
        hitCount = 0;
        pairCount = 0;
        sectionCount = 0;
        consumedCount = 0;
        minimizationCount = 0;
        findIntersections(x, invM, hash);
        if (hitCount == 0) {
            return;
        }
        buildContours();
        floodBudget = FLOOD_STEPS_PER_PARTICLE * n;
        floodFillContours();
        buildMinimization(x);
    }

    // ---- the crossings ----

    /**
     * Every edge with a free end against the triangles the hash has near it that do not share a point with it: those it
     * goes through, each with the triangle's normal. An edge shorter than {@code LineIntersection}'s point is skipped
     * before the search: it crosses nothing there (and an edge of a cloth crushed to a point is all there is).
     *
     * @implNote {@code FindEdgeFaceIntersections} ({@code PBDTriangleMeshCollisions.cpp:25-111}) with
     *     {@code FTriangleMesh::EdgeIntersectionQuery} ({@code TriangleMesh.cpp:2048-2087}).
     */
    private void findIntersections(float[] x, float[] invM, ClothSelfCollision hash) {
        for (int e = 0; e < edgeCount; e++) {
            edgeHitStart[e] = hitCount;
            int v0 = edges[2 * e], v1 = edges[2 * e + 1];
            if (hitCount == capacity || (invM[v0] == 0 && invM[v1] == 0)) {
                continue;
            }
            int k0 = 3 * v0, k1 = 3 * v1;
            float sx = x[k0], sy = x[k0 + 1], sz = x[k0 + 2];
            float dx = x[k1] - sx, dy = x[k1 + 1] - sy, dz = x[k1 + 2] - sz;
            float lengthSquared = dx * dx + dy * dy + dz * dz;
            if (!(lengthSquared >= SMALL_AREA)) {
                continue;
            }
            float length = (float) Math.sqrt(lengthSquared);
            int found = hash.trianglesInBox(
                    Math.min(sx, x[k1]),
                    Math.min(sy, x[k1 + 1]),
                    Math.min(sz, x[k1 + 2]),
                    Math.max(sx, x[k1]),
                    Math.max(sy, x[k1 + 1]),
                    Math.max(sz, x[k1 + 2]),
                    candidates);
            for (int c = 0; c < found; c++) {
                int t = candidates[c];
                int a = triangles[3 * t], b = triangles[3 * t + 1], d = triangles[3 * t + 2];
                if (a == v0 || b == v0 || d == v0 || a == v1 || b == v1 || d == v1) {
                    continue;
                }
                if (!segmentHits(x, sx, sy, sz, dx / length, dy / length, dz / length, length, a, b, d)) {
                    continue;
                }
                if (hitCount == capacity) {
                    break;
                }
                hitEdge[hitCount] = e;
                hitFace[hitCount] = t;
                ClothSelfCollision.triangleNormal(x, a, b, d, normalScratch);
                System.arraycopy(normalScratch, 0, hitNormal, 3 * hitCount, 3);
                hitUsed[hitCount] = false;
                hitCount++;
            }
        }
        edgeHitStart[edgeCount] = hitCount;
    }

    /**
     * Chaos's {@code RayTriangleIntersectionAndBary} with {@code LineIntersection}'s tolerances (parallel below
     * {@code UE_SMALL_NUMBER} on the unnormalised normal's dot, no slack on the weights), and ours for an edge in the
     * plane ({@link #PARALLEL}): whether the segment from {@code s} along unit {@code dir} for {@code length} goes
     * through triangle {@code a b c} of {@code q}.
     *
     * @implNote {@code Triangle.h:374-425,437-458}. Its {@code FVec3::CrossProduct} is in double, rounded back to float.
     */
    private static boolean segmentHits(
            float[] q, float sx, float sy, float sz, float rx, float ry, float rz, float length, int a, int b, int c) {
        int ka = 3 * a, kb = 3 * b, kc = 3 * c;
        float ax = q[ka], ay = q[ka + 1], az = q[ka + 2];
        float abx = q[kb] - ax, aby = q[kb + 1] - ay, abz = q[kb + 2] - az;
        float acx = q[kc] - ax, acy = q[kc + 1] - ay, acz = q[kc + 2] - az;
        float nx = aby * acz - abz * acy, ny = abz * acx - abx * acz, nz = abx * acy - aby * acx;
        float denominator = -(rx * nx + ry * ny + rz * nz);
        if (Math.abs(denominator) < SMALL_AREA
                || Math.abs(denominator) < PARALLEL * (float) Math.sqrt(nx * nx + ny * ny + nz * nz)) {
            return false;
        }
        float inverse = 1 / denominator;
        float tx = sx - ax, ty = sy - ay, tz = sz - az;
        float time = (tx * nx + ty * ny + tz * nz) * inverse;
        if (time < 0 || time > length) {
            return false;
        }
        double negX = -rx, negY = -ry, negZ = -rz;
        float cx = (float) (negY * tz - negZ * ty);
        float cy = (float) (negZ * tx - negX * tz);
        float cz = (float) (negX * ty - negY * tx);
        float u = (acx * cx + acy * cy + acz * cz) * inverse;
        if (u < 0 || u > 1) {
            return false;
        }
        float v = -(abx * cx + aby * cy + abz * cz) * inverse;
        return v >= 0 && v + u <= 1;
    }

    /** The unconsumed crossing of {@code edge} through {@code face}, or -1: UE's map lookup. */
    private int unusedHit(int edge, int face) {
        for (int h = edgeHitStart[edge]; h < edgeHitStart[edge + 1]; h++) {
            if (hitFace[h] == face && !hitUsed[h]) {
                return h;
            }
        }
        return -1;
    }

    // ---- the contours ----

    private int addSection(int triangle, int owner) {
        int s = sectionCount++;
        sectionTriangle[s] = triangle;
        sectionLoop[s] = -1;
        sectionCross0[s] = -1;
        sectionCross1[s] = -1;
        sectionOwner[s] = (byte) owner;
        sectionRemoved[s] = false;
        return s;
    }

    private void consume(int hit, boolean flip) {
        hitUsed[hit] = true;
        consumed[consumedCount] = hit;
        consumedFlip[consumedCount] = flip;
        consumedCount++;
    }

    private int localEdge(int face, int edge) {
        for (int j = 0; j < 3; j++) {
            if (faceEdges[3 * face + j] == edge) {
                return j;
            }
        }
        throw new IllegalStateException("edge " + edge + " is not on triangle " + face);
    }

    private int boundary(int pair, int contour) {
        return contour == 0 ? pairBoundary0[pair] : pairBoundary1[pair];
    }

    private void addBoundary(int pair, int contour) {
        if (contour == 0) {
            pairBoundary0[pair]++;
        } else {
            pairBoundary1[pair]++;
        }
    }

    private int ends(int pair) {
        return pairLoops[pair] + pairBoundary0[pair] + pairBoundary1[pair];
    }

    /**
     * Walks the crossings into contour pairs, taking the first unconsumed one each time and following the line it draws:
     * through the next edge of the triangle whose edge it is, or of the triangle it goes through, until it comes back
     * (closed), reaches a point the two triangles share (a loop end) or the cloth's edge (a boundary end) — then from
     * the first crossing the other way. Which layer's side a crossing's gradient counts on is noted for the shrinking.
     *
     * <p>Where UE's {@code ensure}s find the two contours have crossed, the pair is given up, left open, as UE's
     * {@code break} leaves it.
     *
     * @implNote {@code GIA::ContourBuilding::BuildIntersectionContours} ({@code PBDTriangleMeshCollisions.cpp:247-605}),
     *     line by line; UE's map is {@link #edgeHitStart} with consumed flags, its iteration order the edges'.
     */
    private void buildContours() {
        int cursor = 0;
        while (true) {
            while (cursor < hitCount && hitUsed[cursor]) {
                cursor++;
            }
            if (cursor == hitCount) {
                return;
            }
            int first = cursor;
            int pair = pairCount++;
            pairStatus[pair] = OPEN;
            pairLoops[pair] = 0;
            pairBoundary0[pair] = 0;
            pairBoundary1[pair] = 0;
            pairSectionStart[pair] = sectionCount;
            pairConsumedStart[pair] = consumedCount;
            consume(first, false);
            walk(pair, first);
            pairSectionEnd[pair] = sectionCount;
            pairConsumedEnd[pair] = consumedCount;
        }
    }

    private void walk(int pair, int first) {
        int firstEdge = hitEdge[first];
        // the first crossing's triangle starts contour 0, its edge's triangle contour 1 (UE's arbitrary pick)
        int faceContour = 0, edgeContour = 1;
        boolean reverse = false;
        int current = first;
        int edgeFace = edgeFaces[2 * firstEdge];
        int faceSection = addSection(hitFace[first], 0);
        int firstFaceSection = faceSection;
        int edgeFaceSection = addSection(edgeFace, 1);
        sectionCross0[edgeFaceSection] = (byte) localEdge(edgeFace, firstEdge);
        while (true) {
            int face = hitFace[current];
            int crossing = reverse ? sectionCross1[edgeFaceSection] : sectionCross0[edgeFaceSection];
            // 1) the edge's triangle's point opposite the crossed edge is a point of the face: a loop end
            int opposite = (crossing + 2) % 3;
            int loopLocal = localPoint(face, triangles[3 * edgeFace + opposite]);
            if (loopLocal >= 0) {
                sectionLoop[faceSection] = (byte) loopLocal;
                sectionLoop[edgeFaceSection] = (byte) opposite;
                pairLoops[pair]++;
                if (ends(pair) == 2) {
                    if (pairLoops[pair] == 2) {
                        pairStatus[pair] = LOOP_CLOSED;
                    }
                    return;
                }
                edgeFace = edgeFaces[2 * firstEdge + 1];
                if (edgeFace < 0) {
                    addBoundary(pair, 1);
                    return;
                }
                reverse = true;
                current = first;
                faceContour = 0;
                edgeContour = 1;
                faceSection = firstFaceSection;
                edgeFaceSection = addSection(edgeFace, edgeContour);
                sectionCross1[edgeFaceSection] = (byte) localEdge(edgeFace, hitEdge[current]);
                continue;
            }
            if (!reverse) {
                // 2a) the edge's triangle's next edge crossing the same face is the first crossing: closed
                int local = firstAlongEdgeFace(first, crossing, edgeFace, face);
                if (local >= 0) {
                    sectionCross1[edgeFaceSection] = (byte) local;
                    if (faceContour != 0 || sectionTriangle[faceSection] != sectionTriangle[firstFaceSection]) {
                        return; // the two contours have crossed: given up, UE's ensure
                    }
                    if (faceSection != firstFaceSection) {
                        sectionCross0[firstFaceSection] = sectionCross0[faceSection];
                        sectionRemoved[faceSection] = true;
                    }
                    pairStatus[pair] = SIMPLE_CLOSED;
                    return;
                }
                // 3a) an edge of the face crossing the edge's triangle is the first crossing: closed
                local = firstAlongFace(first, face, edgeFace);
                if (local >= 0) {
                    sectionCross1[faceSection] = (byte) local;
                    if (edgeContour != 0 || sectionTriangle[edgeFaceSection] != sectionTriangle[firstFaceSection]) {
                        return;
                    }
                    sectionCross0[firstFaceSection] = sectionCross0[edgeFaceSection];
                    sectionRemoved[edgeFaceSection] = true;
                    pairStatus[pair] = SIMPLE_CLOSED;
                    return;
                }
            }
            // 2b) another edge of the edge's triangle crosses the same face
            int next = -1, local = -1;
            for (int offset = 1; offset < 3 && next < 0; offset++) {
                local = (offset + crossing) % 3;
                next = unusedHit(faceEdges[3 * edgeFace + local], face);
            }
            if (next >= 0) {
                if (reverse) {
                    sectionCross0[edgeFaceSection] = (byte) local;
                } else {
                    sectionCross1[edgeFaceSection] = (byte) local;
                }
                // the edge is on the contour that started with the first crossing's face: its gradient counts negative
                consume(next, edgeContour == 0);
                int e = hitEdge[next];
                int nextEdgeFace = edgeFaces[2 * e] == edgeFace ? edgeFaces[2 * e + 1] : edgeFaces[2 * e];
                if (nextEdgeFace < 0) {
                    addBoundary(pair, edgeContour);
                    if (ends(pair) == 2) {
                        if (boundary(pair, edgeContour) == 2) {
                            pairStatus[pair] = BOUNDARY_CLOSED;
                        }
                        return;
                    }
                    edgeFace = edgeFaces[2 * firstEdge + 1];
                    if (edgeFace < 0) {
                        addBoundary(pair, 1);
                        if (boundary(pair, edgeContour) == 2) {
                            pairStatus[pair] = BOUNDARY_CLOSED;
                        }
                        return;
                    }
                    reverse = true;
                    current = first;
                    faceContour = 0;
                    edgeContour = 1;
                    faceSection = firstFaceSection;
                    edgeFaceSection = addSection(edgeFace, edgeContour);
                    sectionCross1[edgeFaceSection] = (byte) localEdge(edgeFace, hitEdge[current]);
                    continue;
                }
                current = next;
                edgeFace = nextEdgeFace;
                edgeFaceSection = addSection(edgeFace, edgeContour);
                if (reverse) {
                    sectionCross1[edgeFaceSection] = (byte) localEdge(edgeFace, e);
                } else {
                    sectionCross0[edgeFaceSection] = (byte) localEdge(edgeFace, e);
                }
                continue;
            }
            // 3b) an edge of the face crosses the edge's triangle: the two swap roles
            next = -1;
            for (local = 0; local < 3; local++) {
                next = unusedHit(faceEdges[3 * face + local], edgeFace);
                if (next >= 0) {
                    break;
                }
            }
            if (next < 0) {
                return; // the next crossing was not found: left open
            }
            if (reverse) {
                sectionCross0[faceSection] = (byte) local;
            } else {
                sectionCross1[faceSection] = (byte) local;
            }
            consume(next, edgeContour == 1);
            int e = hitEdge[next];
            int nextEdgeFace = edgeFaces[2 * e] == face ? edgeFaces[2 * e + 1] : edgeFaces[2 * e];
            if (nextEdgeFace < 0) {
                addBoundary(pair, faceContour);
                if (ends(pair) == 2) {
                    if (boundary(pair, faceContour) == 2) {
                        pairStatus[pair] = BOUNDARY_CLOSED;
                    }
                    return;
                }
                edgeFace = edgeFaces[2 * firstEdge + 1];
                if (edgeFace < 0) {
                    addBoundary(pair, 1);
                    if (boundary(pair, faceContour) == 2) {
                        pairStatus[pair] = BOUNDARY_CLOSED;
                    }
                    return;
                }
                reverse = true;
                current = first;
                faceContour = 0;
                edgeContour = 1;
                faceSection = firstFaceSection;
                edgeFaceSection = addSection(edgeFace, edgeContour);
                sectionCross1[edgeFaceSection] = (byte) localEdge(edgeFace, hitEdge[current]);
                continue;
            }
            current = next;
            int swap = edgeContour;
            edgeContour = faceContour;
            faceContour = swap;
            faceSection = edgeFaceSection;
            edgeFace = nextEdgeFace;
            edgeFaceSection = addSection(edgeFace, edgeContour);
            if (reverse) {
                sectionCross1[edgeFaceSection] = (byte) localEdge(edgeFace, e);
            } else {
                sectionCross0[edgeFaceSection] = (byte) localEdge(edgeFace, e);
            }
        }
    }

    /** Where {@code point} is among triangle {@code face}'s three, or -1: UE's {@code FindLoopVertex}. */
    private int localPoint(int face, int point) {
        for (int j = 0; j < 3; j++) {
            if (triangles[3 * face + j] == point) {
                return j;
            }
        }
        return -1;
    }

    /** UE's {@code IsNextIntersectionEdgeFaceFirstIntersection}: the local edge, or -1. */
    private int firstAlongEdgeFace(int first, int crossing, int edgeFace, int face) {
        for (int offset = 1; offset < 3; offset++) {
            int local = (offset + crossing) % 3;
            if (hitEdge[first] == faceEdges[3 * edgeFace + local] && hitFace[first] == face) {
                return local;
            }
        }
        return -1;
    }

    /** UE's {@code IsNextIntersectionFaceFirstIntersection}: the local edge, or -1. */
    private int firstAlongFace(int first, int face, int edgeFace) {
        for (int local = 0; local < 3; local++) {
            if (hitEdge[first] == faceEdges[3 * face + local] && hitFace[first] == edgeFace) {
                return local;
            }
        }
        return -1;
    }

    // ---- the flood fills ----

    /**
     * Colours the closed contours: a simple pair's two contours each on their own, the first colour A and the second B,
     * under the next of the 31 contour numbers in turn; a loop pair's two together as a loop; a boundary pair's contour
     * that ends on the edge both ways as the boundary. A contour that turns out not to close is reopened.
     *
     * @implNote {@code GIA::FloodFill::FloodFillContours} ({@code PBDTriangleMeshCollisions.cpp:969-1071}).
     */
    private void floodFillContours() {
        int nextContour = 1;
        for (int pair = 0; pair < pairCount; pair++) {
            int status = pairStatus[pair];
            if (status == OPEN) {
                continue;
            }
            int contour;
            boolean colourB;
            segmentCount = 0;
            switch (status) {
                case SIMPLE_CLOSED -> {
                    contour = ((nextContour++ - 1) % 31) + 1;
                    colourB = false;
                    collectSegments(pair, 0);
                }
                case LOOP_CLOSED -> {
                    contour = LOOP_CONTOUR;
                    colourB = true;
                    collectSegments(pair, 0);
                    collectSegments(pair, 1);
                }
                default -> {
                    contour = LOOP_CONTOUR;
                    colourB = false;
                    collectSegments(pair, pairBoundary0[pair] == 2 ? 0 : 1);
                }
            }
            if (!floodFillContour(contour, colourB)) {
                pairStatus[pair] = OPEN;
                continue;
            }
            if (status == SIMPLE_CLOSED) {
                segmentCount = 0;
                collectSegments(pair, 1);
                if (!floodFillContour(contour, true)) {
                    pairStatus[pair] = OPEN;
                }
            }
        }
    }

    private void collectSegments(int pair, int owner) {
        for (int s = pairSectionStart[pair]; s < pairSectionEnd[pair]; s++) {
            if (sectionOwner[s] == owner && !sectionRemoved[s]) {
                segments[segmentCount++] = s;
            }
        }
    }

    /**
     * Simplifies the contour to one section a triangle, then floods from both sides of a seed until one side is done and
     * the other has passed it, and colours the smaller; with a loop contour its loop points too, and the triangles it
     * only grazes (crossed an even number of times through each edge: a thin feature) by triangle. False when it does
     * not close after all (the two sides meet, or come out the same size).
     *
     * @implNote {@code FloodFillContourColor} ({@code PBDTriangleMeshCollisions.cpp:815-966}).
     */
    private boolean floodFillContour(int contour, boolean colourB) {
        if (!simplify()) {
            return false;
        }
        if (simplifiedCount > 0) {
            if (seedCount == 0) {
                // no triangle where a thin part was pinched off: the first that is not at a loop point
                for (int s = 0; s < simplifiedCount; s++) {
                    if (simplifiedLoop[s] >= 0) {
                        continue;
                    }
                    int f = simplifiedFace[s];
                    int p0 = triangles[3 * f + simplifiedCross0[s]],
                            p1 = triangles[3 * f + (simplifiedCross0[s] + 1) % 3];
                    if (p0 == loopVertex0 || p0 == loopVertex1 || p1 == loopVertex0 || p1 == loopVertex1) {
                        continue;
                    }
                    seeds[seedCount++] = s;
                    break;
                }
            }
            for (int k = 0; k < seedCount; k++) {
                int s = seeds[k];
                int f = simplifiedFace[s];
                int p0 = triangles[3 * f + simplifiedCross0[s]], p1 = triangles[3 * f + (simplifiedCross0[s] + 1) % 3];
                if (hasContour(vertexContours[p0], contour) || hasContour(vertexContours[p1], contour)) {
                    continue;
                }
                if (!floodFromSeed(p0, p1, contour, colourB)) {
                    return false;
                }
            }
        }
        if (contour == LOOP_CONTOUR) {
            if (loopVertex0 >= 0) {
                setColour(vertexContours, vertexColours, loopVertex0, contour, colourB);
            }
            if (loopVertex1 >= 0) {
                setColour(vertexContours, vertexColours, loopVertex1, contour, colourB);
            }
        }
        for (int k = 0; k < thinCount; k++) {
            setColour(faceContours, faceColours, thinFaces[k], contour, colourB);
        }
        return true;
    }

    /**
     * One triangle one section: the crossings through each edge counted and an even count cancelled, the loop points
     * kept. Triangles left with nothing are thin features; those that had crossings on all three edges, one pinched
     * off, are the seeds (each a separate closed piece). False on a doubled loop point or an odd count — not closed.
     *
     * @implNote {@code SimplifyContourSegments} ({@code PBDTriangleMeshCollisions.cpp:623-729}); UE's multimap's keys
     *     in the order first met, as its {@code GetKeys}.
     */
    private boolean simplify() {
        simplifiedCount = 0;
        thinCount = 0;
        seedCount = 0;
        uniqueCount = 0;
        loopVertex0 = loopVertex1 = -1;
        if (++stamp == Integer.MAX_VALUE) {
            Arrays.fill(faceStamp, 0);
            stamp = 1;
        }
        for (int k = 0; k < segmentCount; k++) {
            int s = segments[k];
            int f = sectionTriangle[s];
            if (faceStamp[f] != stamp) {
                faceStamp[f] = stamp;
                faceHead[f] = -1;
                faceSimplified[f] = -1;
                uniqueFaces[uniqueCount++] = f;
            }
            segmentNext[k] = faceHead[f];
            faceHead[f] = k;
        }
        int loopsFound = 0;
        for (int u = 0; u < uniqueCount; u++) {
            int f = uniqueFaces[u];
            int c0 = 0, c1 = 0, c2 = 0, l0 = 0, l1 = 0, l2 = 0;
            for (int k = faceHead[f]; k >= 0; k = segmentNext[k]) {
                int s = segments[k];
                l0 += count(sectionLoop[s], 0);
                l1 += count(sectionLoop[s], 1);
                l2 += count(sectionLoop[s], 2);
                c0 += count(sectionCross0[s], 0) + count(sectionCross1[s], 0);
                c1 += count(sectionCross0[s], 1) + count(sectionCross1[s], 1);
                c2 += count(sectionCross0[s], 2) + count(sectionCross1[s], 2);
            }
            int odd0 = c0 & 1, odd1 = c1 & 1, odd2 = c2 & 1;
            int crossings = odd0 + odd1 + odd2;
            if (l0 > 1 || l1 > 1 || l2 > 1) {
                return false; // doubling back on itself: not closed
            }
            int loops = l0 + l1 + l2;
            if ((loops + crossings) % 2 != 0) {
                return false;
            }
            if (crossings + loops == 0) {
                thinFaces[thinCount++] = f;
                continue;
            }
            int s = simplifiedCount++;
            simplifiedFace[s] = f;
            simplifiedLoop[s] = -1;
            simplifiedCross0[s] = -1;
            simplifiedCross1[s] = -1;
            faceSimplified[f] = s;
            if (loops > 0) {
                for (int j = 0; j < 3; j++) {
                    if ((j == 0 ? l0 : j == 1 ? l1 : l2) == 0) {
                        continue;
                    }
                    int point = triangles[3 * f + j];
                    if (point != loopVertex0 && point != loopVertex1) {
                        if (loopsFound == 2) {
                            return false; // UE checks this never happens; a third loop point is no closed contour
                        }
                        if (loopsFound++ == 0) {
                            loopVertex0 = point;
                        } else {
                            loopVertex1 = point;
                        }
                    }
                    simplifiedLoop[s] = (byte) j;
                }
            } else {
                byte at = 0;
                for (int j = 0; j < 3; j++) {
                    if (((j == 0 ? odd0 : j == 1 ? odd1 : odd2)) != 0) {
                        if (at++ == 0) {
                            simplifiedCross0[s] = (byte) j;
                        } else {
                            simplifiedCross1[s] = (byte) j;
                        }
                    }
                }
                if (c0 != 0 && c1 != 0 && c2 != 0) {
                    seeds[seedCount++] = s;
                }
            }
        }
        return true;
    }

    private static int count(byte crossing, int edge) {
        return crossing == edge ? 1 : 0;
    }

    /**
     * From {@code p0} and {@code p1}, the seed's two points on either side of the contour: both sides flooded a step
     * each in turn until one runs out, the other on until it is bigger, and the smaller coloured.
     */
    private boolean floodFromSeed(int p0, int p1, int contour, boolean colourB) {
        touchedCount = 0;
        queue0Count = 0;
        queue1Count = 0;
        regionSize[0] = regionSize[1] = 0;
        queue0[queue0Count++] = p0;
        queue1[queue1Count++] = p1;
        mark(p0, REGION_0);
        mark(p1, REGION_1);
        regionSize[0]++;
        regionSize[1]++;
        // the loop points are walls the flood does not cross
        if (loopVertex0 >= 0) {
            mark(loopVertex0, LOOP);
        }
        if (loopVertex1 >= 0) {
            mark(loopVertex1, LOOP);
        }
        boolean closed = true;
        loop:
        while (queue0Count > 0 && queue1Count > 0) {
            for (int r = 0; r < 2; r++) {
                if (!step(r)) {
                    closed = false;
                    break loop;
                }
            }
        }
        if (closed) {
            int completed = queue0Count == 0 ? 0 : 1, other = completed ^ 1;
            while (regionSize[completed] >= regionSize[other] && (other == 0 ? queue0Count : queue1Count) > 0) {
                if (!step(other)) {
                    closed = false;
                    break;
                }
            }
        }
        if (closed && regionSize[0] == regionSize[1]) {
            closed = false; // the same size both sides: which is inside cannot be told
        }
        if (closed) {
            byte smaller = regionSize[0] < regionSize[1] ? REGION_0 : REGION_1;
            for (int k = 0; k < touchedCount; k++) {
                int point = touched[k];
                if (region[point] == smaller) {
                    setColour(vertexContours, vertexColours, point, contour, colourB);
                }
            }
        }
        for (int k = 0; k < touchedCount; k++) {
            region[touched[k]] = UNTOUCHED;
        }
        return closed;
    }

    private void mark(int point, byte to) {
        if (region[point] == UNTOUCHED) {
            touched[touchedCount++] = point;
        }
        region[point] = to;
    }

    /**
     * One point of side {@code r} taken off its queue: its neighbours on its side added. Within a triangle the contour
     * crosses, only the point the crossings leave on its side; in any other triangle all three. False on reaching the
     * other side, or past the flood fills' budget.
     *
     * @implNote {@code OneFloodFillStep} ({@code PBDTriangleMeshCollisions.cpp:731-813}).
     */
    private boolean step(int r) {
        if (--floodBudget < 0) {
            return false;
        }
        int[] queue = r == 0 ? queue0 : queue1;
        int point = r == 0 ? queue[--queue0Count] : queue[--queue1Count];
        byte mine = r == 0 ? REGION_0 : REGION_1, theirs = r == 0 ? REGION_1 : REGION_0;
        for (int k = pointFaceStart[point]; k < pointFaceStart[point + 1]; k++) {
            int f = pointFaces[k];
            int s = faceStamp[f] == stamp ? faceSimplified[f] : -1;
            if (s >= 0) {
                int local = localPoint(f, point);
                if (simplifiedLoop[s] >= 0) {
                    continue; // a triangle at a loop point joins none of its points
                }
                int c0 = simplifiedCross0[s], c1 = simplifiedCross1[s];
                int firstCross = c1 != (c0 + 1) % 3 ? c1 : c0;
                int other;
                if (firstCross == local) {
                    other = triangles[3 * f + (local + 2) % 3];
                } else if (firstCross == (local + 1) % 3) {
                    other = triangles[3 * f + (local + 1) % 3];
                } else {
                    continue; // alone on its side of this triangle
                }
                if (!spread(other, r, mine, theirs, queue)) {
                    return false;
                }
            } else {
                for (int j = 0; j < 3; j++) {
                    if (!spread(triangles[3 * f + j], r, mine, theirs, queue)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean spread(int point, int r, byte mine, byte theirs, int[] queue) {
        if (region[point] == UNTOUCHED) {
            mark(point, mine);
            regionSize[r]++;
            if (r == 0) {
                queue[queue0Count++] = point;
            } else {
                queue[queue1Count++] = point;
            }
            return true;
        }
        return region[point] != theirs;
    }

    // ---- the colours: UE's FGIAColor ----

    private static boolean hasContour(int contours, int contour) {
        return (contours & (1 << contour)) != 0;
    }

    private static void setColour(int[] contours, int[] colours, int i, int contour, boolean colourB) {
        contours[i] |= 1 << contour;
        if (colourB) {
            colours[i] |= 1 << contour;
        } else {
            colours[i] &= ~(1 << contour);
        }
    }

    /** UE's {@code FGIAColor::IsLoop}: on the loop side of a pinch. */
    static boolean isLoop(int contours, int colours) {
        return (contours & 1) != 0 && (colours & 1) != 0;
    }

    /** UE's {@code FGIAColor::IsBoundary}: past a contour that ends on the cloth's edge. */
    static boolean isBoundary(int contours, int colours) {
        return (contours & 1) != 0 && (colours & 1) == 0;
    }

    /**
     * UE's {@code FGIAColor::ShouldFlipNormal}: on opposite sides of a contour both have, the loop bit aside.
     *
     * @implNote {@code PBDTriangleMeshCollisions.h:84-92}.
     */
    static boolean shouldFlip(int contours0, int colours0, int contours1, int colours1) {
        return ((contours0 & contours1 & ~1) & (colours0 ^ colours1)) != 0;
    }

    /**
     * UE's broadphase test for a point against a dynamic triangle with the colours on: never against a triangle with a
     * boundary point or as one, and a loop point never against the loop.
     *
     * @implNote {@code PBDCollisionSpringConstraintsBase.cpp:197-218}.
     */
    boolean excludes(int point, int a, int b, int c, int face) {
        if (isBoundary(vertexContours[point], vertexColours[point])
                || isBoundary(vertexContours[a], vertexColours[a])
                || isBoundary(vertexContours[b], vertexColours[b])
                || isBoundary(vertexContours[c], vertexColours[c])) {
            return true;
        }
        return isLoop(vertexContours[point], vertexColours[point])
                && (isLoop(vertexContours[a], vertexColours[a])
                        || isLoop(vertexContours[b], vertexColours[b])
                        || isLoop(vertexContours[c], vertexColours[c])
                        || isLoop(faceContours[face], faceColours[face]));
    }

    /**
     * Whether a spring between {@code point} and the triangle turns round: the point on the other side of a contour from
     * any of the triangle's points, or from the triangle itself (a thin feature) — any, not all, which UE finds holds
     * thin parts better.
     *
     * @implNote {@code PBDCollisionSpringConstraintsBase.cpp:308-324}.
     */
    boolean flips(int point, int a, int b, int c, int face) {
        int pc = vertexContours[point], pk = vertexColours[point];
        return shouldFlip(pc, pk, vertexContours[a], vertexColours[a])
                || shouldFlip(pc, pk, vertexContours[b], vertexColours[b])
                || shouldFlip(pc, pk, vertexContours[c], vertexColours[c])
                || shouldFlip(pc, pk, faceContours[face], faceColours[face]);
    }

    // ---- the contour minimisation ----

    /**
     * For every pair but the simple closed ones (those the colours repair): each crossing's local gradient, the shrinking
     * of the contour where the edge goes through the face, summed over the pair with the sign its side gives, and that
     * sum handed back to every crossing of the pair with its sign.
     *
     * @implNote {@code BuildGlobalContourMinimizationIntersections} ({@code PBDTriangleMeshCollisions.cpp:1212-1269}).
     */
    private void buildMinimization(float[] x) {
        for (int pair = 0; pair < pairCount; pair++) {
            if (pairStatus[pair] == SIMPLE_CLOSED) {
                continue;
            }
            int start = minimizationCount;
            float gx = 0, gy = 0, gz = 0;
            for (int k = pairConsumedStart[pair]; k < pairConsumedEnd[pair]; k++) {
                int h = consumed[k];
                int i = minimizationCount++;
                minimizationEdge[i] = hitEdge[h];
                minimizationFace[i] = hitFace[h];
                localGradient(x, h, minimizationGradient, 3 * i);
                float sign = consumedFlip[k] ? -1 : 1;
                gx += sign * minimizationGradient[3 * i];
                gy += sign * minimizationGradient[3 * i + 1];
                gz += sign * minimizationGradient[3 * i + 2];
            }
            for (int k = pairConsumedStart[pair], i = start; k < pairConsumedEnd[pair]; k++, i++) {
                float sign = consumedFlip[k] ? -1 : 1;
                minimizationGradient[3 * i] = sign * gx;
                minimizationGradient[3 * i + 1] = sign * gy;
                minimizationGradient[3 * i + 2] = sign * gz;
            }
        }
    }

    /**
     * One crossing's gradient: for each triangle on the edge, the direction along the crossing line into that triangle,
     * less twice its share along the edge projected onto the face's normal. No unit: a direction and a ratio of lengths.
     *
     * @implNote {@code BuildLocalContourMinimizationIntersection} ({@code PBDTriangleMeshCollisions.cpp:1131-1193}).
     */
    private void localGradient(float[] x, int hit, float[] out, int at) {
        int edge = hitEdge[hit];
        int e0 = edges[2 * edge], e1 = edges[2 * edge + 1];
        float fnx = hitNormal[3 * hit], fny = hitNormal[3 * hit + 1], fnz = hitNormal[3 * hit + 2];
        float dx = x[3 * e1] - x[3 * e0], dy = x[3 * e1 + 1] - x[3 * e0 + 1], dz = x[3 * e1 + 2] - x[3 * e0 + 2];
        float edgeDotNormal = dx * fnx + dy * fny + dz * fnz;
        float lx = 0, ly = 0, lz = 0;
        if (Math.abs(edgeDotNormal) >= SMALL_LENGTH) {
            float nOverX = fnx / edgeDotNormal, nOverY = fny / edgeDotNormal, nOverZ = fnz / edgeDotNormal;
            for (int side = 0; side < 2; side++) {
                int f = edgeFaces[2 * edge + side];
                if (f < 0) {
                    continue;
                }
                int a = triangles[3 * f], b = triangles[3 * f + 1], c = triangles[3 * f + 2];
                ClothSelfCollision.triangleNormal(x, a, b, c, normalScratch);
                float nx = normalScratch[0], ny = normalScratch[1], nz = normalScratch[2];
                // the line the two planes cross along; left as it is when too short to normalise (UE's Normalize)
                float rx = fny * nz - fnz * ny, ry = fnz * nx - fnx * nz, rz = fnx * ny - fny * nx;
                float squared = rx * rx + ry * ry + rz * rz;
                if (squared > SMALL) {
                    float inverse = (float) (1 / Math.sqrt(squared));
                    rx *= inverse;
                    ry *= inverse;
                    rz *= inverse;
                }
                // turned to point into this triangle from the edge: the edge's direction as the triangle winds it
                int local0 = localPoint(f, e0);
                boolean flipped = e1 != triangles[3 * f + (local0 + 1) % 3];
                float test = ((fnx * nx + fny * ny + fnz * nz) * (nx * dx + ny * dy + nz * dz)
                                - (fnx * dx + fny * dy + fnz * dz))
                        * (flipped ? -1 : 1);
                if (test < 0) {
                    rx = -rx;
                    ry = -ry;
                    rz = -rz;
                }
                float along = 2 * (dx * rx + dy * ry + dz * rz);
                lx += rx - along * nOverX;
                ly += ry - along * nOverY;
                lz += rz - along * nOverZ;
            }
        }
        out[at] = lx;
        out[at + 1] = ly;
        out[at + 2] = lz;
    }

    /**
     * UE's {@code FPBDTriangleMeshIntersections::Apply}: each crossing's edge points moved along its gradient and its
     * face's points against it, by {@link #MAX_DELTA} times {@code |g| / √(|g|² + 1)} — a small gradient a small move.
     * Pinned points stay.
     *
     * @implNote {@code PBDTriangleMeshIntersections.cpp:11-50} ({@code RegularizeEpsilonSq} 1, no unit).
     */
    void applyMinimization(float[] p, float[] invM) {
        for (int i = 0; i < minimizationCount; i++) {
            float gx = minimizationGradient[3 * i],
                    gy = minimizationGradient[3 * i + 1],
                    gz = minimizationGradient[3 * i + 2];
            float length = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
            if (!(length > SMALL)) {
                continue;
            }
            float scale = MAX_DELTA / (float) Math.sqrt(length * length + 1);
            float dx = scale * gx, dy = scale * gy, dz = scale * gz;
            int edge = minimizationEdge[i];
            move(p, invM, edges[2 * edge], dx, dy, dz);
            move(p, invM, edges[2 * edge + 1], dx, dy, dz);
            int face = minimizationFace[i];
            move(p, invM, triangles[3 * face], -dx, -dy, -dz);
            move(p, invM, triangles[3 * face + 1], -dx, -dy, -dz);
            move(p, invM, triangles[3 * face + 2], -dx, -dy, -dz);
        }
    }

    private static void move(float[] p, float[] invM, int i, float dx, float dy, float dz) {
        if (invM[i] > 0) {
            p[3 * i] += dx;
            p[3 * i + 1] += dy;
            p[3 * i + 2] += dz;
        }
    }

    // ---- readbacks ----

    int intersectionCount() {
        return hitCount;
    }

    int contourCount() {
        return pairCount;
    }

    int contourStatus(int pair) {
        return pairStatus[pair];
    }

    int vertexContours(int i) {
        return vertexContours[i];
    }

    int vertexColours(int i) {
        return vertexColours[i];
    }

    int faceContours(int t) {
        return faceContours[t];
    }

    int faceColours(int t) {
        return faceColours[t];
    }

    int minimizationCount() {
        return minimizationCount;
    }
}
