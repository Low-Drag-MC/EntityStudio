package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** What a mesh collider is made of: the triangles, checked once, and their back faces on request. */
class CollisionMeshTest {

    private static final float[] QUAD = {0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1};

    @Test
    void nothingPhysicsCannotBuildIsATriangleSet() {
        assertNull(CollisionMesh.of(QUAD, new int[] {0, 1}), "no whole triangle");
        assertNull(CollisionMesh.of(QUAD, new int[] {0, 1, 4}), "an index past the vertices");
        assertNull(CollisionMesh.of(QUAD, new int[] {0, -1, 2}), "a negative index");
        assertNull(
                CollisionMesh.of(new float[] {0, 0, Float.NaN, 1, 0, 0, 0, 0, 1}, new int[] {0, 1, 2}),
                "a position that is not a number");
    }

    @Test
    void aTrailingPartOfATriangleIsDropped() {
        CollisionMesh mesh = CollisionMesh.of(QUAD, new int[] {0, 2, 1, 0, 3});
        assertNotNull(mesh);
        assertEquals(1, mesh.triangleCount());
        assertArrayEquals(new int[] {0, 2, 1}, mesh.indices());
    }

    @Test
    void twoSidedAddsEveryTriangleTurnedTheOtherWay() {
        CollisionMesh mesh = CollisionMesh.of(QUAD, new int[] {0, 2, 1, 0, 3, 2});
        CollisionMesh both = mesh.twoSided();
        assertArrayEquals(new int[] {0, 2, 1, 0, 3, 2, 0, 1, 2, 0, 2, 3}, both.indices());
        assertSame(both, mesh.twoSided(), "made once");
        assertSame(both, both.twoSided(), "and already two-sided itself");
        assertSame(mesh.positions(), both.positions(), "the same corners");
    }

    @Test
    void everySubmeshIsOneListOfTriangles() {
        SubMesh first = submesh(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0}, new int[] {0, 1, 2});
        SubMesh second = submesh(new float[] {0, 0, 5, 1, 0, 5, 0, 1, 5}, new int[] {2, 1, 0});
        Mesh mesh = new Mesh("prop", new String[0], new Matrix4f[0], new SubMesh[] {first, second});

        CollisionMesh triangles = CollisionMesh.of(mesh);

        assertNotNull(triangles);
        assertEquals(6, triangles.vertexCount());
        assertArrayEquals(new int[] {0, 1, 2, 5, 4, 3}, triangles.indices(), "the second's indices after the first's");
        assertEquals(5f, triangles.maxZ());
        assertEquals((float) Math.sqrt(26), triangles.boundingRadius(), 1e-6f);
    }

    static SubMesh submesh(float[] positions, int[] indices) {
        return new SubMesh(
                0,
                positions,
                new float[positions.length],
                new float[positions.length / 3 * 2],
                null,
                null,
                null,
                indices);
    }
}
