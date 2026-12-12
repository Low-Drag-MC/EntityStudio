package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIGeometry;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import org.junit.jupiter.api.Test;

/** A World UI's panel as the mesh its material draws: faces towards the viewer, smooth along a curve, hard at a crease. */
class WorldUIPanelTest {

    private static final WorldUIGeometry.Canvas CANVAS = new WorldUIGeometry.Canvas(-2f, 2f, -0.5f, 0.5f);

    /**
     * Wound to face its normal in its own space, the canvas's: the draw's y flip mirrors it, and a mirrored draw takes
     * the other winding for its front, so the built-in quad's front is still the front.
     */
    @Test
    void aPlaneFacesTheViewerWoundToFaceItsNormal() {
        SubMesh panel = build(new WorldUIGeometry.Plane());

        for (int vertex = 0; vertex < 4; vertex++) {
            assertNormal(panel, vertex, 0f, 0f, 1f);
        }
        assertArrayEquals(new int[] {0, 2, 1, 0, 3, 2}, panel.indices());
        float[] p = panel.positions();
        int[] indices = panel.indices();
        for (int i = 0; i < indices.length; i += 3) {
            int a = indices[i] * 3, b = indices[i + 1] * 3, c = indices[i + 2] * 3;
            float abx = p[b] - p[a], aby = p[b + 1] - p[a + 1];
            float acx = p[c] - p[a], acy = p[c + 1] - p[a + 1];
            assertEquals(1f, Math.signum(abx * acy - aby * acx), "triangle " + i / 3 + " is wound towards +z");
        }
        assertArrayEquals(new float[] {0f, 0f, 0f, 1f, 1f, 1f, 1f, 0f}, panel.uv0());
    }

    @Test
    void aCylinderIsSmoothAcrossItsStrips() {
        float arc = (float) Math.toRadians(90);
        SubMesh panel = build(new WorldUIGeometry.Cylinder(90f));
        int strips = panel.positions().length / 12;

        // the curve's own normal where two strips meet, towards its axis, in front: (-sin a, 0, cos a)
        for (int strip = 1; strip < strips; strip++) {
            double a = ((double) strip / strips - 0.5) * arc;
            float x = (float) -Math.sin(a);
            float z = (float) Math.cos(a);
            int endOfLast = (strip - 1) * 4 + 2;
            int startOfThis = strip * 4 + 1;
            assertNormal(panel, endOfLast, x, 0f, z);
            assertNormal(panel, startOfThis, x, 0f, z);
        }
    }

    @Test
    void aCreaseKeepsEachSidesOwnNormal() {
        // a box's corner seen from the front: its front on the object's plane, its right side going back from the same
        // edge
        WorldUIGeometry corner = new WorldUIGeometry() {
            @Override
            public String id() {
                return "corner";
            }

            @Override
            public void emit(Canvas canvas, Sink sink) {
                strip(sink, -1f, 0f, 0f, 0f);
                strip(sink, 0f, 0f, 0f, -1f);
            }

            private void strip(Sink sink, float x0, float z0, float x1, float z1) {
                sink.vertex(x0, -0.5f, z0, 0f, 0f);
                sink.vertex(x0, 0.5f, z0, 0f, 1f);
                sink.vertex(x1, 0.5f, z1, 1f, 1f);
                sink.vertex(x1, -0.5f, z1, 1f, 0f);
            }
        };
        SubMesh panel = build(corner);

        for (int vertex = 0; vertex < 4; vertex++) {
            assertNormal(panel, vertex, 0f, 0f, 1f);
            assertNormal(panel, 4 + vertex, 1f, 0f, 0f);
        }
    }

    private static SubMesh build(WorldUIGeometry geometry) {
        FloatArrayList corners = new FloatArrayList();
        geometry.emit(CANVAS, (x, y, z, u, v) -> corners.addElements(corners.size(), new float[] {x, y, z, u, v}));
        Mesh mesh = WorldUIPanel.build(corners.toFloatArray(), corners.size() / 20);
        return mesh.submesh(0);
    }

    private static void assertNormal(SubMesh panel, int vertex, float x, float y, float z) {
        float[] normals = panel.normals();
        String at = "vertex " + vertex;
        assertEquals(x, normals[vertex * 3], 1e-4f, at + " x");
        assertEquals(y, normals[vertex * 3 + 1], 1e-4f, at + " y");
        assertEquals(z, normals[vertex * 3 + 2], 1e-4f, at + " z");
    }
}
