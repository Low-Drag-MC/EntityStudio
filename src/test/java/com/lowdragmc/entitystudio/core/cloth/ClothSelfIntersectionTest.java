package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Self intersection repair against what UE's promises: two sheets one of which has been pushed through the other come
 * apart with it on and stay tangled without it, and so does a folded sheet whose end has gone through its other half;
 * the analysis's regions on cases laid out here, where the answer can be worked out by hand — a spike through a face,
 * a dent through a sheet, a strip through a sheet's middle (walked from its edge and from inside), a triangle through
 * a quad (walked from either), a pinch between two shared points, and two contours the flood fill reopens; no friction
 * on the springs the colours turn round; nothing allocated over a thousand frames of it, and its scratch no bigger than
 * a substep can fill; and what it costs on top of self collision.
 *
 * <p>The sheets in the hand-built cases are offset by odd amounts so no edge of one passes exactly through an edge or a
 * point of the other: the analysis has nothing defined to say about such a touch, and neither does UE's.
 */
class ClothSelfIntersectionTest {

    private static final float FRAME = 1 / 60f;

    // ---- the cases, built ------------------------------------------------------------------------------

    /** A cloth on {@code mesh}, everything free, with self collision and, if asked, its intersection repair. */
    private static ClothBuild build(Mesh mesh, boolean intersections) {
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        asset.config.useSelfCollisions = true;
        asset.config.useSelfIntersections = intersections;
        return ClothBuild.of(asset, mesh, null);
    }

    private static float[] ones(int n) {
        float[] invM = new float[n];
        Arrays.fill(invM, 1);
        return invM;
    }

    /** {@code x} raised by {@code dy}: an animation that has no two layers near each other. */
    private static float[] raised(float[] x, float dy) {
        float[] out = x.clone();
        for (int i = 1; i < out.length; i += 3) {
            out[i] += dy;
        }
        return out;
    }

    /** The analysis of {@code x}, one substep's, with UE's default thickness. */
    private static ClothSelfIntersection analyse(ClothBuild build, float[] x) {
        ClothSelfCollision self = new ClothSelfCollision(build);
        self.findContacts(x, ones(build.particleCount), raised(x, 10), 0.02f, true);
        ClothSelfIntersection analysis = self.intersections();
        assertNotNull(analysis);
        return analysis;
    }

    /** The particles whose colour has contour {@code contour} set. */
    private static int[] colouredWith(ClothSelfIntersection analysis, int n, int contour) {
        return java.util.stream.IntStream.range(0, n)
                .filter(i -> (analysis.vertexContours(i) & (1 << contour)) != 0)
                .toArray();
    }

    // ---- a spike through a face --------------------------------------------------------------------------

