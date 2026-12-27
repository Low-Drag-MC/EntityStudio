package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.collision.CollisionMesh;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** A mesh with coarser levels of detail (doc 99 §2.2): what each level is, the file, and what must not see them. */
class MeshLodTest {

    /**
     * A square of two triangles over vertices 1 to 4, with two vertices no triangle of it uses, 0 and 5, as an author's
     * own level adds its: out at -9 and 9, wholly on joint {@code outer}, moved furthest by the shape.
     */
    private static SubMesh square(int slot) {
        return new SubMesh(
                slot,
                new float[] {-9, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0, 9, 0, 0},
                new float[] {1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 1, 0, 0},
                new float[] {7, 7, 0, 0, 1, 0, 0, 1, 1, 1, 7, 7},
                new byte[] {9, 9, 9, 9, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 9, 9, 9, 9},
                new byte[] {1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0},
                new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
                new int[] {1, 2, 3, 2, 4, 3},
                new MorphTarget[] {
                    new MorphTarget(
                            "lift", new int[] {0, 2, 5}, new float[] {0, 50, 0, 0, 2, 0, 0, 60, 0}, new float[] {
                                5, 0, 0, 0, 1, 0, 6, 0, 0
                            })
                });
    }

    private static final String[] JOINTS = {"inner", "outer"};

    private static Mesh mesh(MeshLod... lods) {
        return new Mesh(
                "sign",
                JOINTS,
                new Matrix4f[] {new Matrix4f(), new Matrix4f()},
                new SubMesh[] {square(0), square(1)},
                lods);
    }

    /** The first submesh as one triangle out to the vertices of its own, the second gone. */
    private static final MeshLod OUTER = new MeshLod(new int[][] {{0, 5, 3}, {}}, 0.25f);

    private static final MeshLod HALF = new MeshLod(new int[][] {{1, 2, 3}, {2, 4, 3}}, 0.125f);

