package com.lowdragmc.entitystudio.core.movement.sweep;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.movement.MovementUtils;
import java.util.Random;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * <b>A turned box swept against the blocks</b> (doc 43, R9.4) — where it first touches, which way
 * the surface faces, and which way is out when it starts inside.
 */
class BoxCastTest {

    private static final double EPS = 1e-9;

    /** A player-sized box standing along {@code up}, its feet at the origin. */
    private static OrientedBox body(Vector3f up) {
        Quaternionf frame = MovementUtils.worldToGravity(new Vector3f(up).normalize(), new Quaternionf());
        return new OrientedBox().standing(0, 0, 0, frame, 0.3, 0.9);
    }

    private static OrientedBox upright() {
        return body(new Vector3f(0f, 1f, 0f));
    }

    /** ⭐ Straight down onto a floor: touches after the gap, and the floor faces up. */
    @Test
    void fallingOntoAFloor() {
        SweepHit hit = new SweepHit();
        // floor block top at y = -0.5; the feet are at 0, so the gap is half a block
        assertTrue(BoxCast.cast(upright(), 0, -1, 0, -1, -1.5, -1, 1, -0.5, 1, hit));
        assertFalse(hit.startPenetrating);
        assertEquals(0.5, hit.time, 1e-6);
        assertEquals(1.0, hit.ny, EPS);
        assertEquals(0.0, hit.nx, EPS);
    }

    /**
     * ⭐ A sweep stops where the faces meet, not a skin into what it met: a body comes to rest where
     * its sweep stopped, and resting inside what it landed on made its next move start inside it —
     * see {@code OrientedMoverTest.aBodyThatLandedLeavesTheFloorFreely}.
     */
    @Test
    void aSweepStopsWhereTheFacesMeet() {
        SweepHit hit = new SweepHit();
        assertTrue(BoxCast.cast(upright(), 0, -1, 0, -1, -1.5, -1, 1, -0.5, 1, hit));
        assertEquals(0.5, hit.time, 1e-12);
        assertTrue(BoxCast.cast(body(new Vector3f(1f, 0f, 0f)), -1, 0, 0, -1.25, -1, -1, -0.25, 1, 1, hit));
        assertEquals(0.25, hit.time, 1e-12);
    }

    /**
     * No deeper than the skin is touching, whichever way the box then goes: leaving and sliding meet
     * nothing, and only closing is a touch — at once, and not from inside.
     */
    @Test
    void touchingIsNotInsideWhicheverWayItMoves() {
        SweepHit hit = new SweepHit();
        for (double sunk : new double[] {0.0, BoxCast.SKIN * 0.5}) {
            OrientedBox box = upright().offset(0, -sunk, 0);
            assertFalse(BoxCast.cast(box, 0, 0.4, 0, -5, -1, -5, 5, 0, 5, hit), sunk + ": leaving");
            assertFalse(BoxCast.cast(box, 0.4, 0, 0.1, -5, -1, -5, 5, 0, 5, hit), sunk + ": sliding");
            assertFalse(BoxCast.cast(box, 0.4, 0.01, 0, -5, -1, -5, 5, 0, 5, hit), sunk + ": sliding off");
            assertTrue(BoxCast.cast(box, 0.4, -0.01, 0, -5, -1, -5, 5, 0, 5, hit), sunk + ": closing");
            assertFalse(hit.startPenetrating, sunk + ": from outside");
            assertEquals(0.0, hit.time, 1e-12, sunk + ": at once");
            assertEquals(1.0, hit.ny, EPS, sunk + ": the floor's face");
        }
        // and deeper than the skin is inside
        assertTrue(BoxCast.cast(upright().offset(0, -BoxCast.SKIN * 3, 0), 0, 0.4, 0, -5, -1, -5, 5, 0, 5, hit));
        assertTrue(hit.startPenetrating);
    }

