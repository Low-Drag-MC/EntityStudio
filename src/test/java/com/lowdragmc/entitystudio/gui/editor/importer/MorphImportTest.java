package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.asset.MeshCodec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Importing glTF morph targets — design doc 31 §2.2/§3.2 — on a hand-built file, so what is under
 * test is the real {@code targets} / {@code extras.targetNames} path rather than a re-derivation of
 * it. One shape moves a single vertex, the other moves nothing at all.
 *
 * <p>The mesh is unskinned on purpose: that is the path where the importer bakes, and so the only one where the "a
 * delta is a vector, not a point" rule can be caught.
 */
class MorphImportTest {

    private static final float EPS = 1e-4f;

    @TempDir
    Path tempDir;

    /**
     * Three vertices, two morph targets. {@code Smile} pushes vertex 1 one unit along +X;
     * {@code Flat} is all zeroes. The mesh node sits at {@code (10, 0, 0)}, which is what makes the
     * translation half of the bake visible if anything applies it to the deltas.
     */
    private Path writeMorphGltf() throws IOException {
        // 36 + 36 + 36 positions/deltas, then 6 bytes of indices
        ByteBuffer buffer = ByteBuffer.allocate(114).order(ByteOrder.LITTLE_ENDIAN);
        // positions @0 (3 × VEC3)
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        // Smile's position deltas @36
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        // Flat's position deltas @72 — a shape that does nothing
        for (int i = 0; i < 9; i++) {
            buffer.putFloat(0);
        }
        // indices @108
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) 2);

        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0]}],
                  "nodes": [{"name": "FaceNode", "mesh": 0, "translation": [10, 0, 0]}],
                  "meshes": [{
                    "name": "Face",
                    "primitives": [{
                      "attributes": {"POSITION": 0},
                      "targets": [{"POSITION": 1}, {"POSITION": 2}],
                      "indices": 3
                    }],
                    "extras": {"targetNames": ["Smile", "Flat"]}
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {"bufferView": 1, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 0, 0]},
                    {"bufferView": 2, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [0, 0, 0]},
                    {"bufferView": 3, "componentType": 5123, "count": 3, "type": "SCALAR"}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 72, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 108, "byteLength": 6}
                  ],
                  "buffers": [{"byteLength": 114, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$B64$", b64);
        Path file = tempDir.resolve("face.gltf");
        Files.writeString(file, json);
        return file;
    }

    /** @param scale the import scale, which is the half of the bake this test cares about */
    private ImportResult importWith(float scale, boolean rotate) throws IOException {
        // fitHeight 0: this test measures the bake that `scale` asks for, and a fit height would
        // compute a scale of its own from the model's size instead (ImportSettings.fitHeight)
        ImportResult result = new GltfImporter()
                .importModel(writeMorphGltf().toFile(), new ImportSettings(scale, rotate, false, false, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        return result;
    }

    private static SubMesh only(ImportResult result) {
        assertEquals(1, result.meshes().size(), "one mesh");
        Mesh mesh = result.meshes().get(0);
        assertEquals(1, mesh.submeshCount());
        return mesh.submesh(0);
    }

    @Test
    void theShapesComeInWithTheirNamesAndOnlyTheVerticesTheyMove() throws IOException {
        SubMesh submesh = only(importWith(1f, false));

        assertEquals(
                1, submesh.morphTargetCount(), "two targets in the file, and the one that moves nothing is dropped");
        MorphTarget smile = submesh.morphTarget(0);
        assertEquals("Smile", smile.name(), "the name comes from extras.targetNames");
        assertArrayEquals(new int[] {1}, smile.vertices(), "one of three vertices moved");
        assertEquals(1f, smile.positionDeltas()[0], EPS);
        assertFalse(smile.hasNormals(), "the file gave no NORMAL target");
    }

    @Test
    void theShapeThatMovesNothingIsReportedRatherThanSilentlyDropped() throws IOException {
        ImportResult result = importWith(1f, false);
        assertTrue(
                result.issues().stream().anyMatch(i -> i.message().contains("Flat")), "issues were " + result.issues());
    }

    /**
     * The rule this file exists for. The node sits ten units along X and the import scale is two, so a vertex at
     * {@code (1,0,0)} lands at {@code (22,0,0)} — while the shape that moved it one unit must come out at two units,
     * not twelve. Treating the delta as a point puts the node's offset into every shape, and the mesh flies apart the
     * moment a weight goes above zero.
     */
    @Test
    void theBakeScalesTheDeltaWithoutMovingIt() throws IOException {
        SubMesh submesh = only(importWith(2f, false));

        assertEquals(22f, submesh.positions()[3], EPS, "the vertex itself was moved and scaled");
        MorphTarget smile = submesh.morphTarget(0);
        assertEquals(2f, smile.positionDeltas()[0], EPS, "the delta was scaled");
        assertEquals(0f, smile.positionDeltas()[1], EPS);
        assertEquals(0f, smile.positionDeltas()[2], EPS);
    }

    /** And the rotation half of the bake does apply — a delta is turned with the mesh. */
    @Test
    void theBakeRotatesTheDelta() throws IOException {
        SubMesh submesh = only(importWith(1f, true));

        MorphTarget smile = submesh.morphTarget(0);
        assertEquals(-1f, smile.positionDeltas()[0], EPS, "180° about Y turns +X into -X");
        assertEquals(0f, smile.positionDeltas()[1], EPS);
    }

    /**
     * One triangle and one shape, {@code Raise}, stored as a sparse accessor: vertex 2 set to {@code (0, 0, 1)}. With
     * {@code base}, it stands on a buffer view that moves vertex 0 by {@code (1, 0, 0)}; without, on zeros — what
     * Blender writes with Try Sparse on, and what jglTF gives no values for.
     */
    private Path writeSparseMorphGltf(boolean base) throws IOException {
        // positions @0, the base deltas @36, the sparse value @72, its index @84
        ByteBuffer buffer = ByteBuffer.allocate(88).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0).putFloat(0).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        buffer.putFloat(0).putFloat(1).putFloat(0);
        buffer.putFloat(1).putFloat(0).putFloat(0);
        for (int i = 0; i < 6; i++) {
            buffer.putFloat(0);
        }
        buffer.putFloat(0).putFloat(0).putFloat(1);
        buffer.put((byte) 2);
        String b64 = Base64.getEncoder().encodeToString(buffer.array());
        String json =
                """
                {
                  "asset": {"version": "2.0"},
                  "scene": 0,
                  "scenes": [{"nodes": [0]}],
                  "nodes": [{"mesh": 0}],
                  "meshes": [{
                    "name": "Triangle",
                    "primitives": [{"attributes": {"POSITION": 0}, "targets": [{"POSITION": 1}]}],
                    "extras": {"targetNames": ["Raise"]}
                  }],
                  "accessors": [
                    {"bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3",
                     "min": [0, 0, 0], "max": [1, 1, 0]},
                    {$BASE$"componentType": 5126, "count": 3, "type": "VEC3", "min": [0, 0, 0], "max": [1, 0, 1],
                     "sparse": {"count": 1, "indices": {"bufferView": 3, "componentType": 5121},
                                "values": {"bufferView": 2}}}
                  ],
                  "bufferViews": [
                    {"buffer": 0, "byteOffset": 0, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 36, "byteLength": 36},
                    {"buffer": 0, "byteOffset": 72, "byteLength": 12},
                    {"buffer": 0, "byteOffset": 84, "byteLength": 1}
                  ],
                  "buffers": [{"byteLength": 88, "uri": "data:application/octet-stream;base64,$B64$"}]
                }
                """
                        .replace("$BASE$", base ? "\"bufferView\": 1, " : "")
                        .replace("$B64$", b64);
        Path file = tempDir.resolve(base ? "sparse_on_base.gltf" : "sparse.gltf");
        Files.writeString(file, json);
        return file;
    }

    private static MorphTarget onlyShape(Path file) {
        ImportResult result =
                new GltfImporter().importModel(file.toFile(), new ImportSettings(1f, false, false, false, 0f));
        assertTrue(result.success(), "issues: " + result.issues());
        SubMesh submesh = only(result);
        assertEquals(1, submesh.morphTargetCount());
        MorphTarget raise = submesh.morphTarget(0);
        assertEquals("Raise", raise.name());
        return raise;
    }

    @Test
    void aSparseShapeWithNoBufferViewIsZerosWithItsValuesSetIn() throws IOException {
        MorphTarget raise = onlyShape(writeSparseMorphGltf(false));
        assertArrayEquals(new int[] {2}, raise.vertices());
        assertArrayEquals(new float[] {0f, 0f, 1f}, raise.positionDeltas(), EPS);
    }

    @Test
    void aSparseShapeOnABufferViewKeepsItsBaseWithItsValuesSetIn() throws IOException {
        MorphTarget raise = onlyShape(writeSparseMorphGltf(true));
        assertArrayEquals(new int[] {0, 2}, raise.vertices());
        assertArrayEquals(new float[] {1f, 0f, 0f, 0f, 0f, 1f}, raise.positionDeltas(), EPS);
    }

    @Test
    void theShapesSurviveTheAssetTheImporterWrites() throws IOException {
        SubMesh submesh = only(importWith(1f, false));
        var tag = MeshCodec.write(new Mesh("face", new String[0], new Matrix4f[0], new SubMesh[] {submesh}));
        SubMesh back = MeshCodec.read(tag).submesh(0);
        assertEquals("Smile", back.morphTarget(0).name());
        assertEquals(1f, back.morphTarget(0).positionDeltas()[0], EPS);
    }
}
