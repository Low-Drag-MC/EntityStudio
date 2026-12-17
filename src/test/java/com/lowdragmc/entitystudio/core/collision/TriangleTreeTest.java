package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** A big mesh's tree for the crosshair's outline: built once, off the asking thread, and kept with the mesh. */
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

    private static CollisionMesh quad() {
        CollisionMesh mesh =
                CollisionMesh.of(new float[] {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1}, new int[] {0, 2, 1, 0, 3, 2});
        assertNotNull(mesh);
        return mesh;
    }
}
