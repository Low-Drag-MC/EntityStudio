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
 * the analysis's regions on cases laid out here, where the answer can be worked out by eye — a spike through a face,
 * a dent through a sheet, a strip through a sheet's middle; nothing allocated over a thousand frames of it; and what it
 * costs on top of self collision.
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
        SubMesh w = ClothFixtures.moved(ClothFixtures.sheet(6, 6, 1.5f, 1.5f, true, 0), 0.5f, 0, -0.25f);
        SubMesh s = ClothFixtures.moved(ClothFixtures.sheet(2, 5, 0.2f, 0.8f, true, 0), 0.5123f, 0, 0.2f);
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
        for (int i : shorter) {
            assertTrue(ClothSelfIntersection.isBoundary(analysis.vertexContours(i), analysis.vertexColours(i)));
            assertFalse(ClothSelfIntersection.isLoop(analysis.vertexContours(i), analysis.vertexColours(i)));
        }
        assertEquals(3, analysis.minimizationCount(), "a contour ending on an edge is shrunk: each of its crossings");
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

        long nanosPerFrame(int frames) {
            long start = System.nanoTime();
            for (int i = 0; i < frames; i++) {
                frame();
            }
            return (System.nanoTime() - start) / frames;
        }
    }

    @Test
    void whatItCostsOnABigSheet() {
        Hanging plain = new Hanging(false, false), self = new Hanging(true, false), both = new Hanging(true, true);
        for (int i = 0; i < 200; i++) {
            plain.frame();
            self.frame();
            both.frame();
        }
        // interleaved rounds, the least of each: a pause in one round does not land on one kind only
        long plainNs = Long.MAX_VALUE, selfNs = Long.MAX_VALUE, bothNs = Long.MAX_VALUE;
        for (int round = 0; round < 3; round++) {
            plainNs = Math.min(plainNs, plain.nanosPerFrame(60));
            selfNs = Math.min(selfNs, self.nanosPerFrame(60));
            bothNs = Math.min(bothNs, both.nanosPerFrame(60));
        }
        System.out.printf(
                "[cloth] 41x61 sheet: %d us/frame plain, %d us with self collision, %d us with self intersections"
                        + " too (%d intersections the last substep)%n",
                plainNs / 1000, selfNs / 1000, bothNs / 1000, both.simulation.selfIntersectionCount());
        assertTrue(ClothFixtures.finite(both.simulation.positions()));
        // the analysis is a search of the same size as the springs' and nothing more when nothing crosses: not a
        // multiple of the whole frame
        assertTrue(bothNs < 3 * selfNs + 2_000_000, bothNs + " ns against " + selfNs);
    }

    /**
     * A sheet crushed to one point (a part hidden by scaling its bones to 0) and one crumpled into a ball a tenth of a
     * block across, every point at random: the analysis must stay bounded — a crushed cloth has no edge long enough to
     * cross anything, a crumpled one stops at its caps — not every edge against every triangle. The animation is the
     * point throughout, so the springs' own search is skipped (its guard) and this times the analysis alone.
     */
    @Test
    void aCrushedOrCrumpledSheetCostsBoundedTime() {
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
        long flatNs = analysisTime(self, flat, invM, point);
        long pointNs = analysisTime(self, point, invM, point);
        int pointHits = self.intersections().intersectionCount();
        long ballNs = analysisTime(self, ball, invM, point);
        ClothSelfIntersection analysis = self.intersections();
        System.out.printf(
                "[cloth] self intersections, 41x61 sheet: %d us flat, %d us crushed to a point (%d crossings),"
                        + " %d us crumpled (%d crossings, %d contours)%n",
                flatNs / 1000,
                pointNs / 1000,
                pointHits,
                ballNs / 1000,
                analysis.intersectionCount(),
                analysis.contourCount());
        assertEquals(0, pointHits, "no edge of a point crosses anything");
        assertTrue(pointNs < 3 * flatNs + 200_000, "crushed " + pointNs + " ns against " + flatNs + " flat");
        assertTrue(ballNs < 50_000_000L, "crumpled: " + ballNs / 1000 + " us");
    }

    private static long analysisTime(ClothSelfCollision self, float[] x, float[] invM, float[] animation) {
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 4; round++) {
            long start = System.nanoTime();
            self.findContacts(x, invM, animation, 0.02f, true);
            best = Math.min(best, System.nanoTime() - start);
        }
        return best;
    }
}
