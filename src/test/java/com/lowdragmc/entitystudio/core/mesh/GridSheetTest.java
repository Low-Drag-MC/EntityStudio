package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** {@link GridSheet}: a cloth's sheet built in code — its grid, its frame, its winding, its skin. */
class GridSheetTest {

    private static final float EPS = 1e-6f;

    @Test
    void aGridOfColumnsByRowsHangingFromItsTopEdge() {
        SubMesh sheet = GridSheet.build(2, 4, 3, 1.5f, 0.6f, new Matrix4f(), 1);
        assertEquals(12, sheet.vertexCount());
        assertEquals(6 * 3 * 2, sheet.indices().length, "two triangles a cell");
        assertEquals(2, sheet.materialSlot());
        // the top-left corner, the top-right and the bottom-left, row major from the top
        assertPosition(sheet, GridSheet.vertex(4, 0, 0), -0.75f, 0f, 0f);
        assertPosition(sheet, GridSheet.vertex(4, 0, 3), 0.75f, 0f, 0f);
        assertPosition(sheet, GridSheet.vertex(4, 2, 0), -0.75f, -0.6f, 0f);
        assertPosition(sheet, GridSheet.vertex(4, 1, 1), -0.25f, -0.3f, 0f);
        assertEquals(1f, sheet.uv0()[2 * GridSheet.vertex(4, 2, 3)], EPS);
        assertEquals(1f, sheet.uv0()[2 * GridSheet.vertex(4, 2, 3) + 1], EPS);
    }

    @Test
    void everyTriangleFacesTheFrontAndEveryNormalSaysSo() {
        SubMesh sheet = GridSheet.build(0, 5, 4, 1f, 1f, new Matrix4f(), -1);
        int[] indices = sheet.indices();
        float[] p = sheet.positions();
        for (int t = 0; t < indices.length; t += 3) {
            Vector3f a = at(p, indices[t]), b = at(p, indices[t + 1]), c = at(p, indices[t + 2]);
            Vector3f face = new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a));
            assertTrue(face.z > 0, "triangle " + t / 3 + " is counter-clockwise from +Z");
        }
        for (int v = 0; v < sheet.vertexCount(); v++) {
            assertArrayEquals(new float[] {0, 0, 1}, slice(sheet.normals(), v), EPS);
        }
    }

    @Test
    void placeTurnsAndMovesPositionsAndNormalsAlike() {
        // laid flat, sticking out backwards from (0, 1, 2): its rows go along +Z, its front faces up
        Matrix4f place = new Matrix4f().translation(0, 1, 2).rotateX((float) Math.toRadians(-90));
        SubMesh sheet = GridSheet.build(0, 3, 3, 1f, 2f, place, 0);
        assertPosition(sheet, GridSheet.vertex(3, 0, 1), 0f, 1f, 2f);
        assertPosition(sheet, GridSheet.vertex(3, 2, 1), 0f, 1f, 4f);
        assertArrayEquals(new float[] {0, 1, 0}, slice(sheet.normals(), 4), 1e-5f);
    }

    @Test
    void wholeOnOneJointOrUnskinned() {
        SubMesh skinned = GridSheet.build(0, 2, 2, 1f, 1f, new Matrix4f(), 3);
        for (int v = 0; v < 4; v++) {
            assertEquals(3, skinned.joints()[4 * v]);
            assertEquals(1f, skinned.weights()[4 * v]);
            assertEquals(0f, skinned.weights()[4 * v + 1]);
        }
        SubMesh rigid = GridSheet.build(0, 2, 2, 1f, 1f, new Matrix4f(), -1);
        assertNull(rigid.joints());
        assertNull(rigid.weights());
    }

    @Test
    void aSheetNeedsTwoColumnsAndTwoRows() {
        assertThrows(IllegalArgumentException.class, () -> GridSheet.build(0, 1, 5, 1f, 1f, new Matrix4f(), 0));
        assertThrows(IllegalArgumentException.class, () -> GridSheet.build(0, 5, 1, 1f, 1f, new Matrix4f(), 0));
    }

    private static void assertPosition(SubMesh sheet, int vertex, float x, float y, float z) {
        assertArrayEquals(new float[] {x, y, z}, slice(sheet.positions(), vertex), 1e-5f, "vertex " + vertex);
    }

    private static float[] slice(float[] values, int vertex) {
        return new float[] {values[3 * vertex], values[3 * vertex + 1], values[3 * vertex + 2]};
    }

    private static Vector3f at(float[] positions, int vertex) {
        return new Vector3f(positions[3 * vertex], positions[3 * vertex + 1], positions[3 * vertex + 2]);
    }
}
