package com.lowdragmc.entitystudio.core.mesh;

import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A mesh's own box (doc 62), every submesh's vertices in it, and a box taken through a turn as a renderer's is. */
class MeshBoundsTest {

    private static SubMesh triangle(float... positions) {
        return new SubMesh(0, positions, new float[positions.length], new float[positions.length / 3 * 2], null, null,
                null, new int[]{0, 1, 2});
    }

    @Test
    void theBoxHoldsEverySubmeshsVertices() {
        Mesh mesh = new Mesh("m", new String[0], new Matrix4f[0], new SubMesh[]{
                triangle(0, 0, 0, 1, 2, 0, -1, 0, 3),
                triangle(4, -2, 0, 0, 0, 0, 0, 5, -6)});
        assertArrayEquals(new float[]{-1, -2, -6, 4, 5, 3}, mesh.bounds());
        assertTrue(mesh.bounds() == mesh.bounds(), "made once");
    }

    @Test
    void aBoxTurnedAQuarterIsTheBoxAboutItsTurnedCorners() {
        RenderBox box = new RenderBox();
        assertTrue(box.isEmpty());
        // a box 2 long on x, 1 on z, turned a quarter about y and moved 10 along x: 1 long on x, 2 on z
        box.add(new Matrix4f().translation(10, 0, 0).rotateY((float) Math.PI / 2), -1, 0, -0.5f, 1, 1, 0.5f);
        assertEquals(1f, size(box, 0), 1e-5f);
        assertEquals(2f, size(box, 2), 1e-5f);
        box.addBall(new Matrix4f().scaling(2), 0, 0, 5, 1);
        // a ball of 1 at (0, 0, 10) after the scale of 2: z up to 12
        assertEquals(12f, box.maxZ(), 1e-5f);
    }

    private static float size(RenderBox box, int axis) {
        return switch (axis) {
            case 0 -> box.maxX() - box.minX();
            case 1 -> box.maxY() - box.minY();
            default -> box.maxZ() - box.minZ();
        };
    }
}
