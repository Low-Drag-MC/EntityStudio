package com.lowdragmc.entitystudio.gui.editor.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class MeshWireframeTest {

    private static SubMesh submesh(float[] positions, int[] indices) {
        int vertices = positions.length / 3;
        return new SubMesh(0, positions, new float[vertices * 3], new float[vertices * 2], null, null, null, indices);
    }

    private static Mesh mesh(SubMesh... submeshes) {
        return new Mesh("test", new String[0], new Matrix4f[0], submeshes);
    }

    private static final float[] SQUARE = {0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0};

    @Test
    void twoTrianglesOfASquareAreItsFourSidesAndOneDiagonal() {
        float[] edges = MeshWireframe.edgesOf(mesh(submesh(SQUARE, new int[] {0, 1, 2, 0, 2, 3})));
        assertEquals(5 * 6, edges.length);
    }

    @Test
    void anEdgeIsItsEndsInOrder() {
        float[] edges = MeshWireframe.edgesOf(mesh(submesh(SQUARE, new int[] {0, 1, 2})));
        assertArrayEquals(new float[] {0, 0, 0, 1, 0, 0}, Arrays.copyOf(edges, 6));
    }

    @Test
    void aTriangleWithTwoCornersOnOneVertexHasNoEdgeBetweenThem() {
        float[] edges = MeshWireframe.edgesOf(mesh(submesh(SQUARE, new int[] {0, 0, 1})));
        assertEquals(1 * 6, edges.length);
    }

    @Test
    void eachSubmeshHasItsOwnEdges() {
        float[] edges =
                MeshWireframe.edgesOf(mesh(submesh(SQUARE, new int[] {0, 1, 2}), submesh(SQUARE, new int[] {0, 1, 2})));
        assertEquals(2 * 3 * 6, edges.length);
    }
}
