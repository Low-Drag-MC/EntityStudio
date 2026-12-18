package com.lowdragmc.entitystudio.runtime.collision;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.collision.TriangleTree;
import java.util.Random;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/**
 * A blast's cover keeps only what may stand between the struck body's points and the blast's middle (doc 83 §14.8):
 * the hull of a box and a point, against a box. It is the union of the box shrunk toward the point, so it is checked
 * against that slice by slice, and against the segments themselves.
 */
class LineOfSightTest {

    @Test
    void aBoxMayStandBetweenExactlyWhenSomeSliceOfTheHullMeetsIt() {
        Random random = new Random(83_148L);
        int kept = 0, trials = 4000;
        for (int i = 0; i < trials; i++) {
            AABB from = box(random, 3, 0.2, 3);
            Vec3 apex = new Vec3(span(random, 6), span(random, 6), span(random, 6));
            // about a point of some segment, near enough to be kept or not
            double s = random.nextDouble();
            Vec3 on = apex.add(new Vec3(
                            from.minX + random.nextDouble() * from.getXsize(),
                            from.minY + random.nextDouble() * from.getYsize(),
                            from.minZ + random.nextDouble() * from.getZsize())
                    .subtract(apex)
                    .scale(s));
            AABB piece = box(random, 1.5, 0.05, 0.6).move(on);
            boolean may = LineOfSight.mayStandBetween(
                    from, apex, piece.minX, piece.minY, piece.minZ, piece.maxX, piece.maxY, piece.maxZ);
            String what = "trial " + i + ": " + from + " to " + apex + ", " + piece;
            assertTrue(!may || anySlice(from, apex, piece.inflate(1.0E-2)), what + " kept, no slice near it");
            assertTrue(!anySlice(from, apex, piece) || may, what + " dropped, a slice meets it");
            assertTrue(!anySegment(from, apex, piece) || may, what + " dropped, a segment meets it");
            kept += may ? 1 : 0;
        }
        assertTrue(kept > trials / 10 && kept < trials * 8 / 10, "kept " + kept + " of " + trials);
    }

    @Test
    void theApexInsideTheBoxOrOnItsFaceKeepsWhatTouchesIt() {
        AABB from = new AABB(0, 0, 0, 1, 2, 1);
        assertTrue(LineOfSight.mayStandBetween(from, new Vec3(0.5, 1, 0.5), 0.4, 0.9, 0.4, 0.6, 1.1, 0.6));
        assertTrue(LineOfSight.mayStandBetween(from, new Vec3(3, 1, 0.5), 2.99, 0.99, 0.49, 3.01, 1.01, 0.51));
        assertTrue(!LineOfSight.mayStandBetween(from, new Vec3(3, 1, 0.5), 3.01, 0.99, 0.49, 3.02, 1.01, 0.51));
        // on the line from the box's corner out to the apex; touching the hull's side at t = 0.25; a little off it
        Vec3 apex = new Vec3(3, 4, 3);
        assertTrue(LineOfSight.mayStandBetween(from, apex, 2, 3, 2, 2, 3, 2));
        assertTrue(LineOfSight.mayStandBetween(from, apex, 2.5, 3, 2.25, 2.5, 3, 2.25));
        assertTrue(!LineOfSight.mayStandBetween(from, apex, 2.5, 3, 2.2, 2.5, 3, 2.2));
    }

    private static boolean anySlice(AABB from, Vec3 apex, AABB piece) {
        for (int step = 0; step <= 4000; step++) {
            double t = step / 4000.0;
            AABB slice = new AABB(
                    apex.x + t * (from.minX - apex.x),
                    apex.y + t * (from.minY - apex.y),
                    apex.z + t * (from.minZ - apex.z),
                    apex.x + t * (from.maxX - apex.x),
                    apex.y + t * (from.maxY - apex.y),
                    apex.z + t * (from.maxZ - apex.z));
            if (slice.minX <= piece.maxX
                    && slice.maxX >= piece.minX
                    && slice.minY <= piece.maxY
                    && slice.maxY >= piece.minY
                    && slice.minZ <= piece.maxZ
                    && slice.maxZ >= piece.minZ) {
                return true;
            }
        }
        return false;
    }

    private static boolean anySegment(AABB from, Vec3 apex, AABB piece) {
        int n = 10;
        for (int i = 0; i <= n; i++) {
            for (int j = 0; j <= n; j++) {
                for (int k = 0; k <= n; k++) {
                    double x = from.minX + from.getXsize() * i / n;
                    double y = from.minY + from.getYsize() * j / n;
                    double z = from.minZ + from.getZsize() * k / n;
                    double met = TriangleTree.entersBox(
                            piece.minX,
                            piece.minY,
                            piece.minZ,
                            piece.maxX,
                            piece.maxY,
                            piece.maxZ,
                            x,
                            y,
                            z,
                            apex.x - x,
                            apex.y - y,
                            apex.z - z,
                            1);
                    if (met >= 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static AABB box(Random random, double around, double least, double most) {
        double x = span(random, around), y = span(random, around), z = span(random, around);
        double hx = least + random.nextDouble() * (most - least);
        double hy = least + random.nextDouble() * (most - least);
        double hz = least + random.nextDouble() * (most - least);
        return new AABB(x - hx, y - hy, z - hz, x + hx, y + hy, z + hz);
    }

    private static double span(Random random, double around) {
        return (random.nextDouble() * 2 - 1) * around;
    }
}