    @Test
    void aLevelIsOtherTrianglesOverTheSameVertices() {
        Mesh mesh = mesh(HALF, OUTER);
        assertEquals(2, mesh.lodCount());
        assertEquals(4, mesh.triangleCount(0));
        assertEquals(2, mesh.triangleCount(1));
        assertEquals(1, mesh.triangleCount(2));
        assertArrayEquals(new int[] {0, 5, 3}, mesh.indices(2, 0));
        assertEquals(0f, mesh.error(0));
        assertEquals(0.125f, mesh.error(1));
        assertEquals(8, mesh.vertexCount(0), "not those of a level alone");
        assertEquals(6, mesh.vertexCount(1));
        assertEquals(3, mesh.vertexCount(2));
        assertEquals(12, mesh().vertexCount(0), "without levels, all there are");

        assertSame(mesh.indices(2, 0), mesh.indices(5, 0), "past the coarsest, that one");
        assertEquals(0.25f, mesh.error(5));
        assertEquals(1, mesh.triangleCount(5));
        assertEquals(3, mesh.vertexCount(5));

        Mesh coarse = mesh.atLevel(2);
        assertEquals(0, coarse.lodCount());
        assertEquals(2, coarse.submeshCount(), "a submesh nothing is left of keeps its place");
        assertEquals(3, coarse.submesh(0).vertexCount(), "over only the vertices it uses");
        assertArrayEquals(new int[] {0, 2, 1}, coarse.submesh(0).indices());
        for (int corner = 0; corner < 3; corner++) {
            int from = mesh.indices(2, 0)[corner] * 3, to = coarse.submesh(0).indices()[corner] * 3;
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(
                        mesh.submesh(0).positions()[from + axis],
                        coarse.submesh(0).positions()[to + axis]);
            }
        }
        assertEquals(0, coarse.submesh(1).vertexCount());
        assertEquals(0, coarse.submesh(1).indices().length);
        assertEquals(1, coarse.submesh(0).morphTargetCount());
        assertEquals("outer", coarse.skinJointName(1));
    }

    @Test
    void aLevelThatIsNotOverTheMeshsVerticesIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> mesh(new MeshLod(new int[][] {{1, 2, 3}}, 0.1f)));
        assertThrows(IllegalArgumentException.class, () -> mesh(new MeshLod(new int[][] {{1, 2, 6}, {}}, 0.1f)));
        assertThrows(IllegalArgumentException.class, () -> mesh(new MeshLod(new int[][] {{1, 2}, {}}, 0.1f)));
    }

    @Test
    void theFinestIsWithoutWhatOnlyALevelUses() {
        Mesh plain = mesh();
        assertSame(plain, plain.finest(), "a mesh without levels is as it was imported");

        Mesh finest = mesh(OUTER).finest();
        assertEquals(0, finest.lodCount());
        assertEquals(2, finest.submeshCount());
        for (int s = 0; s < 2; s++) {
            SubMesh square = finest.submesh(s);
            assertEquals(s, square.materialSlot());
            assertEquals(4, square.vertexCount());
            assertArrayEquals(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0}, square.positions());
            assertArrayEquals(new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1}, square.normals());
            assertArrayEquals(new float[] {0, 0, 1, 0, 0, 1, 1, 1}, square.uv0());
            assertArrayEquals(new byte[] {1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4}, square.colors());
            assertArrayEquals(new byte[16], square.joints());
            assertArrayEquals(new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0}, square.weights());
            assertArrayEquals(new int[] {0, 1, 2, 1, 3, 2}, square.indices());
            MorphTarget lift = square.morphTarget(0);
            assertArrayEquals(new int[] {1}, lift.vertices());
            assertArrayEquals(new float[] {0, 2, 0}, lift.positionDeltas());
            assertArrayEquals(new float[] {0, 1, 0}, lift.normalDeltas());
        }
    }

    @Test
    void theFileKeepsEveryLevel() {
        Mesh back = MeshCodec.read(MeshCodec.write(mesh(HALF, OUTER)));
        assertEquals(2, back.lodCount());
        assertEquals(0.125f, back.lod(1).error());
        assertEquals(0.25f, back.lod(2).error());
        assertArrayEquals(HALF.indices(), back.lod(1).indices());
        assertArrayEquals(OUTER.indices(), back.lod(2).indices());
        assertArrayEquals(square(0).indices(), back.indices(0, 0));
    }

    @Test
    void aLevelTheFileDoesNotSayTheErrorOfIsNeverNearEnough() {
        CompoundTag tag = MeshCodec.write(mesh(HALF));
        tag.getList("lods", Tag.TAG_COMPOUND).getCompound(0).remove("error");
        assertEquals(Float.POSITIVE_INFINITY, MeshCodec.read(tag).error(1));

        tag.getList("lods", Tag.TAG_COMPOUND).getCompound(0).remove("indices");
        assertThrows(IllegalArgumentException.class, () -> MeshCodec.read(tag), "a file cut short, as anywhere in it");
    }

    /** Not a key more: a file with none is byte for byte what it was before there were levels. */
    @Test
    void aMeshWithoutLevelsWritesNothingForThem() {
        CompoundTag tag = MeshCodec.write(mesh());
        assertFalse(tag.contains("lods"));
        assertEquals(0, MeshCodec.read(tag).lodCount());
    }

    @Test
    void whatIsWalkedIntoIsTheFinestAlone() {
        CollisionMesh of = CollisionMesh.of(mesh(OUTER));
        assertNotNull(of);
        assertEquals(4, of.triangleCount());
        assertEquals(8, of.vertexCount());
        assertEquals(1f, of.maxX(), "not out where the coarser level reaches");

        CollisionMesh read = MeshCodec.readCollision(MeshCodec.write(mesh(OUTER)));
        assertNotNull(read);
        assertArrayEquals(of.positions(), read.positions());
        assertArrayEquals(of.indices(), read.indices());
    }
}
