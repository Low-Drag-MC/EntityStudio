package com.lowdragmc.entitystudio.client.render.mesh;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The depth sort itself — the part of translucent ordering that is arithmetic.
 *
 * <p>Getting this backwards is not a crash and not an error: it is a translucent model that looks
 * inside out, and only from some angles. Worth pinning to exact answers here, where there is no
 * camera to wave at and no screenshot to interpret.
 */
class SortedMeshesTest {

    /** Four triangles strung out along +x at 1, 2, 3, 4. */
    private static float[] alongX() {
        return new float[] {
            1f, 0f, 0f,
            2f, 0f, 0f,
            3f, 0f, 0f,
            4f, 0f, 0f
        };
    }

    private static int[] orderFrom(float[] centroids, int firstTriangle, int count, Vector3f camera) {
        int[] order = new int[count];
        SortedMeshes.sortTriangles(centroids, firstTriangle, count, camera, order, new float[count]);
        return order;
    }

    @Test
    void theFarthestTriangleIsDrawnFirst() {
        // camera at the origin: 4 is farthest, 1 is nearest, and back-to-front means 4 3 2 1
        assertArrayEquals(
                new int[] {3, 2, 1, 0},
                orderFrom(alongX(), 0, 4, new Vector3f(0f, 0f, 0f)),
                "back to front is farthest FIRST — the near surface has to blend over the far one");
    }

    @Test
    void theOrderFollowsTheCamera() {
        // from beyond the far end, the order reverses entirely
        assertArrayEquals(new int[] {0, 1, 2, 3}, orderFrom(alongX(), 0, 4, new Vector3f(10f, 0f, 0f)));
    }

    @Test
    void aSectionIsSortedWithinItself() {
        // ⚠️ firstTriangle offsets into the shared centroid array, but the indices handed back are
        // RELATIVE to the section — they index that submesh's own triangles. Confusing the two
        // orders one submesh's triangles by another's distances.
        //
        // ⚠️⚠️ The first two run NEAR to FAR and the section's two run FAR to NEAR, deliberately.
        // With a slice that ran the same way as the front of the array, reading from the wrong
        // offset produces the same answer and the defect is invisible — which is what the first
        // version of this test did, and a mutation walked straight through it.
        float[] centroids = {
            1f, 0f, 0f, // triangle 0, near
            2f, 0f, 0f, // triangle 1, further
            9f, 0f, 0f, // triangle 2 — the section starts here, and it is the FAR one
            8f, 0f, 0f
        }; // triangle 3
        assertArrayEquals(
                new int[] {0, 1},
                orderFrom(centroids, 2, 2, new Vector3f()),
                "the section's own triangle 0 is at x=9 and is the farthest");
        assertArrayEquals(
                new int[] {1, 0},
                orderFrom(centroids, 0, 2, new Vector3f()),
                "while the first two run the other way — so an ignored offset cannot agree");
    }

    @Test
    void equalDistancesKeepTheirOriginalOrder() {
        // a stable sort, so a flat sheet facing the camera does not shuffle between frames and
        // produce a shimmer that looks like z-fighting
        float[] centroids = {1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f};
        assertArrayEquals(new int[] {0, 1, 2}, orderFrom(centroids, 0, 3, new Vector3f()));
    }

    @Test
    void oneTriangleAndNoneAreBothFine() {
        assertArrayEquals(new int[] {0}, orderFrom(alongX(), 0, 1, new Vector3f()));
        assertArrayEquals(new int[] {}, orderFrom(alongX(), 0, 0, new Vector3f()));
    }

    @Test
    void distanceIsThreeDimensional() {
        // one triangle further in y must beat one nearer in x — a sort that only compared one axis
        // would pass every test above
        float[] centroids = {5f, 0f, 0f, 0f, 9f, 0f};
        assertArrayEquals(new int[] {1, 0}, orderFrom(centroids, 0, 2, new Vector3f()));
    }
}