    /**
     * A one-quad sheet A at y = 0 (its first triangle, particles 0 2 3, the upper left, z above x + 0.5) and a 3 × 3
     * sheet B 0.1 apart, flat at y = 0.05 but for its middle point pushed down to y = -0.05: a spike through A's first
     * triangle, far from its edges.
     */
    @Test
    void aSpikeThroughAFaceColoursTheSpikeAndTheFace() {
        SubMesh a = ClothFixtures.sheet(2, 2, 1, 1, true, 0);
        SubMesh b = ClothFixtures.moved(ClothFixtures.sheet(3, 3, 0.2f, 0.2f, true, 0.05f), -0.2f, 0, 0.5f);
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.join(a, b)), true);
        float[] x = build.positions().clone();
        int spike = 4 + 4;
        x[3 * spike + 1] = -0.05f;

        ClothSelfIntersection analysis = analyse(build, x);
        // B's middle point has six edges (four along the grid, two along its diagonals), each from y = -0.05 up to
        // 0.05,
        // each through A's first triangle at its middle; nothing of A goes through B
        assertEquals(6, analysis.intersectionCount(), "the six spokes, through A's face");
        assertEquals(1, analysis.contourCount());
        assertEquals(ClothSelfIntersection.SIMPLE_CLOSED, analysis.contourStatus(0), "a loop round the spike");
        // the loop on B: the spike alone inside it, the rest outside. On A: inside one triangle, crossing no edge —
        // a thin feature, the triangle coloured rather than its points
        assertArrayEquals(new int[] {spike}, colouredWith(analysis, build.particleCount, 1));
        for (int i = 0; i < build.particleCount; i++) {
            assertEquals(i == spike ? 1 << 1 : 0, analysis.vertexContours(i), "particle " + i);
        }
        for (int t = 0; t < build.selfCollisionTriangleCount(); t++) {
            assertEquals(t == 0 ? 1 << 1 : 0, analysis.faceContours(t), "triangle " + t);
        }
        // opposite colours: the spike's springs against that triangle turn round and pull it back up through it
        assertTrue(ClothSelfIntersection.shouldFlip(
                analysis.vertexContours(spike),
                analysis.vertexColours(spike),
                analysis.faceContours(0),
                analysis.faceColours(0)));
        assertEquals(0, analysis.minimizationCount(), "a closed loop is left to the colours, not minimised");
    }

    // ---- a dent through a sheet --------------------------------------------------------------------------

    private static final float DENT_OFFSET = 0.0123f;

    /**
     * Sheet A: 6 × 6 at y = 0, its points 0.3 apart at x, z in {-0.25, 0.05, 0.35, 0.65, 0.95, 1.25}. Sheet B: 5 × 5,
     * 0.25 apart over x in [0, 1] + {@link #DENT_OFFSET}, z in [0, 1]; its outer ring at y = {@code rim}, its middle 3 × 3
     * at y = {@code floor}. With the rim above A and the floor below, B's slopes cross A on a closed loop round the
     * square [0.125, 0.875] (its corners cut): A's points at 0.35 and 0.65 are inside it, those at 0.05 and 0.95 outside
     * by 0.06 at least.
     */
    private static SubMesh[] dentSheets(float rest) {
        SubMesh a = ClothFixtures.moved(ClothFixtures.sheet(6, 6, 1.5f, 1.5f, true, 0), 0.5f, 0, -0.25f);
        SubMesh b = ClothFixtures.moved(ClothFixtures.sheet(5, 5, 1, 1, true, rest), 0.5f + DENT_OFFSET, 0, 0);
        return new SubMesh[] {a, b};
    }

    private static final int A_COUNT = 36, B_COUNT = 25;

    private static boolean inDent(int b) {
        int r = b / 5, c = b % 5;
        return r >= 1 && r <= 3 && c >= 1 && c <= 3;
    }

    /** B (after A's 36 particles) given its dent: rim at {@code rim}, floor at {@code floor}. */
    private static void dent(float[] x, float rim, float floor) {
        for (int b = 0; b < B_COUNT; b++) {
            x[3 * (A_COUNT + b) + 1] = inDent(b) ? floor : rim;
        }
    }

    @Test
    void aDentThroughASheetColoursBothInsidesOpposite() {
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.join(dentSheets(0))), true);
        assertEquals(A_COUNT + B_COUNT, build.particleCount);
        float[] x = build.positions().clone();
        dent(x, 0.1f, -0.1f);

        ClothSelfIntersection analysis = analyse(build, x);
        assertEquals(1, analysis.contourCount(), "one crossing, all the way round");
        assertEquals(ClothSelfIntersection.SIMPLE_CLOSED, analysis.contourStatus(0));
        // A: 4 points inside the loop against 32 outside; B: its 9 dent points against its 16 on the rim. The smaller
        // side of each is coloured
        int[] insideA = {2 * 6 + 2, 2 * 6 + 3, 3 * 6 + 2, 3 * 6 + 3};
        int[] insideB = java.util.stream.IntStream.range(0, B_COUNT)
                .filter(ClothSelfIntersectionTest::inDent)
                .map(b -> A_COUNT + b)
                .toArray();
        int[] expected = java.util.stream.IntStream.concat(Arrays.stream(insideA), Arrays.stream(insideB))
                .toArray();
        assertArrayEquals(expected, colouredWith(analysis, build.particleCount, 1));
        for (int i = 0; i < build.particleCount; i++) {
            assertEquals(Arrays.binarySearch(expected, i) >= 0 ? 1 << 1 : 0, analysis.vertexContours(i), "" + i);
        }
        // A's inside one colour, B's the other: each pulled back through the other
        int colourA = analysis.vertexColours(insideA[0]) & 2, colourB = analysis.vertexColours(insideB[0]) & 2;
        for (int i : insideA) {
            assertEquals(colourA, analysis.vertexColours(i) & 2);
        }
        for (int i : insideB) {
            assertEquals(colourB, analysis.vertexColours(i) & 2);
        }
        assertTrue(colourA != colourB, "opposite sides");
    }

    // ---- a strip through a sheet's middle ------------------------------------------------------------------

    /**
     * Sheet W as A above; strip S, 2 points wide (x 0.4123 and 0.6123) and 5 long (z 0.2 to 1.0, 0.2 apart), sloping
     * from y = 0.1 down 0.04 a row: it crosses W at z = 0.7, between its rows 2 and 3, from one of its long sides to the
     * other. The crossing ends on S's edge both ways, so the side of S with fewer points — rows 3 and 4, four points to
     * six — is marked as past an edge, and no collision is asked of it; the contour is shrunk instead.
     */
    @Test
    void aStripThroughASheetMarksItsShorterEndAsPastTheEdge() {
        assertStripMarksItsLastTwoRows(ClothFixtures.sheet(2, 5, 0.2f, 0.8f, true, 0));
    }

    /**
     * The strip as above with every triangle's corners turned round one (the same triangles, winding and edges, numbered
     * in another order) so that each quad's diagonal is its first edge: the lowest-numbered crossing is now the
     * diagonal's, inside the strip, not a long side's on its edge. The walk goes from it to one long side, the cloth's
     * edge — the first end — then back from the diagonal the other way to the other side (UE's 2b boundary, reversing).
     * Which crossing comes first does not change the answer.
     */
    @Test
    void aStripCrossedFirstInsideWalksBackFromItsEdge() {
        assertStripMarksItsLastTwoRows(turned(ClothFixtures.sheet(2, 5, 0.2f, 0.8f, true, 0)));
    }

    private static void assertStripMarksItsLastTwoRows(SubMesh strip) {
        SubMesh w = ClothFixtures.moved(ClothFixtures.sheet(6, 6, 1.5f, 1.5f, true, 0), 0.5f, 0, -0.25f);
        SubMesh s = ClothFixtures.moved(strip, 0.5123f, 0, 0.2f);
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.join(w, s)), true);
        float[] x = build.positions().clone();
        for (int k = 0; k < 10; k++) {
            int row = k / 2;
            x[3 * (A_COUNT + k) + 1] = 0.1f - 0.04f * row;
        }
        ClothSelfIntersection analysis = analyse(build, x);
        // S's two long sides and the diagonal between its rows 2 and 3, each through W's one triangle there
        assertEquals(3, analysis.intersectionCount());
        assertEquals(1, analysis.contourCount());
        assertEquals(ClothSelfIntersection.BOUNDARY_CLOSED, analysis.contourStatus(0));
        int[] shorter = {A_COUNT + 6, A_COUNT + 7, A_COUNT + 8, A_COUNT + 9};
        assertArrayEquals(shorter, colouredWith(analysis, build.particleCount, 0));
        for (int i = 0; i < build.particleCount; i++) {
            assertEquals(Arrays.binarySearch(shorter, i) >= 0 ? 1 : 0, analysis.vertexContours(i), "particle " + i);
        }
        for (int i : shorter) {
            assertTrue(ClothSelfIntersection.isBoundary(analysis.vertexContours(i), analysis.vertexColours(i)));
            assertFalse(ClothSelfIntersection.isLoop(analysis.vertexContours(i), analysis.vertexColours(i)));
        }
        assertEquals(3, analysis.minimizationCount(), "a contour ending on an edge is shrunk: each of its crossings");
    }

    /** {@code part} with each triangle's corners {@code i j k} renumbered {@code k i j}: the same triangle. */
    private static SubMesh turned(SubMesh part) {
        int[] indices = part.indices().clone();
        for (int t = 0; t < indices.length; t += 3) {
            int last = indices[t + 2];
            indices[t + 2] = indices[t + 1];
            indices[t + 1] = indices[t];
            indices[t] = last;
        }
        return new SubMesh(
                0, part.positions(), part.normals(), part.uv0(), null, part.joints(), part.weights(), indices);
    }

    // ---- a triangle through a quad, cut off at a corner ---------------------------------------------------

    /**
     * A lone triangle p q r flat at y = 0.05 (p, q at x -0.5, z ∓0.2; r at x 0.5, z 0) through a quad standing in the
     * plane x = 0.0123 (corners at y, z = ±1), whose diagonal b0 b3 runs along z = y. Where the triangle meets that
     * plane, z from -0.0975 to 0.0975, its sides r p and q r go through the quad's two halves (z below y, then above), and
     * the quad's diagonal goes through the triangle at z 0.05. The contour runs from the triangle's edge to its edge: it
     * cuts off corner r, which is past the edge; p, q and the quad are not coloured.
     *
     * <p>Built quad first, the walk starts at the diagonal through the triangle and finds each end as an edge of the
     * face it is crossing — the triangle's r p, then, walking back, its q r (UE's 3b ending on a boundary, the first
     * time with the walk still to go back, the second closing it). Built triangle first, it starts at q r through the
     * quad, an edge with no second triangle, crosses over at the diagonal and finds r p the same way, with nowhere to go
     * back to.
     */
    @Test
    void aTriangleThroughAQuadMarksItsCutCornerPastTheEdgeWhicheverCrossingIsFirst() {
        float[] positions = {
            0.0123f, -1, -1, // 0 b0
            0.0123f, 1, -1, // 1 b1
            0.0123f, -1, 1, // 2 b2
            0.0123f, 1, 1, // 3 b3
            -0.5f, 0.05f, -0.2f, // 4 p
            -0.5f, 0.05f, 0.2f, // 5 q
            0.5f, 0.05f, 0 // 6 r
        };
        int[] quad = {0, 1, 3, 0, 3, 2}, triangle = {4, 5, 6};
        for (boolean quadFirst : new boolean[] {true, false}) {
            int[] indices = quadFirst
                    ? java.util.stream.IntStream.concat(Arrays.stream(quad), Arrays.stream(triangle))
                            .toArray()
                    : java.util.stream.IntStream.concat(Arrays.stream(triangle), Arrays.stream(quad))
                            .toArray();
            ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.triangles(positions, indices)), true);
            assertEquals(7, build.particleCount);
            ClothSelfIntersection analysis = analyse(build, build.positions().clone());
            String order = quadFirst ? "quad first" : "triangle first";
            assertEquals(3, analysis.intersectionCount(), order);
            assertEquals(1, analysis.contourCount(), order);
            assertEquals(ClothSelfIntersection.BOUNDARY_CLOSED, analysis.contourStatus(0), order);
            for (int i = 0; i < 7; i++) {
                assertEquals(i == 6 ? 1 : 0, analysis.vertexContours(i), order + ", particle " + i);
            }
            assertTrue(ClothSelfIntersection.isBoundary(analysis.vertexContours(6), analysis.vertexColours(6)), order);
            assertEquals(3, analysis.minimizationCount(), order);
        }
    }

    // ---- a pinch: two layers sharing two points -----------------------------------------------------------

    /**
     * Two layers of one cloth that share only two points, V (0, 0, -1) and W (0, 0, 1), and cross each other along the
     * line between them: a contour that runs from one shared point to the other — a pinch, UE's loop. Layer L, in the
     * plane y = 0: a1, b1 at x ∓1, z -0.3 and a2, b2 at x ∓1, z 0.3, triangles V b1 a1, a1 b1 b2, a1 b2 a2, a2 b2 W;
     * and three no crossing touches — a1 a2 e (e at x -1.5) and, at V on either side, V a1 h and V g b1 (h, g at x
     * ∓0.5, z -1.2). Layer M, in the plane x = 0: c, d at y ∓1, z 0.1, triangles c d V and d c W.
     *
     * <p>The crossings: L's rung a1 b1, diagonal a1 b2 and rung a2 b2 through M at z -0.3, 0 and 0.3; M's diagonal c d
     * through L's a1 b2 a2 at z 0.1. The walk starts at the lowest edge's, a1 b1 through c d V: the point of V b1 a1
     * opposite a1 b1 is V, a point of c d V — one loop end. Back the other way: a1 b2 through c d V, then c d through
     * a1 b2 a2 (the layers swap roles), then a2 b2 through d c W, where the point of a2 b2 W opposite it, W, is a point
     * of d c W — the other loop end. Closed by two loops, both layers' sections are flooded as one, V and W walls. The
     * first section without a loop point is a1 b1 b2's, so the flood starts there, a1 against b1: a1's side is a1, a2,
     * e and h (four), b1's is b1, b2 and g (three) — the smaller, so the loop, coloured with V and W. h and g each share
     * a triangle with V that no crossing touches: without V as a wall the two sides would meet through it and the
     * contour be reopened.
     */
    @Test
    void aPinchBetweenTwoSharedPointsColoursItsSmallerSideAsTheLoop() {
        float[] positions = {
            0,
            0,
            -1, // 0 V
            0,
            0,
            1, // 1 W
            -1,
            0,
            -0.3f, // 2 a1
            1,
            0,
            -0.3f, // 3 b1
            -1,
            0,
            0.3f, // 4 a2
            1,
            0,
            0.3f, // 5 b2
            0,
            -1,
            0.1f, // 6 c
            0,
            1,
            0.1f, // 7 d
            -1.5f,
            0,
            0, // 8 e
            -0.5f,
            0,
            -1.2f, // 9 h
            0.5f,
            0,
            -1.2f // 10 g
        };
        int[] triangles = {
            0, 3, 2, // V b1 a1
            2, 3, 5, // a1 b1 b2
            2, 5, 4, // a1 b2 a2
            4, 5, 1, // a2 b2 W
            2, 4, 8, // a1 a2 e
            0, 2, 9, // V a1 h
            0, 10, 3, // V g b1
            6, 7, 0, // c d V
            7, 6, 1 // d c W
        };
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.triangles(positions, triangles)), true);
        assertEquals(11, build.particleCount);
        ClothSelfIntersection analysis = analyse(build, build.positions().clone());
        assertEquals(4, analysis.intersectionCount());
        assertEquals(1, analysis.contourCount());
        assertEquals(ClothSelfIntersection.LOOP_CLOSED, analysis.contourStatus(0));
        int[] loop = {0, 1, 3, 5, 10};
        for (int i = 0; i < 11; i++) {
            boolean inLoop = Arrays.binarySearch(loop, i) >= 0;
            assertEquals(inLoop ? 1 : 0, analysis.vertexContours(i), "particle " + i + ": the loop's bit, no other");
            assertEquals(
                    inLoop,
                    ClothSelfIntersection.isLoop(analysis.vertexContours(i), analysis.vertexColours(i)),
                    "particle " + i);
        }
        for (int t = 0; t < 9; t++) {
            assertEquals(0, analysis.faceContours(t), "triangle " + t);
        }
        // a point of the loop is kept off a triangle with a point of the loop, a point outside it is not
        assertTrue(analysis.excludes(3, 4, 5, 1, 3), "b1 against a2 b2 W");
        assertFalse(analysis.excludes(2, 4, 5, 1, 3), "a1 against a2 b2 W");
        assertEquals(4, analysis.minimizationCount(), "only a simple closed contour goes without shrinking");
    }

    // ---- closed by the walk, reopened by the flood fill ----------------------------------------------------

    /**
     * A strip two points by four through the sheet between its rows 1 and 2: closed on the strip's edge both ways, as
     * the five-row one is, but its two sides are four points each, so which is past the edge cannot be told (UE's "both
     * regions are the same size"). Reopened: nothing coloured, and its three crossings shrunk instead.
     */
    @Test
    void aStripCutIntoEqualHalvesIsLeftOpen() {
        SubMesh w = ClothFixtures.moved(ClothFixtures.sheet(6, 6, 1.5f, 1.5f, true, 0), 0.5f, 0, -0.25f);
        SubMesh s = ClothFixtures.moved(ClothFixtures.sheet(2, 4, 0.2f, 0.6f, true, 0), 0.5123f, 0, 0.4f);
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.join(w, s)), true);
        float[] x = build.positions().clone();
        for (int k = 0; k < 8; k++) {
            x[3 * (A_COUNT + k) + 1] = 0.06f - 0.04f * (k / 2);
        }
        ClothSelfIntersection analysis = analyse(build, x);
        assertEquals(3, analysis.intersectionCount());
        assertEquals(1, analysis.contourCount());
        assertEquals(ClothSelfIntersection.OPEN, analysis.contourStatus(0));
        for (int i = 0; i < build.particleCount; i++) {
            assertEquals(0, analysis.vertexContours(i), "particle " + i);
        }
        assertEquals(3, analysis.minimizationCount());
    }

    /**
     * One edge u v, shared by triangles u v P and v u Q, through a triangle P Q R that has both those opposite points:
     * P (-1, 0, 0), Q (1, 0, 0), R (0, 1, 0) in the plane z = 0, u v from (0, 0.3, -1) to (0, 0.1, 1) through it at
     * (0, 0.2, 0). The walk finds a loop end each way, P and then Q, closed by two loops — but both are written onto
     * the face's one section, Q over P, as UE's are: P Q R is left one loop end and no crossing, an odd count, not
     * closed. Reopened: nothing coloured, the crossing shrunk.
     */
    @Test
    void aCrossingBetweenTwoPointsOfTheFaceItCrossesIsLeftOpen() {
        float[] positions = {
            -1, 0, 0, // 0 P
            1, 0, 0, // 1 Q
            0, 0.3f, -1, // 2 u
            0, 0.1f, 1, // 3 v
            0, 1, 0 // 4 R
        };
        ClothBuild build =
                build(ClothFixtures.mesh(ClothFixtures.triangles(positions, 2, 3, 0, 3, 2, 1, 0, 1, 4)), true);
        assertEquals(5, build.particleCount);
        ClothSelfIntersection analysis = analyse(build, build.positions().clone());
        assertEquals(1, analysis.intersectionCount());
        assertEquals(1, analysis.contourCount());
        assertEquals(ClothSelfIntersection.OPEN, analysis.contourStatus(0));
        for (int i = 0; i < 5; i++) {
            assertEquals(0, analysis.vertexContours(i), "particle " + i);
        }
        assertEquals(1, analysis.minimizationCount());
    }

    // ---- a fold, nothing through it -----------------------------------------------------------------------

    private static final int FOLD_COLS = 7, FOLD_ROWS = 20;

    /**
     * The strip 7 × 20, 0.1 apart, laid folded in two: rows 0-9 along the floor, rows 10-19 back over them 0.03 up and
     * shifted 0.013 across (so no point sits over another), and with {@code patch} the upper half's rows 13-15, columns
     * 2-4 pushed 0.015 under the lower.
     */
    private static void fold(float[] x, boolean patch) {
        for (int r = 0; r < FOLD_ROWS; r++) {
            for (int c = 0; c < FOLD_COLS; c++) {
                int i = r * FOLD_COLS + c;
                float px = -0.3f + 0.1f * c;
                if (r < 10) {
                    x[3 * i] = px;
                    x[3 * i + 1] = 0;
                    x[3 * i + 2] = 0.1f * r;
                } else {
                    boolean under = patch && r >= 13 && r <= 15 && c >= 2 && c <= 4;
                    x[3 * i] = px + 0.013f;
                    x[3 * i + 1] = under ? -0.015f : 0.03f;
                    x[3 * i + 2] = 0.1f * (19 - r) + 0.05f;
                }
            }
        }
    }

    /**
     * Folded with nothing through it, the strip crosses nothing. The band round the fold is flat and slanted, sheared by
     * the shift, so a diagonal edge there lies in the plane of the next triangle along, their boxes overlapping. A
     * parallel test on the unnormalised normal alone (UE's) misses that by float noise, and noise over noise lands
     * inside: a crossing that is not there, which the shrinking then nudges every substep. Ours also calls an edge within
     * 1e-5 rad of the plane parallel.
     */
    @Test
    void aFoldWithNothingThroughItCrossesNothing() {
        ClothBuild build =
                build(ClothFixtures.mesh(ClothFixtures.sheet(FOLD_COLS, FOLD_ROWS, 0.6f, 1.9f, true, 0)), true);
        float[] x = build.positions().clone();
        fold(x, false);
        assertEquals(0, analyse(build, x).intersectionCount());
    }

    // ---- what it does to a cloth ---------------------------------------------------------------------------

    /**
     * Free particles, nothing between them but self collision: no material, air, gravity or friction, every velocity
     * damped away each frame (as {@code ClothSelfCollisionTest}), so a particle moves only as far as the collision
     * puts it.
     */
    private static ClothSimulation simulation(Mesh mesh, boolean intersections) {
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.damping = 1;
        asset.config.useSelfCollisions = true;
        asset.config.useSelfIntersections = intersections;
        return new ClothSimulation(ClothBuild.of(asset, mesh, null));
    }

    private static void run(ClothSimulation simulation, int frames) {
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        for (int frame = 0; frame < frames; frame++) {
            rig.step(simulation, FRAME);
        }
    }

    /** Sets both the substep's start and its prediction: a state laid down between frames. */
    private static void lay(ClothSimulation simulation, float[] x) {
        System.arraycopy(x, 0, simulation.x, 0, x.length);
        System.arraycopy(x, 0, simulation.p, 0, x.length);
        Arrays.fill(simulation.v, 0);
    }

    /**
     * How far above the surface of triangles {@code [from, to)} (three particles each, of {@code triangles}) point
     * {@code i} is, straight up; NaN where no triangle is under or over it. Plain geometry, not the code under test.
     */
    private static float heightOver(float[] x, int[] triangles, int from, int to, int i) {
        float px = x[3 * i], pz = x[3 * i + 2];
        for (int t = from; t < to; t++) {
            int a = triangles[3 * t], b = triangles[3 * t + 1], c = triangles[3 * t + 2];
            float ax = x[3 * a], az = x[3 * a + 2], bx = x[3 * b], bz = x[3 * b + 2], cx = x[3 * c], cz = x[3 * c + 2];
            float d = (bz - cz) * (ax - cx) + (cx - bx) * (az - cz);
            if (Math.abs(d) < 1e-12f) {
                continue;
            }
            float u = ((bz - cz) * (px - cx) + (cx - bx) * (pz - cz)) / d;
            float v = ((cz - az) * (px - cx) + (ax - cx) * (pz - cz)) / d;
            float w = 1 - u - v;
            if (u >= 0 && v >= 0 && w >= 0) {
                float y = u * x[3 * a + 1] + v * x[3 * b + 1] + w * x[3 * c + 1];
                return x[3 * i + 1] - y;
            }
        }
        return Float.NaN;
    }

    /** The least height of any of {@code points} over triangles {@code [from, to)}, over those with one beneath. */
    private static float leastHeight(float[] x, int[] triangles, int from, int to, int[] points) {
        float least = Float.POSITIVE_INFINITY;
        for (int i : points) {
            float h = heightOver(x, triangles, from, to, i);
            if (!Float.isNaN(h)) {
                least = Math.min(least, h);
            }
        }
        return least;
    }

    /**
     * Sheet B pushed through A as above, but shallow — rim 0.015 over A, floor 0.015 under it, inside the reach of the
     * springs. In the animation B lies 0.5 above A, so nothing is a layer the animation lays that close. Repaired, the
     * dent comes back up through A and B ends wholly above it; without the repair the springs only push the dent
     * further under, and it stays.
     */
    @Test
    void twoSheetsPushedThroughEachOtherComeApart() {
        int[] bPoints =
                java.util.stream.IntStream.range(A_COUNT, A_COUNT + B_COUNT).toArray();
        for (boolean repair : new boolean[] {true, false}) {
            ClothSimulation simulation = simulation(ClothFixtures.mesh(ClothFixtures.join(dentSheets(0.5f))), repair);
            run(simulation, 1);
            float[] x = simulation.positions().clone();
            for (int i = 0; i < A_COUNT; i++) {
                x[3 * i + 1] = 0;
            }
            dent(x, 0.015f, -0.015f);
            lay(simulation, x);
            int[] triangles = simulation.build().triangles();
            float before = leastHeight(simulation.positions(), triangles, 0, 50, bPoints);
            assertEquals(-0.015f, before, 1e-4f, "tangled to start with");
            run(simulation, 60);
            float after = leastHeight(simulation.positions(), triangles, 0, 50, bPoints);
            System.out.printf("[cloth] dent through a sheet, repair %s: B's lowest point over A %.4f%n", repair, after);
            assertTrue(ClothFixtures.finite(simulation.positions()));
            if (repair) {
                assertTrue(after > 0.02f, "B wholly above A, about the springs' 0.04 off it: " + after);
            } else {
                assertTrue(after < -0.015f, "the dent pushed further under, not out: " + after);
            }
        }
    }

    /**
     * The strip, flat in the animation, laid folded with its patch through the lower half ({@link #fold}). The patch is
     * more than five edges from the lower points it is over, so the springs do act between them. Repaired, the patch
     * comes back up; without it, it stays under. The upper half's points near the fold are within five edges of the
     * lower ones under them and are left by the springs where they were laid, 0.03 over: the least the repair is held
     * to is a clear gap, not the springs' 0.04.
     */
    @Test
    void aFoldedSheetPushedThroughItselfComesBack() {
        int cols = FOLD_COLS, rows = FOLD_ROWS;
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(cols, rows, 0.6f, 1.9f, true, 0));
        int[] upper = java.util.stream.IntStream.range(10 * cols, rows * cols).toArray();
        for (boolean repair : new boolean[] {true, false}) {
            ClothSimulation simulation = simulation(mesh, repair);
            run(simulation, 1);
            float[] x = simulation.positions().clone();
            fold(x, true);
            lay(simulation, x);
            int[] triangles = simulation.build().triangles();
            // the lower half's triangles are the first 9 rows of quads, two each
            int lowerTriangles = 2 * (cols - 1) * 9;
            float before = leastHeight(simulation.positions(), triangles, 0, lowerTriangles, upper);
            assertEquals(-0.015f, before, 1e-4f, "through itself to start with");
            run(simulation, 60);
            float after = leastHeight(simulation.positions(), triangles, 0, lowerTriangles, upper);
            System.out.printf(
                    "[cloth] folded strip through itself, repair %s: upper half's lowest over lower %.4f%n",
                    repair, after);
            assertTrue(ClothFixtures.finite(simulation.positions()));
            if (repair) {
                assertTrue(after > 0.015f, "the upper half wholly over the lower again: " + after);
                assertEquals(0, simulation.selfIntersectionCount(), "and nothing left crossing");
            } else {
                assertTrue(after < -0.015f, "the patch still under: " + after);
            }
        }
    }

    /**
     * UE gives a spring the colours turned round no friction ({@code GetConstraintFrictionCoefficient} is 0 for {@code
     * GIAFlipped}, {@code PBDCollisionSpringConstraintsBase.h:161-171}). The dent through A, the animation holding B
     * well above A so every spring is kept; then one point slid 0.01 along x this substep, everything else held (inverse
     * mass 0 for this call, so the point's own springs are all that move it), and the springs applied with Self
     * Friction 0.5 and with none. B's middle point is over the A square whose four corners are all inside the loop:
     * every spring it has is turned round (its own, and A's inside points' against the triangles it is a corner of), and
     * it comes out exactly where it does without friction. A point of B's rim lies on A the right way round: friction
     * takes much of its slide back.
     *
     * <p>The repair itself does not show it: the dent comes back through within one frame, and with friction on the
     * turned springs or off, B's lowest point over A is the same to 0.1 mm every frame.
     */
    @Test
    void springsTheColoursTurnRoundHaveNoFriction() {
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.join(dentSheets(0))), true);
        int n = build.particleCount;
        float[] x = build.positions().clone();
        dent(x, 0.015f, -0.015f);
        float[] apart = x.clone();
        for (int i = A_COUNT; i < n; i++) {
            apart[3 * i + 1] += 0.5f;
        }
        ClothSelfCollision self = new ClothSelfCollision(build);
        self.findContacts(x, ones(n), apart, 0.02f, true);
        int middle = A_COUNT + 2 * 5 + 2, rim = A_COUNT + 2;
        // [point][without friction, with], how far along x each ends from where it started the substep
        float[][] slide = new float[2][2];
        for (int k = 0; k < 2; k++) {
            int point = k == 0 ? middle : rim;
            float[] invM = new float[n];
            invM[point] = 1;
            for (int f = 0; f < 2; f++) {
                float[] p = x.clone();
                p[3 * point] += 0.01f;
                self.applyContacts(p, x, invM, 0.02f, f == 0 ? 0 : 0.5f);
                assertTrue(Math.abs(p[3 * point + 1] - x[3 * point + 1]) > 0.005f, "its springs pushed it");
                slide[k][f] = p[3 * point] - x[3 * point];
            }
        }
        System.out.printf(
                "[cloth] slid 0.01, Self Friction 0 / 0.5: turned-round point %.4f / %.4f, rim point %.4f / %.4f%n",
                slide[0][0], slide[0][1], slide[1][0], slide[1][1]);
        assertEquals(slide[0][0], slide[0][1], 1e-6f, "every spring of the middle point is turned round: no friction");
        assertTrue(slide[1][1] < slide[1][0] - 0.003f, "the rim's springs are not: friction takes the slide back");
    }

    /** Off, the build makes nothing for it and a step reads no colours. */
    @Test
    void offBuildsNothingForIt() {
        ClothBuild off = build(ClothFixtures.mesh(ClothFixtures.join(dentSheets(0))), false);
        assertFalse(off.selfIntersections());
        assertNull(new ClothSelfCollision(off).intersections());
        ClothAsset asset = ClothFixtures.allFree(ClothFixtures.mesh(ClothFixtures.join(dentSheets(0))), 5);
        asset.config.useSelfIntersections = true; // without self collision: nothing, as UE's EditCondition
        assertFalse(ClothBuild.of(asset, ClothFixtures.mesh(ClothFixtures.join(dentSheets(0))), null)
                .selfIntersections());
    }

    // ---- allocation and cost -----------------------------------------------------------------------------

    private static ThreadMXBean threadBean() {
        java.lang.management.ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        return bean instanceof ThreadMXBean sun ? sun : null;
    }

    /**
     * The analysis with something to find every time — the dent through A, its crossings, its contour, both flood
     * fills, its springs turned round, its shrinking — a thousand times: nothing allocated.
     */
    @Test
    void aThousandAnalysesAllocateNothing() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.join(dentSheets(0))), true);
        float[] x = build.positions().clone();
        dent(x, 0.015f, -0.015f);
        float[] p = x.clone();
        float[] invM = ones(build.particleCount);
        float[] animation = raised(x, 10);
        ClothSelfCollision self = new ClothSelfCollision(build);
        for (int i = 0; i < 100; i++) {
            self.findContacts(x, invM, animation, 0.02f, true);
            self.applyIntersections(p, invM);
        }
        assertTrue(self.intersections().contourCount() > 0 && self.contactCount() > 0);
        long id = Thread.currentThread().threadId();
        long before = threads.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            self.findContacts(x, invM, animation, 0.02f, true);
            self.applyIntersections(p, invM);
        }
        long allocated = threads.getThreadAllocatedBytes(id) - before;
        System.out.printf("[cloth] self intersection analysis, dent case: %d bytes/1000%n", allocated);
        assertTrue(allocated < ClothCostTest.ALLOWED, "a thousand analyses allocated " + allocated + " bytes");
    }

    private static final int WIDE = 41, LONG = 61;

    /**
     * What one cloth's analysis holds, measured as what making it allocates: on the 41 × 61 sheet about 5 MB while the
     * sections' scratch was four times the crossing pool and the flood fill's as big as the sections; with each sized to
     * what a substep can fill, under 3 MB.
     */
    @Test
    void itsScratchIsSizedToWhatASubstepCanFill() {
        ThreadMXBean threads = threadBean();
        Assumptions.assumeTrue(
                threads != null && threads.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation");
        long id = Thread.currentThread().threadId();
        int[][] sizes = {{WIDE, LONG}, {11, 17}};
        long[] bytes = new long[sizes.length];
        for (int k = 0; k < sizes.length; k++) {
            ClothBuild build =
                    build(ClothFixtures.mesh(ClothFixtures.sheet(sizes[k][0], sizes[k][1], 2, 3, true, 0)), true);
            ClothSelfIntersection.Topology topology = build.selfIntersectionTopology;
            new ClothSelfIntersection(topology, build.selfTriangles, build.particleCount);
            long before = threads.getThreadAllocatedBytes(id);
            ClothSelfIntersection made = new ClothSelfIntersection(topology, build.selfTriangles, build.particleCount);
            bytes[k] = threads.getThreadAllocatedBytes(id) - before;
            assertEquals(0, made.intersectionCount());
        }
        System.out.printf(
                "[cloth] self intersection scratch: %d bytes on the 41x61 sheet, %d on the 11x17 cape%n",
                bytes[0], bytes[1]);
        assertTrue(bytes[0] < 3_000_000, "41x61: " + bytes[0] + " bytes");
    }

    /** A 41 × 61 sheet two blocks by three hanging from its top row, in the wind: what a frame costs. */
    private static final class Hanging {
        final ClothSimulation simulation;
        final ClothFixtures.Rig rig = new ClothFixtures.Rig();
        int frame;

        Hanging(boolean self, boolean intersections) {
            Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(WIDE, LONG, 2, 3, false, 0));
            ClothAsset asset = ClothFixtures.pinnedFirstRow(mesh, WIDE);
            asset.config.useSelfCollisions = self;
            asset.config.useSelfIntersections = intersections;
            simulation = new ClothSimulation(ClothBuild.of(asset, mesh, null));
            rig.wind.set(3, 0, 2);
        }

        void frame() {
            float t = frame++ / 60f;
            rig.root.translation(0.5f * (float) Math.sin(t), 0, 0.2f * (float) Math.sin(1.3f * t));
            rig.step(simulation, FRAME);
        }
    }

    /**
     * The big sheet swinging in the wind with the analysis on stays a number and costs no allocation a frame — budgets,
     * not a stopwatch: the analysis's time is not something a test can hold steady on every machine.
     */
    @Test
    void onABigSheetTheAnalysisAllocatesNothingAFrame() {
        Hanging both = new Hanging(true, true);
        for (int i = 0; i < 200; i++) {
            both.frame();
        }
        ThreadMXBean threads = threadBean();
        long allocated = 0;
        if (threads != null && threads.isThreadAllocatedMemoryEnabled()) {
            long id = Thread.currentThread().threadId();
            long before = threads.getThreadAllocatedBytes(id);
            for (int i = 0; i < 60; i++) {
                both.frame();
            }
            allocated = threads.getThreadAllocatedBytes(id) - before;
        }
        System.out.printf(
                "[cloth] 41x61 sheet with self intersections: %d bytes in 60 frames (%d intersections the last"
                        + " substep)%n",
                allocated, both.simulation.selfIntersectionCount());
        assertTrue(ClothFixtures.finite(both.simulation.positions()));
        assertTrue(allocated < ClothCostTest.ALLOWED, "sixty frames allocated " + allocated + " bytes");
    }

    /**
     * A sheet crushed to one point (a part hidden by scaling its bones to 0) and one crumpled into a ball a tenth of a
     * block across, every point at random: the analysis must stay bounded — a crushed cloth has no edge long enough to
     * cross anything, a crumpled one stops at its caps — not every edge against every triangle. The animation is the
     * point throughout, so the springs' own search is skipped (its guard) and this is the analysis alone. Held to its
     * caps and to no allocation, not timed: a stopwatch is not the same on every machine.
     */
    @Test
    void aCrushedOrCrumpledSheetStaysWithinItsCaps() {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(WIDE, LONG, 2, 3, true, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        asset.config.useSelfCollisions = true;
        asset.config.useSelfIntersections = true;
        ClothBuild build = ClothBuild.of(asset, mesh, null);
        int n = build.particleCount;
        float[] invM = ones(n);
        float[] flat = build.positions().clone();
        float[] point = new float[3 * n];
        float[] ball = new float[3 * n];
        Random random = new Random(72);
        for (int i = 0; i < ball.length; i++) {
            ball[i] = 0.1f * random.nextFloat();
        }
        ClothSelfCollision self = new ClothSelfCollision(build);
        for (int i = 0; i < 30; i++) {
            for (float[] x : new float[][] {flat, point, ball}) {
                self.findContacts(x, invM, point, 0.02f, true);
            }
        }
        self.findContacts(point, invM, point, 0.02f, true);
        int pointHits = self.intersections().intersectionCount();
        assertEquals(0, self.visited(), "the springs' own search skipped: the animation is the point too");
        ThreadMXBean threads = threadBean();
        boolean measured = threads != null && threads.isThreadAllocatedMemoryEnabled();
        long id = Thread.currentThread().threadId();
        long before = measured ? threads.getThreadAllocatedBytes(id) : 0;
        for (int i = 0; i < 10; i++) {
            self.findContacts(ball, invM, point, 0.02f, true);
        }
        long allocated = measured ? threads.getThreadAllocatedBytes(id) - before : 0;
        ClothSelfIntersection analysis = self.intersections();
        int edges = build.selfIntersectionTopology.edges().length / 2;
        System.out.printf(
                "[cloth] self intersections, 41x61 sheet: %d crossings crushed to a point, %d crumpled (%d contours,"
                        + " %d edges), %d bytes in 10 crumpled analyses%n",
                pointHits, analysis.intersectionCount(), analysis.contourCount(), edges, allocated);
        assertEquals(0, pointHits, "no edge of a point crosses anything");
        assertTrue(analysis.intersectionCount() > 0, "crumpled, edges do go through triangles");
        assertTrue(
                analysis.intersectionCount() <= ClothSelfIntersection.INTERSECTIONS_PER_EDGE * edges,
                "crumpled: " + analysis.intersectionCount() + " crossings, at most "
                        + ClothSelfIntersection.INTERSECTIONS_PER_EDGE + " an edge");
        assertTrue(allocated < ClothCostTest.ALLOWED, "ten crumpled analyses allocated " + allocated + " bytes");
    }

    /**
     * A 9 × 9 sheet crumpled at random four hundred times — into balls of three sizes, and shaken about its flat shape —
     * every walk, flood fill and shrinking staying inside the arrays sized for them, the crossing pool full in most. Not
     * a proof of the bounds (random crumples come nowhere near the worst, every crossing a walk of its own between two
     * loop ends); that is in the constructor.
     */
    @Test
    void randomCrumplesStayWithinTheScratch() {
        ClothBuild build = build(ClothFixtures.mesh(ClothFixtures.sheet(9, 9, 1, 1, true, 0)), true);
        int n = build.particleCount;
        float[] invM = ones(n);
        float[] flat = build.positions().clone();
        float[] x = new float[3 * n];
        float[] p = new float[3 * n];
        ClothSelfCollision self = new ClothSelfCollision(build);
        ClothSelfIntersection analysis = self.intersections();
        Random random = new Random(72);
        float[] spreads = {0.05f, 0.2f, 0.5f, 0};
        long crossings = 0, contours = 0;
        int full = 0;
        for (int round = 0; round < 400; round++) {
            float spread = spreads[round % spreads.length];
            for (int i = 0; i < x.length; i++) {
                x[i] = spread > 0 ? spread * random.nextFloat() : flat[i] + 0.3f * (random.nextFloat() - 0.5f);
            }
            System.arraycopy(x, 0, p, 0, x.length);
            self.findContacts(x, invM, flat, 0.02f, true);
            self.applyIntersections(p, invM);
            assertTrue(analysis.contourCount() <= analysis.intersectionCount());
            crossings += analysis.intersectionCount();
            contours += analysis.contourCount();
            if (analysis.intersectionCount() == 3 * build.selfIntersectionTopology.edgeCount()) {
                full++;
            }
        }
        System.out.printf(
                "[cloth] 400 random crumples of a 9x9 sheet: %d crossings, %d contours, the pool full %d times%n",
                crossings, contours, full);
        assertTrue(full > 0 && full < 400, "the pool filled " + full + " times");
    }
}
