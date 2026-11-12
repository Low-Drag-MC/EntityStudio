package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * Morph targets as an asset — design doc 31 §3.1/§3.2: sparse storage, a file that grows nothing
 * for a mesh without them, and ⚠️ the delta bake, which is the one piece of arithmetic here that a
 * reasonable person gets wrong.
 */
class MorphTargetTest {

    private static final float EPS = 1e-5f;

    /** Two triangles' worth of vertices, enough to have one moved and one not. */
    private static SubMesh quad(MorphTarget... targets) {
        float[] positions = {0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0};
        float[] normals = {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1};
        float[] uv0 = {0, 0, 1, 0, 0, 1, 1, 1};
        int[] indices = {0, 1, 2, 1, 3, 2};
        return new SubMesh(0, positions, normals, uv0, null, null, null, indices, targets);
    }

    private static Mesh mesh(SubMesh submesh) {
        return new Mesh("face", new String[0], new Matrix4f[0], new SubMesh[] {submesh});
    }

    // ============================================================ the asset

    @Test
    void aMeshWithoutMorphTargetsWritesNothingForThem() {
        CompoundTag tag = MeshCodec.write(mesh(quad()));
        assertFalse(
                tag.getList("submeshes", net.minecraft.nbt.Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .contains("morphTargets"),
                "a mesh with no shapes must be the file it was before shapes existed");
        assertEquals(0, MeshCodec.read(tag).submesh(0).morphTargetCount());
    }

    @Test
    void aTargetSurvivesTheFileWithItsSparseVerticesAndItsNormals() {
        MorphTarget smile = new MorphTarget(
                "Smile", new int[] {1, 3}, new float[] {0.5f, 0, 0, 0, -0.25f, 0}, new float[] {0, 0.1f, 0, 0, 0, 0.2f
                });
        SubMesh back = MeshCodec.read(MeshCodec.write(mesh(quad(smile)))).submesh(0);

        assertEquals(1, back.morphTargetCount());
        MorphTarget read = back.morphTarget(0);
        assertEquals("Smile", read.name());
        assertArrayEquals(new int[] {1, 3}, read.vertices());
        assertEquals(0.5f, read.positionDeltas()[0], EPS);
        assertEquals(-0.25f, read.positionDeltas()[4], EPS);
        assertTrue(read.hasNormals());
        assertEquals(0.2f, read.normalDeltas()[5], EPS);
        assertEquals(0, back.morphTargetIndexOf("Smile"));
        assertEquals(-1, back.morphTargetIndexOf("Frown"));
    }

    @Test
    void aTargetWithoutNormalDeltasComesBackWithoutThem() {
        MorphTarget blink = new MorphTarget("Blink", new int[] {0}, new float[] {0, -0.1f, 0}, null);
        SubMesh back = MeshCodec.read(MeshCodec.write(mesh(quad(blink)))).submesh(0);
        assertFalse(back.morphTarget(0).hasNormals(), "no NORMAL target in the file, none in the asset");
    }

    /** A vertex index the submesh does not have is a broken asset, not something to apply later. */
    @Test
    void aTargetPointingPastTheEndOfTheMeshIsRefused() {
        MorphTarget broken = new MorphTarget("Broken", new int[] {99}, new float[] {1, 0, 0}, null);
        assertThrows(IllegalArgumentException.class, () -> quad(broken));
    }

    @Test
    void aTargetWhoseDeltaArraysDoNotMatchItsVerticesIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new MorphTarget("Bad", new int[] {0, 1}, new float[] {1, 0, 0}, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new MorphTarget("Bad", new int[] {0}, new float[] {1, 0, 0}, new float[] {1, 0}));
        assertThrows(
                IllegalArgumentException.class, () -> new MorphTarget("", new int[] {0}, new float[] {1, 0, 0}, null));
    }

    @Test
    void aTargetThatMovesNothingKnowsIt() {
        assertTrue(new MorphTarget("Flat", new int[] {0}, new float[] {0, 0, 0}, null).isEmpty(1e-4f));
        assertFalse(new MorphTarget("Real", new int[] {0}, new float[] {0, 0.5f, 0}, null).isEmpty(1e-4f));
        assertFalse(new MorphTarget("NormalsOnly", new int[] {0}, new float[] {0, 0, 0}, new float[] {0, 1, 0})
                .isEmpty(1e-4f));
    }

    // The import side — sparseness, names and the delta bake — is tested through a real glTF file
    // in MorphImportTest, rather than by reaching into the importer's own helpers.
}