    /** A box standing on a floor slides along it — touching is not overlapping. */
    @Test
    void standingOnAFloorSlidesAlongIt() {
        SweepHit hit = new SweepHit();
        assertFalse(BoxCast.cast(upright(), 0.5, 0, 0.2, -5, -1, -5, 5, 0, 5, hit));
        // and lifting off it is no contact either
        assertFalse(BoxCast.cast(upright(), 0, 0.3, 0, -5, -1, -5, 5, 0, 5, hit));
        // but pressing into it is, at once
        assertTrue(BoxCast.cast(upright(), 0.3, -0.1, 0, -5, -1, -5, 5, 0, 5, hit));
        assertFalse(hit.startPenetrating);
        assertTrue(hit.time < 1e-5, "at once: " + hit.time);
        assertEquals(1.0, hit.ny, EPS);
    }

    /** Into a wall: stopped at the gap, the wall facing back. */
    @Test
    void walkingIntoAWall() {
        SweepHit hit = new SweepHit();
        // wall face at x = 1.3; the box's side is at x = 0.3, so a whole block away
        assertTrue(BoxCast.cast(upright(), 2, 0, 0, 1.3, 0, -1, 2.3, 2, 1, hit));
        assertEquals(0.5, hit.time, 1e-6);
        assertEquals(-1.0, hit.nx, EPS);
    }

    /**
     * ⭐ Standing on the +x wall, the box's height runs along x: it reaches 1.8 along x, not along y,
     * and falls toward -x onto the wall's face.
     */
    @Test
    void aBodyOnAWallIsTallAlongItsUp() {
        OrientedBox box = body(new Vector3f(1f, 0f, 0f));
        assertEquals(0.9, box.reach(0), EPS, "half its height along x");
        assertEquals(0.3, box.reach(1), EPS, "half its width along y");
        assertEquals(0.9, box.x, EPS, "centred up the wall from its feet");

        SweepHit hit = new SweepHit();
        // the wall's face at x = -0.25: the feet are a quarter of a block off it
        assertTrue(BoxCast.cast(box, -1, 0, 0, -1.25, -1, -1, -0.25, 1, 1, hit));
        assertEquals(0.25, hit.time, 1e-6);
        assertEquals(1.0, hit.nx, EPS, "the wall faces the body's up");
    }

    /** Already inside: which way is out, and how far — the least overlap. */
    @Test
    void startingInsideIsPushedOutTheShortWay() {
        SweepHit hit = new SweepHit();
        // sunk a tenth of a block into the floor
        assertTrue(BoxCast.cast(upright(), 0.2, 0, 0, -5, -1, -5, 5, 0.1, 5, hit));
        assertTrue(hit.startPenetrating);
        assertEquals(1.0, hit.ny, EPS);
        assertEquals(0.1, hit.depth, 1e-6);

        // and once pushed out that far, it is touching and no more
        OrientedBox out = upright().offset(0, hit.depth, 0);
        assertFalse(BoxCast.cast(out, 0.2, 0, 0, -5, -1, -5, 5, 0.1, 5, hit));
    }

