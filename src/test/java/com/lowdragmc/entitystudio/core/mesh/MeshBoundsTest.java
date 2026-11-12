package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** A mesh's own box (doc 62), every submesh's vertices in it, and a box taken through a turn as a renderer's is. */
class MeshBoundsTest {

    private static SubMesh triangle(float... positions) {
        return new SubMesh(
                0,
                positions,
                new float[positions.length],
                new float[positions.length / 3 * 2],
                null,
                null,
                null,
                new int[] {0, 1, 2});
    }

    @Test
    void theBoxHoldsEverySubmeshsVertices() {
        Mesh mesh = new Mesh("m", new String[0], new Matrix4f[0], new SubMesh[] {
            triangle(0, 0, 0, 1, 2, 0, -1, 0, 3), triangle(4, -2, 0, 0, 0, 0, 0, 5, -6)
        });
        assertArrayEquals(new float[] {-1, -2, -6, 4, 5, 3}, mesh.bounds());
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

    @Test
    void aBoxScaledGrowsAboutItsMiddle() {
        RenderBox box = new RenderBox();
        box.scale(3f);
        assertTrue(box.isEmpty(), "nothing to scale");
        box.add(new Matrix4f(), 2, 0, -1, 4, 1, 1);
        box.scale(3f);
        assertEquals(6f, size(box, 0), 1e-5f);
        assertEquals(3f, size(box, 1), 1e-5f);
        assertEquals(6f, size(box, 2), 1e-5f);
        assertEquals(3f, (box.minX() + box.maxX()) / 2, 1e-5f, "about its middle");
        assertEquals(0.5f, (box.minY() + box.maxY()) / 2, 1e-5f);
        box.scale(0f);
        assertEquals(0f, size(box, 0), 1e-5f, "a scale of 0 leaves its middle");
        assertEquals(3f, box.minX(), 1e-5f);
    }

    @Test
    void drawDistancesAreUnrealsToTheBallsEdgesScaled() {
        com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings settings =
                new com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings();
        assertTrue(!settings.cullsByDistance() && settings.drawnAt(1e6, 1e6, 1), "untouched: any distance");
        settings.maxDrawDistance = 10f;
        settings.minDrawDistance = 2f;
        assertTrue(settings.cullsByDistance());
        assertTrue(settings.drawnAt(5, 5, 1) && settings.drawnAt(10, 10, 1) && settings.drawnAt(2, 2, 1));
        assertTrue(
                !settings.drawnAt(10.01, 10.01, 1) && !settings.drawnAt(1.99, 1.99, 1),
                "past the far one, nearer than the near one");
        // the far one by the ball's nearest point, the near one by its furthest
        assertTrue(settings.drawnAt(9, 12, 1) && settings.drawnAt(1, 3, 1), "a ball reaching back in, or out");
        // both times the view distance scale
        assertTrue(settings.drawnAt(15, 15, 2) && !settings.drawnAt(21, 21, 2) && !settings.drawnAt(3, 3, 2));
        settings.neverDistanceCull = true;
        assertTrue(settings.drawnAt(1e6, 1e6, 1), "never culled by distance: no far one");
        assertTrue(settings.cullsByDistance() && !settings.drawnAt(1, 1, 1), "and the near one still, as Unreal's");
        settings.minDrawDistance = 0f;
        assertTrue(!settings.cullsByDistance(), "with no near one, nothing to cull by");
        settings.neverDistanceCull = false;
        settings.maxDrawDistance = Float.NaN;
        settings.minDrawDistance = -3f;
        assertTrue(
                !settings.cullsByDistance() && settings.drawnAt(1e6, 1e6, 1) && settings.drawnAt(0, 0, 1),
                "no number, below 0");
    }

    private static float size(RenderBox box, int axis) {
        return switch (axis) {
            case 0 -> box.maxX() - box.minX();
            case 1 -> box.maxY() - box.minY();
            default -> box.maxZ() - box.minZ();
        };
    }
}
