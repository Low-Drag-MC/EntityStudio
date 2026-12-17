package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/**
 * A big mesh's tree, for the crosshair's outline and a blast's rays: built once, off the asking thread, and kept with the
 * mesh.
 */
class TriangleTreeTest {

    @Test
    void aTreeIsBuiltOnceAndKeptWithItsMesh() {
        CollisionMesh mesh = quad();
        AtomicInteger runs = new AtomicInteger();
        Executor direct = task -> {
            runs.incrementAndGet();
            task.run();
        };
        TriangleTree tree = TriangleTree.ready(mesh, direct);
        assertNotNull(tree);
        assertSame(tree, TriangleTree.ready(mesh, direct));
        assertEquals(1, runs.get(), "built once");
        List<Integer> found = new ArrayList<>();
        tree.query(-1, -1, -1, 2, 1, 2, found::add);
        assertEquals(List.of(0, 1), found.stream().sorted().toList(), "of this mesh's triangles");
        assertNotNull(TriangleTree.ready(quad(), direct), "another mesh, its own");
        assertEquals(2, runs.get());
    }

    @Test
    void untilItIsBuiltThereIsNone() {
        CollisionMesh mesh = quad();
        List<Runnable> waiting = new ArrayList<>();
        assertNull(TriangleTree.ready(mesh, waiting::add));
        assertNull(TriangleTree.ready(mesh, waiting::add));
        assertEquals(1, waiting.size(), "asked for once while it is being built");
        waiting.get(0).run();
        assertNotNull(TriangleTree.ready(mesh, waiting::add));
        assertEquals(1, waiting.size());
    }

    @Test
    void anExecutorThatWillNotTakeItLeavesNoneForGood() {
        CollisionMesh mesh = quad();
        assertNull(TriangleTree.ready(mesh, task -> {
            throw new RejectedExecutionException("shut down");
        }));
        AtomicInteger runs = new AtomicInteger();
        assertNull(
                TriangleTree.ready(mesh, task -> {
                    runs.incrementAndGet();
                    task.run();
                }),
                "not asked for again");
        assertEquals(0, runs.get());
    }

    @Test
    void aRayMeetsATriangleFromItsFrontOnlyUnlessBothSides() {
        TriangleTree tree = TriangleTree.of(quad()); // facing +y
        assertTrue(tree.ray(0.5, 1, 0.5, 0, -2, 0, 1, false), "from above: its front");
        assertFalse(tree.ray(0.5, -1, 0.5, 0, 2, 0, 1, false), "from below: its back");
        assertTrue(tree.ray(0.5, -1, 0.5, 0, 2, 0, 1, true));
    }

    @Test
    void aRayMeetsOnlyAfterItsStartAndBeforeWhereItIsCut() {
        TriangleTree tree = TriangleTree.of(quad());
        assertFalse(tree.ray(0.5, 1, 0.5, 0, -2, 0, 0.5, false), "met at half: not before half");
        assertTrue(tree.ray(0.5, 1, 0.5, 0, -2, 0, 0.5001, false));
        assertFalse(tree.ray(0.5, 0, 0.5, 0, -1, 0, 1, true), "starting on it");
        assertFalse(tree.ray(1.5, 1, 0.5, 0, -2, 0, 1, true), "beside it");
        assertTrue(tree.ray(1, 1, 1, 0, -2, 0, 1, false), "on its corner");
    }

    @Test
    void aRayAgreesWithEveryTriangleAskedInTurn() {
        Random random = new Random(83_144L);
        int[] seen = new int[3]; // met from the front, met only from the back, missed
        for (int round = 0; round < 24; round++) {
            // every other one a floor of many triangles, every box of its tree flat
            CollisionMesh mesh = round % 2 == 0 ? scattered(random, 40 + random.nextInt(500)) : floor(4 + round);
            TriangleTree tree = TriangleTree.of(mesh);
            for (int i = 0; i < 2000; i++) {
                double ox = random.nextDouble() * 6 - 1, oy = random.nextDouble() * 6 - 1;
                double oz = random.nextDouble() * 6 - 1;
                double dx = random.nextDouble() * 12 - 6, dy = random.nextDouble() * 12 - 6;
                double dz = random.nextDouble() * 12 - 6;
                double before = random.nextDouble();
                boolean front = everyTriangle(mesh, ox, oy, oz, dx, dy, dz, before, false);
                boolean either = everyTriangle(mesh, ox, oy, oz, dx, dy, dz, before, true);
                assertEquals(front, tree.ray(ox, oy, oz, dx, dy, dz, before, false), "one-sided, ray " + i);
                assertEquals(either, tree.ray(ox, oy, oz, dx, dy, dz, before, true), "two-sided, ray " + i);
                seen[front ? 0 : either ? 1 : 2]++;
            }
        }
        assertTrue(seen[0] > 1000 && seen[1] > 1000 && seen[2] > 1000, "each case met: " + Arrays.toString(seen));
    }

