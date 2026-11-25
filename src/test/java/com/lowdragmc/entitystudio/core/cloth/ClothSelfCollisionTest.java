package com.lowdragmc.entitystudio.core.cloth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.junit.jupiter.api.Test;

/**
 * Self collision against what UE's two kinds promise: two layers laid too close are pushed to twice the thickness apart
 * (and left as they were without it), layers the animation itself lays that close are left alone, the spheres keep
 * their points a diameter apart; and the build's two tables — the five-ring neighbours and the thinned sphere points —
 * against sets worked out here.
 */
class ClothSelfCollisionTest {

    private static final float FRAME = 1 / 60f;
    private static final int COLS = 6, ROWS = 6;

    /**
     * Two horizontal sheets of {@code COLS × ROWS}, one metre square, one at y = 0 and one {@code gap} above it, in one
     * submesh: the lower one's particles first. Not joined, so no particle is near another on the cloth.
     */
    private static Mesh layers(float gap) {
        SubMesh lower = ClothFixtures.sheet(COLS, ROWS, 1, 1, true, 0);
        SubMesh upper = ClothFixtures.sheet(COLS, ROWS, 1, 1, true, gap);
        int count = COLS * ROWS;
        float[] positions = concat(lower.positions(), upper.positions());
        float[] normals = concat(lower.normals(), upper.normals());
        float[] uv = new float[4 * count];
        byte[] joints = new byte[8 * count];
        float[] weights = concat(lower.weights(), upper.weights());
        int[] a = lower.indices(), b = upper.indices();
        int[] indices = new int[a.length + b.length];
        System.arraycopy(a, 0, indices, 0, a.length);
        for (int i = 0; i < b.length; i++) {
            indices[a.length + i] = b[i] + count;
        }
        return ClothFixtures.mesh(new SubMesh(0, positions, normals, uv, null, joints, weights, indices));
    }

