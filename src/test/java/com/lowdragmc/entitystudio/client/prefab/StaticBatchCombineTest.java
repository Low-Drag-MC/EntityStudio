package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** How the parts of a static batch are merged into blocks and a block drawn without some of them (doc 86 §4.2–4.4). */
class StaticBatchCombineTest {

    /** A triangle in a unit box: vertices at the origin, +x and +y, facing +z. */
    static SubMesh triangle(byte[] colors) {
        return new SubMesh(
                0,
                new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1},
                new float[] {0, 0, 1, 0, 0, 1},
                colors,
                null,
                null,
                new int[] {0, 1, 2});
    }

    static SubMesh triangle() {
        return triangle(null);
    }

    private static StaticBatchCombine.Part at(SubMesh submesh, float x, float y, float z, int key) {
        return new StaticBatchCombine.Part(submesh, new Matrix4f().translation(x, y, z), key);
    }

    @Test
    void partsOfOneKeyInOneCellMakeOneBlockInTheRootSpace() {
        SubMesh tri = triangle();
        List<StaticBatchCombine.Block> blocks =
                StaticBatchCombine.combine(List.of(at(tri, 0, 0, 0, 0), at(tri, 2, 0, 0, 0)));
        assertEquals(1, blocks.size());
        StaticBatchCombine.Block block = blocks.get(0);
        assertArrayEquals(new int[] {0, 1}, block.parts());
        assertArrayEquals(new int[] {0, 3}, block.firstIndex());
        assertArrayEquals(new int[] {3, 3}, block.indexCount());
        SubMesh merged = block.mesh().submesh(0);
        assertEquals(6, merged.vertexCount());
        assertArrayEquals(
                new int[] {0, 1, 2, 3, 4, 5},
                merged.indices(),
                "the second part's indices moved past the first's vertices");
        assertEquals(3f, merged.positions()[3 * 4], 0f, "the second part's +x vertex, two blocks over");
        assertArrayEquals(new float[] {0, 0, 0, 3, 1, 0}, block.box(), 0f);
    }

    @Test
    void aPartAloneInItsCellIsLeftToDrawAsItself() {
        SubMesh tri = triangle();
        assertTrue(StaticBatchCombine.combine(List.of(at(tri, 0, 0, 0, 0), at(tri, 40, 0, 0, 0)))
                .isEmpty());
    }

    @Test
    void keysAndCellsSplitBlocks() {
        SubMesh tri = triangle();
        List<StaticBatchCombine.Block> blocks = StaticBatchCombine.combine(List.of(
                at(tri, 0, 0, 0, 0),
                at(tri, 1, 0, 0, 1),
                at(tri, 2, 0, 0, 0),
                at(tri, 3, 0, 0, 1),
                // its middle at 16.5: the next cell over, alone in it with key 0
                at(tri, 16, 0, 0, 0)));
        assertEquals(2, blocks.size());
        assertEquals(0, blocks.get(0).key());
        assertArrayEquals(new int[] {0, 2}, blocks.get(0).parts());
        assertEquals(1, blocks.get(1).key());
        assertArrayEquals(new int[] {1, 3}, blocks.get(1).parts());
    }

    private static SubMesh sized(int vertices) {
        int[] indices = new int[(vertices / 3) * 3];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = i;
        }
        return new SubMesh(
                0,
                new float[vertices * 3],
                new float[vertices * 3],
                new float[vertices * 2],
                null,
                null,
                null,
                indices);
    }

    @Test
    void aCellPastTheVertexLimitIsCutInSeveral() {
        SubMesh big = sized(30_000);
        List<StaticBatchCombine.Block> blocks = StaticBatchCombine.combine(
                List.of(at(big, 0, 0, 0, 0), at(big, 0, 0, 0, 0), at(big, 0, 0, 0, 0), at(big, 0, 0, 0, 0)));
        assertEquals(2, blocks.size());
        assertArrayEquals(new int[] {0, 1}, blocks.get(0).parts());
        assertArrayEquals(new int[] {2, 3}, blocks.get(1).parts());
        for (StaticBatchCombine.Block block : blocks) {
            assertTrue(block.mesh().submesh(0).vertexCount() <= StaticBatchCombine.MAX_VERTICES);
        }
    }

    @Test
    void aBlockHoldsTheVertexLimitAndNotOneMore() {
        int half = StaticBatchCombine.MAX_VERTICES / 2;
        List<StaticBatchCombine.Block> full =
                StaticBatchCombine.combine(List.of(at(sized(half), 0, 0, 0, 0), at(sized(half), 0, 0, 0, 0)));
        assertEquals(1, full.size());
        assertEquals(
                StaticBatchCombine.MAX_VERTICES, full.get(0).mesh().submesh(0).vertexCount());
        assertTrue(
                StaticBatchCombine.combine(List.of(at(sized(half), 0, 0, 0, 0), at(sized(half + 1), 0, 0, 0, 0)))
                        .isEmpty(),
                "one past the limit: two parts each alone");
    }

    @Test
    void aSmallPartIsNotLeftAloneByABigOneAfterIt() {
        List<StaticBatchCombine.Block> blocks = StaticBatchCombine.combine(List.of(
                at(triangle(), 0, 0, 0, 0),
                at(sized(StaticBatchCombine.MAX_VERTICES - 1), 0, 0, 0, 0),
                at(triangle(), 1, 0, 0, 0)));
        assertEquals(1, blocks.size());
        assertArrayEquals(new int[] {0, 2}, blocks.get(0).parts());
    }

    @Test
    void normalsAreTurnedByTheInverseTransposeAndKeptUnitLength() {
        SubMesh slanted = new SubMesh(
                0,
                new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0},
                new float[] {0.70710677f, 0.70710677f, 0, 0, 0, 1, 0, 0, 1},
                new float[6],
                null,
                null,
                null,
                new int[] {0, 1, 2});
        Matrix4f stretched = new Matrix4f().scaling(2, 1, 1);
        List<StaticBatchCombine.Block> blocks = StaticBatchCombine.combine(List.of(
                new StaticBatchCombine.Part(slanted, stretched, 0),
                new StaticBatchCombine.Part(slanted, stretched, 0)));
        float[] normals = blocks.get(0).mesh().submesh(0).normals();
        Vector3f expected = new Vector3f(0.5f, 1f, 0f).normalize();
        assertEquals(expected.x, normals[0], 1e-6f);
        assertEquals(expected.y, normals[1], 1e-6f);
        assertEquals(0f, normals[2], 1e-6f);
        assertEquals(2f, blocks.get(0).mesh().submesh(0).positions()[3], 0f, "positions stretched");
    }

    @Test
    void aMirroredPartsTrianglesAreTurnedBackSoItsFrontStillFacesOut() {
        SubMesh tri = triangle();
        // two along x, so it stays in the first's cell
        Matrix4f mirrored = new Matrix4f().translation(2, 0, 0).scale(-1, 1, 1);
        List<StaticBatchCombine.Block> blocks = StaticBatchCombine.combine(List.of(
                new StaticBatchCombine.Part(tri, new Matrix4f(), 0), new StaticBatchCombine.Part(tri, mirrored, 0)));
        assertArrayEquals(
                new int[] {0, 1, 2, 3, 5, 4}, blocks.get(0).mesh().submesh(0).indices());
    }

    @Test
    void aPartWithoutVertexColoursIsWhiteBesideOneWithThem() {
        byte[] red = {(byte) 0xFF, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0, (byte) 0xFF};
        List<StaticBatchCombine.Block> blocks =
                StaticBatchCombine.combine(List.of(at(triangle(red), 0, 0, 0, 0), at(triangle(), 1, 0, 0, 0)));
        byte[] colors = blocks.get(0).mesh().submesh(0).colors();
        assertEquals(24, colors.length);
        assertEquals((byte) 0, colors[1], "the first part's own green");
        for (int i = 12; i < 24; i++) {
            assertEquals((byte) 0xFF, colors[i]);
        }
        assertNull(
                StaticBatchCombine.combine(List.of(at(triangle(), 0, 0, 0, 0), at(triangle(), 1, 0, 0, 0)))
                        .get(0)
                        .mesh()
                        .submesh(0)
                        .colors(),
                "none at all when no part has any, as a mesh without them draws white");
    }

    @Test
    void aPartWithNothingToDrawIsLeftOut() {
        SubMesh empty = new SubMesh(0, new float[9], new float[9], new float[6], null, null, null, new int[0]);
        List<StaticBatchCombine.Block> blocks = StaticBatchCombine.combine(
                List.of(at(empty, 0, 0, 0, 0), at(triangle(), 0, 0, 0, 0), at(triangle(), 1, 0, 0, 0)));
        assertArrayEquals(new int[] {1, 2}, blocks.get(0).parts());
    }

    @Test
    void onlyTheChosenPartsAreDrawnFromTheSameVertices() {
        SubMesh tri = triangle();
        StaticBatchCombine.Block block = StaticBatchCombine.combine(
                        List.of(at(tri, 0, 0, 0, 0), at(tri, 1, 0, 0, 0), at(tri, 2, 0, 0, 0)))
                .get(0);
        assertSame(block.mesh(), StaticBatchCombine.only(block, new boolean[] {true, true, true}));
        assertNull(StaticBatchCombine.only(block, new boolean[] {false, false, false}));
        Mesh some = StaticBatchCombine.only(block, new boolean[] {true, false, true});
        SubMesh all = block.mesh().submesh(0);
        assertSame(all.positions(), some.submesh(0).positions(), "the vertices shared, not copied");
        assertSame(all.normals(), some.submesh(0).normals());
        assertArrayEquals(new int[] {0, 1, 2, 6, 7, 8}, some.submesh(0).indices());
    }
}