    /** The plane's crossing, then whether it is inside all three edges: no tree, and not the tree's arithmetic. */
    private static boolean everyTriangle(
            CollisionMesh mesh,
            double ox,
            double oy,
            double oz,
            double dx,
            double dy,
            double dz,
            double before,
            boolean bothSides) {
        float[] p = mesh.positions();
        int[] tri = mesh.indices();
        for (int t = 0; t < tri.length; t += 3) {
            Vector3d a = corner(p, tri[t]), b = corner(p, tri[t + 1]), c = corner(p, tri[t + 2]);
            Vector3d n = new Vector3d(b).sub(a).cross(new Vector3d(c).sub(a));
            Vector3d d = new Vector3d(dx, dy, dz);
            double towards = n.dot(d);
            if (towards == 0 || (!bothSides && towards > 0)) {
                continue;
            }
            double along = n.dot(new Vector3d(a).sub(ox, oy, oz)) / towards;
            if (!(along > 0 && along < before)) {
                continue;
            }
            Vector3d at = new Vector3d(ox, oy, oz).fma(along, d);
            if (inside(a, b, at, n) && inside(b, c, at, n) && inside(c, a, at, n)) {
                return true;
            }
        }
        return false;
    }

    private static boolean inside(Vector3d from, Vector3d to, Vector3d at, Vector3d n) {
        return new Vector3d(to).sub(from).cross(new Vector3d(at).sub(from)).dot(n) >= 0;
    }

    private static Vector3d corner(float[] p, int v) {
        return new Vector3d(p[v * 3], p[v * 3 + 1], p[v * 3 + 2]);
    }

    private static CollisionMesh scattered(Random random, int triangles) {
        float[] p = new float[triangles * 9];
        int[] tri = new int[triangles * 3];
        for (int t = 0; t < triangles; t++) {
            float x = random.nextFloat() * 4, y = random.nextFloat() * 4, z = random.nextFloat() * 4;
            for (int k = 0; k < 3; k++) {
                p[t * 9 + k * 3] = x + random.nextFloat() - 0.5f;
                p[t * 9 + k * 3 + 1] = y + random.nextFloat() - 0.5f;
                p[t * 9 + k * 3 + 2] = z + random.nextFloat() - 0.5f;
                tri[t * 3 + k] = t * 3 + k;
            }
        }
        return mesh(p, tri);
    }

    /** {@code cells} by {@code cells} squares at y 2 across 0 to 4, facing up. */
    private static CollisionMesh floor(int cells) {
        int side = cells + 1;
        float[] p = new float[side * side * 3];
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                int v = (i * side + j) * 3;
                p[v] = 4f * i / cells;
                p[v + 1] = 2;
                p[v + 2] = 4f * j / cells;
            }
        }
        int[] tri = new int[cells * cells * 6];
        int at = 0;
        for (int i = 0; i < cells; i++) {
            for (int j = 0; j < cells; j++) {
                int a = i * side + j, b = a + side, c = b + 1, d = a + 1;
                tri[at++] = a;
                tri[at++] = d;
                tri[at++] = c;
                tri[at++] = a;
                tri[at++] = c;
                tri[at++] = b;
            }
        }
        return mesh(p, tri);
    }

    private static CollisionMesh mesh(float[] p, int[] tri) {
        CollisionMesh mesh = CollisionMesh.of(p, tri);
        assertNotNull(mesh);
        return mesh;
    }

    private static CollisionMesh quad() {
        CollisionMesh mesh =
                CollisionMesh.of(new float[] {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1}, new int[] {0, 2, 1, 0, 3, 2});
        assertNotNull(mesh);
        return mesh;
    }
}