    private static float[] concat(float[] a, float[] b) {
        float[] out = new float[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /**
     * Free particles, nothing between them but self collision: no material, air, gravity or friction — and every
     * velocity damped away each frame, so a particle moves only as far as the collision puts it and a gap measured is
     * the gap the collision left, not one still opening.
     */
    private static ClothSimulation simulation(Mesh mesh, boolean triangles, boolean spheres) {
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        ClothFixtures.noMaterial(asset.config);
        ClothFixtures.noAir(asset.config);
        asset.config.damping = 1;
        asset.config.useSelfCollisions = triangles;
        asset.config.useSelfCollisionSpheres = spheres;
        asset.config.selfCollisionSphereRadius = 0.05f;
        return new ClothSimulation(ClothBuild.of(asset, mesh, null));
    }

    /** After the first (reset) frame: the upper sheet laid {@code gap} over the lower one, still. */
    private static void layUpperAt(ClothSimulation simulation, float gap) {
        int count = COLS * ROWS;
        for (int i = count; i < 2 * count; i++) {
            simulation.x[3 * i + 1] = gap;
            simulation.p[3 * i + 1] = gap;
        }
        java.util.Arrays.fill(simulation.v, 0);
    }

    /** The least height of the upper sheet's particle over the lower one's beneath it, column by column. */
    private static float leastGap(ClothSimulation simulation) {
        int count = COLS * ROWS;
        float[] x = simulation.positions();
        float least = Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            least = Math.min(least, x[3 * (i + count) + 1] - x[3 * i + 1]);
        }
        return least;
    }

    private static void run(ClothSimulation simulation, int frames) {
        ClothFixtures.Rig rig = new ClothFixtures.Rig();
        rig.gravity.zero();
        for (int frame = 0; frame < frames; frame++) {
            rig.step(simulation, FRAME);
        }
    }

    @Test
    void twoLayersLaidTooCloseArePushedToTwiceTheThickness() {
        // in the animation the sheets are 0.3 apart; put the upper one 0.01 over the lower
        ClothSimulation on = simulation(layers(0.3f), true, false);
        run(on, 1);
        layUpperAt(on, 0.01f);
        run(on, 20);
        float thickness = on.config().selfCollisionThickness;
        assertEquals(0.02f, thickness, 0, "UE's 2 cm");
        assertEquals(2 * thickness, leastGap(on), 2e-3f, "pushed apart to twice the thickness");
        assertTrue(ClothFixtures.finite(on.positions()));

        ClothSimulation off = simulation(layers(0.3f), false, false);
        run(off, 1);
        layUpperAt(off, 0.01f);
        run(off, 20);
        assertEquals(0.01f, leastGap(off), 1e-4f, "without self collision nothing moves them");
    }

    @Test
    void layersTheAnimationLaysThatCloseAreLeftAlone() {
        // the sheets are 0.01 apart in the mesh itself: a lining, not one layer fallen through the other
        ClothSimulation simulation = simulation(layers(0.01f), true, false);
        run(simulation, 20);
        assertEquals(0.01f, leastGap(simulation), 1e-4f, "left where the animation has them");
    }

    @Test
    void spheresKeepTheirPointsADiameterApart() {
        ClothSimulation on = simulation(layers(0.3f), false, true);
        assertEquals(2 * COLS * ROWS, on.build().selfCollisionSpheres().length, "0.2 apart, every point a sphere");
        run(on, 1);
        layUpperAt(on, 0.02f);
        run(on, 20);
        assertEquals(2 * 0.05f, leastGap(on), 2e-3f, "pushed a diameter apart");

        ClothSimulation off = simulation(layers(0.3f), false, false);
        run(off, 1);
        layUpperAt(off, 0.02f);
        run(off, 20);
        assertEquals(0.02f, leastGap(off), 1e-4f);
    }

    /** With both switches on, UE runs only the triangles (ChaosClothConstraints.cpp:511-556). */
    @Test
    void trianglesWinOverSpheres() {
        ClothSimulation both = simulation(layers(0.3f), true, true);
        assertEquals(null, both.build().selfCollisionSpheres());
        run(both, 1);
        layUpperAt(both, 0.01f);
        run(both, 20);
        float gap = leastGap(both);
        assertEquals(0.04f, gap, 2e-3f, "the triangles' 0.04, not the spheres' 0.1");
    }

    /**
     * A strip of triangles {@code (i, i+1, i+2)}: particle i is joined to i ± 1 and i ± 2, so j is {@code ceil(j / 2)}
     * edges from 0 and within five rings for j up to 10.
     */
    @Test
    void theNeighboursAreThoseWithinFiveEdges() {
        int n = 16;
        int[] triangles = new int[3 * (n - 2)];
        for (int i = 0; i + 2 < n; i++) {
            triangles[3 * i] = i;
            triangles[3 * i + 1] = i + 1;
            triangles[3 * i + 2] = i + 2;
        }
        int[][] rings = ClothBuild.rings(triangles, n, ClothBuild.SELF_COLLISION_RINGS);
        int[] start = rings[0], all = rings[1];
        int[] of0 = java.util.Arrays.copyOfRange(all, start[0], start[1]);
        assertArrayEquals(new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10}, of0);
        int[] of8 = java.util.Arrays.copyOfRange(all, start[8], start[9]);
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 6, 7, 9, 10, 11, 12, 13, 14, 15}, of8);
    }

    // ---- what a search costs -----------------------------------------------------------------------------

    private static final int WIDE = 41, LONG = 61;

    /** A flat 41 × 61 sheet two blocks by three, 5 cm between points; self collision of the kind asked for. */
    private static ClothSelfCollision bigSheet(boolean triangles, ClothBuild[] built) {
        Mesh mesh = ClothFixtures.mesh(ClothFixtures.sheet(WIDE, LONG, 2, 3, true, 0));
        ClothAsset asset = ClothFixtures.allFree(mesh, 5);
        asset.config.useSelfCollisions = triangles;
        asset.config.useSelfCollisionSpheres = !triangles;
        built[0] = ClothBuild.of(asset, mesh, null);
        return new ClothSelfCollision(built[0]);
    }

    /** The sheet's points where it was modelled: the weld keeps a sheet's vertex order, so particle i is vertex i. */
    private static float[] restOf(ClothBuild build) {
        assertEquals(WIDE * LONG, build.particleCount);
        return ClothFixtures.sheet(WIDE, LONG, 2, 3, true, 0).positions().clone();
    }

    private static float[] ones(int n) {
        float[] invM = new float[n];
        java.util.Arrays.fill(invM, 1);
        return invM;
    }

    /** Nanoseconds a triangle search takes on {@code x}, the least of a few rounds. */
    private static long searchTime(ClothSelfCollision self, float[] x, float[] invM, float[] animation) {
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 6; round++) {
            long start = System.nanoTime();
            for (int i = 0; i < 4; i++) {
                self.findContacts(x, invM, animation, 0.02f);
            }
            best = Math.min(best, (System.nanoTime() - start) / 4);
        }
        return best;
    }

    /**
     * One point pulled two blocks off the sheet stretches its six triangles two blocks long. The search must not slow
     * to what a grid sized by those few costs: every other triangle stays in cells its own size (UE's hierarchical hash).
     */
    @Test
    void oneStretchedTriangleCostsAboutWhatTheSheetDoes() {
        ClothBuild[] built = new ClothBuild[1];
        ClothSelfCollision self = bigSheet(true, built);
        float[] rest = restOf(built[0]);
        float[] invM = ones(rest.length / 3);
        float[] pulled = rest.clone();
        pulled[3 * (30 * WIDE + 20) + 1] += 2;
        long sheet = searchTime(self, rest, invM, rest);
        long stretched = searchTime(self, pulled, invM, rest);
        System.out.printf(
                "[cloth] self collision search, 41x61 sheet: %d us flat, %d us with one point pulled 2 blocks off%n",
                sheet / 1000, stretched / 1000);
        assertTrue(stretched < 3 * sheet + 200_000, "stretched " + stretched + " ns against " + sheet + " ns flat");
        self.findContacts(rest, invM, rest, 0.02f);
        long flatVisits = self.visited();
        self.findContacts(pulled, invM, rest, 0.02f);
        assertTrue(
                self.visited() < flatVisits * 3 / 2,
                "entries looked at: " + self.visited() + " stretched, " + flatVisits + " flat");
    }

    /**
     * A cloth collapsed to a point — a part hidden by scaling its bones to 0, the animation and so the cloth reset onto
     * that point: every point is within reach of every triangle and every sphere of every other. Neither kind may cost
     * more than a small multiple of the spread-out sheet, nor keep a pair list of every pair.
     */
    @Test
    void aCollapsedClothCostsBoundedTimeAndMemory() {
        ClothBuild[] built = new ClothBuild[1];
        ClothSelfCollision triangles = bigSheet(true, built);
        float[] rest = restOf(built[0]);
        int n = rest.length / 3;
        float[] invM = ones(n);
        float[] point = new float[3 * n];
        long sheet = searchTime(triangles, rest, invM, rest);
        long collapsed = searchTime(triangles, point, invM, point);
        System.out.printf(
                "[cloth] self collision search, 41x61 sheet: %d us flat, %d us collapsed to a point%n",
                sheet / 1000, collapsed / 1000);
        assertTrue(collapsed < 3 * sheet + 200_000, "collapsed " + collapsed + " ns against " + sheet + " ns flat");
        // crushed to a point while the animation is spread out again (the frame a hidden part shows): each point looks
        // at a bounded number of triangles
        long crushedTime = searchTime(triangles, point, invM, rest);
        long crushed = triangles.visited();
        triangles.findContacts(rest, invM, rest, 0.02f);
        System.out.printf(
                "[cloth] self collision search, 41x61 sheet: %d entries looked at flat (%d a point), %d crushed"
                        + " (%d us)%n",
                triangles.visited(), triangles.visited() / n, crushed, crushedTime / 1000);
        assertTrue(triangles.visited() < 200L * n, "flat: " + triangles.visited() + " entries");
        assertTrue(crushed <= (long) ClothSelfCollision.VISITS_PER_POINT * n, "crushed: " + crushed + " entries");

        ClothSelfCollision spheres = bigSheet(false, built);
        assertTrue(spheres.hasSpheres());
        spheres.findPairs(rest, invM, rest, 0.005f, 1);
        int spreadPairs = spheres.pairCount();
        com.sun.management.ThreadMXBean threads =
                java.lang.management.ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean t
                        ? t
                        : null;
        long id = Thread.currentThread().threadId();
        for (float[] animation : new float[][] {point, rest}) {
            long before = threads == null ? 0 : threads.getThreadAllocatedBytes(id);
            long start = System.nanoTime();
            spheres.findPairs(point, invM, animation, 0.005f, 1);
            long took = System.nanoTime() - start;
            long allocated = threads == null ? 0 : threads.getThreadAllocatedBytes(id) - before;
            String what = animation == point ? "collapsed" : "crushed, the animation spread";
            System.out.printf(
                    "[cloth] sphere pairs, 41x61 sheet: %d spread out, %d %s (%d us, %d bytes)%n",
                    spreadPairs, spheres.pairCount(), what, took / 1000, allocated);
            int most = ClothSelfCollision.PAIRS_PER_SPHERE * spheres.sphereCount();
            assertTrue(spheres.pairCount() <= most, what + ": " + spheres.pairCount() + " pairs");
            // the pair list grows by doubling to its cap at most: two int arrays, each copy at most the cap
            assertTrue(allocated < 16L * most + 64 * 1024, what + ": the search allocated " + allocated + " bytes");
            assertTrue(took < 50_000_000L, what + ": the search took " + took / 1000 + " us");
        }
    }

    /** Points on a line 0.1 apart and a culling radius of 0.06: every other one, the earlier first, as UE picks. */
    @Test
    void theSpheresAreThinnedGreedilyByTwoRadii() {
        float[] positions = new float[30];
        boolean[] free = new boolean[10];
        for (int i = 0; i < 10; i++) {
            positions[3 * i] = 0.1f * i;
            free[i] = true;
        }
        assertArrayEquals(new int[] {0, 2, 4, 6, 8}, ClothBuild.sphereParticles(positions, free, 0.06f));
        free[0] = false; // pinned: no sphere, and nothing culled by it
        assertArrayEquals(new int[] {1, 3, 5, 7, 9}, ClothBuild.sphereParticles(positions, free, 0.06f));
        assertArrayEquals(new int[] {1, 2, 3, 4, 5, 6, 7, 8, 9}, ClothBuild.sphereParticles(positions, free, 0.04f));
    }
}