    /**
     * ⭐⭐ A box turned by any frame, swept any way, against any block: the reported touch is the
     * first moment the two overlap — checked against an independent separating-axis test sampled
     * along the sweep.
     */
    @Test
    void theFirstTouchIsTheFirstOverlap() {
        Random random = new Random(20260924L);
        SweepHit hit = new SweepHit();
        int hits = 0;
        int starts = 0;
        for (int round = 0; round < 4000; round++) {
            Vector3f up =
                    new Vector3f(random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1);
            if (up.lengthSquared() < 1e-3f) {
                continue;
            }
            OrientedBox box = body(up);
            double dx = random.nextDouble() * 6 - 3;
            double dy = random.nextDouble() * 6 - 3;
            double dz = random.nextDouble() * 6 - 3;
            double minX = random.nextDouble() * 6 - 3;
            double minY = random.nextDouble() * 6 - 3;
            double minZ = random.nextDouble() * 6 - 3;
            double maxX = minX + 0.2 + random.nextDouble();
            double maxY = minY + 0.2 + random.nextDouble();
            double maxZ = minZ + 0.2 + random.nextDouble();

            boolean touched = BoxCast.cast(box, dx, dy, dz, minX, minY, minZ, maxX, maxY, maxZ, hit);
            double firstOverlap = -1;
            for (int step = 0; step <= 2000; step++) {
                double t = step / 2000.0;
                if (overlaps(box, t * dx, t * dy, t * dz, minX, minY, minZ, maxX, maxY, maxZ)) {
                    firstOverlap = t;
                    break;
                }
            }
            if (firstOverlap < 0) {
                // never overlapping at any sample: at most a graze between samples
                if (touched && !hit.startPenetrating) {
                    assertTrue(hit.time < 1.0, "a touch inside the sweep");
                }
                continue;
            }
            assertTrue(touched, "round " + round + " overlaps at " + firstOverlap + " and was missed");
            if (firstOverlap == 0.0) {
                assertTrue(hit.startPenetrating, "round " + round + " starts inside");
                starts++;
                continue;
            }
            hits++;
            assertFalse(hit.startPenetrating, "round " + round);
            assertTrue(
                    hit.time <= firstOverlap + 1e-9 && hit.time >= firstOverlap - 1.0 / 2000 - 1e-9,
                    "round " + round + ": touched at " + hit.time + ", first overlap sampled at " + firstOverlap);
            // and a hair before the touch they are apart
            double before = Math.max(0, hit.time - 1e-6);
            assertFalse(
                    overlaps(box, before * dx, before * dy, before * dz, minX, minY, minZ, maxX, maxY, maxZ),
                    "round " + round + ": apart just before the touch");
            // the normal points from the block toward the box, against the motion
            assertTrue(hit.nx * dx + hit.ny * dy + hit.nz * dz <= 1e-9, "round " + round + ": facing the motion");
        }
        // 220 touches and 97 starts inside, on this seed
        assertTrue(hits > 150 && starts > 50, "the random cases reached both kinds: " + hits + " / " + starts);
    }

    /**
     * An independent static test: the fifteen axes again, written out without the time machinery,
     * with touching counted as apart.
     */
    private static boolean overlaps(
            OrientedBox box,
            double ox,
            double oy,
            double oz,
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ) {
        double cx = (minX + maxX) / 2 - (box.x + ox);
        double cy = (minY + maxY) / 2 - (box.y + oy);
        double cz = (minZ + maxZ) / 2 - (box.z + oz);
        double[] h = {(maxX - minX) / 2, (maxY - minY) / 2, (maxZ - minZ) / 2};
        double[][] axes = new double[15][];
        double[] a = box.axes;
        axes[0] = new double[] {1, 0, 0};
        axes[1] = new double[] {0, 1, 0};
        axes[2] = new double[] {0, 0, 1};
        for (int i = 0; i < 3; i++) {
            axes[3 + i] = new double[] {a[i * 3], a[i * 3 + 1], a[i * 3 + 2]};
        }
        int n = 6;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                double[] e = axes[j];
                double[] f = axes[3 + i];
                double[] c = {f[1] * e[2] - f[2] * e[1], f[2] * e[0] - f[0] * e[2], f[0] * e[1] - f[1] * e[0]};
                double length = Math.sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]);
                if (length > 1e-6) {
                    axes[n++] = new double[] {c[0] / length, c[1] / length, c[2] / length};
                }
            }
        }
        double[] extents = {box.e0, box.e1, box.e2};
        for (int k = 0; k < n; k++) {
            double[] l = axes[k];
            double reachA = 0;
            for (int i = 0; i < 3; i++) {
                reachA += extents[i] * Math.abs(a[i * 3] * l[0] + a[i * 3 + 1] * l[1] + a[i * 3 + 2] * l[2]);
            }
            double reachB = h[0] * Math.abs(l[0]) + h[1] * Math.abs(l[1]) + h[2] * Math.abs(l[2]);
            double gap = Math.abs(cx * l[0] + cy * l[1] + cz * l[2]);
            if (gap >= reachA + reachB - BoxCast.SKIN) {
                return false;
            }
        }
        return true;
    }
}
