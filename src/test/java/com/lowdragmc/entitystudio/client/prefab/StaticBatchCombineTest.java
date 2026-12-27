package com.lowdragmc.entitystudio.client.prefab;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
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
        return part(submesh, new Matrix4f().translation(x, y, z), key);
    }

    private static StaticBatchCombine.Part part(SubMesh submesh, Matrix4f toRoot, int key) {
        return new StaticBatchCombine.Part(mesh(submesh), 0, toRoot, key);
    }

    private static Mesh mesh(SubMesh submesh, MeshLod... lods) {
        return new Mesh("part", new String[0], new Matrix4f[0], new SubMesh[] {submesh}, lods);
    }

    /** Four triangles of a square's side over eight vertices, down to two and then one. */
    private static Mesh strip() {
        SubMesh strip = new SubMesh(
                0,
                new float[] {0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 0, 0, 0, 1, 0, 1, 1, 0, 2, 1, 0, 3, 1, 0},
                new float[24],
                new float[16],
                null,
                null,
                null,
                new int[] {0, 1, 5, 0, 5, 4, 1, 2, 6, 2, 3, 7});
        return mesh(
                strip, new MeshLod(new int[][] {{0, 3, 7, 0, 7, 4}}, 0.1f), new MeshLod(new int[][] {{0, 3, 7}}, 0.5f));
    }

    @Test
    void partsOfOneKeyInOneCellMakeOneBlockInTheRootSpace() {
        SubMesh tri = triangle();
        List<StaticBatchCombine.Block> blocks =
                StaticBatchCombine.combine(List.of(at(tri, 0, 0, 0, 0), at(tri, 2, 0, 0, 0)));
        assertEquals(1, blocks.size());
        StaticBatchCombine.Block block = blocks.get(0);
        assertArrayEquals(new int[] {0, 1}, block.parts());
        assertArrayEquals(new int[][] {{0, 3}}, block.firstIndex());
        assertArrayEquals(new int[][] {{3, 3}}, block.indexCount());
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
        List<StaticBatchCombine.Block> blocks =
                StaticBatchCombine.combine(List.of(part(slanted, stretched, 0), part(slanted, stretched, 0)));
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
        List<StaticBatchCombine.Block> blocks =
                StaticBatchCombine.combine(List.of(part(tri, new Matrix4f(), 0), part(tri, mirrored, 0)));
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

    @Test
    void aBlocksLevelsAreItsPartsLevels() {
        Mesh strip = strip();
        Matrix4f mirrored = new Matrix4f().translation(4, 0, 0).scale(-2, 2, 2);
        StaticBatchCombine.Block block = StaticBatchCombine.combine(List.of(
                        new StaticBatchCombine.Part(strip, 0, new Matrix4f(), 0),
                        at(triangle(), 1, 0, 0, 0),
                        new StaticBatchCombine.Part(strip, 0, mirrored, 0)))
                .get(0);
        Mesh mesh = block.mesh();
        assertEquals(2, mesh.lodCount());
        assertArrayEquals(
                new int[] {0, 3, 7, 0, 7, 4, 8, 9, 10, 11, 18, 14, 11, 15, 18},
                mesh.indices(1, 0),
                "each at that level, the one without levels as it is, the mirrored one turned back");
        assertArrayEquals(new int[] {0, 3, 7, 8, 9, 10, 11, 18, 14}, mesh.indices(2, 0));
        assertEquals(0.2f, mesh.lod(1).error(), 1e-6f, "the furthest off of them, at its size in the block");
        assertEquals(1f, mesh.lod(2).error(), 1e-6f);

        Mesh some = StaticBatchCombine.only(block, new boolean[] {false, true, true});
        assertArrayEquals(new int[] {8, 9, 10, 11, 18, 14, 11, 15, 18}, some.indices(1, 0));
        assertArrayEquals(new int[] {8, 9, 10, 11, 18, 14}, some.indices(2, 0));
        assertEquals(1f, some.lod(2).error(), 1e-6f);
    }

    @Test
    void aPartOfFewerLevelsStaysAtItsLast() {
        Mesh strip = strip(), once = strip.withLods(strip.lod(1));
        Mesh mesh = StaticBatchCombine.combine(List.of(
                        new StaticBatchCombine.Part(strip, 0, new Matrix4f(), 0),
                        new StaticBatchCombine.Part(once, 0, new Matrix4f(), 0)))
                .get(0)
                .mesh();
        assertArrayEquals(new int[] {0, 3, 7, 8, 11, 15, 8, 15, 12}, mesh.indices(2, 0));
        assertEquals(0.5f, mesh.lod(2).error(), 0f);
    }

    @Test
    void aLevelThatSavesLittleIsNotMade() {
        List<StaticBatchCombine.Part> parts = new ArrayList<>();
        parts.add(new StaticBatchCombine.Part(strip(), 0, new Matrix4f(), 0));
        for (int i = 0; i < 12; i++) {
            parts.add(at(triangle(), 0, 0, 0, 0));
        }
        // 16 triangles, then 14, then 13: only the last is under four fifths of what it is drawn in place of
        assertEquals(0, StaticBatchCombine.combine(parts).get(0).mesh().lodCount());
        Mesh fewer = StaticBatchCombine.combine(parts.subList(0, 9)).get(0).mesh();
        assertEquals(1, fewer.lodCount(), "12, 10 and 9");
        assertEquals(9, fewer.triangleCount(1));
        assertEquals(0.5f, fewer.lod(1).error(), 0f);
    }
}
