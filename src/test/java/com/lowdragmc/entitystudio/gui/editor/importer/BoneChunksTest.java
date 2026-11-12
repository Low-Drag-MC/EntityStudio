package com.lowdragmc.entitystudio.gui.editor.importer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MorphTarget;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * A mesh weighting more joints than a byte names, split into pieces that each weight few enough (UE's bone chunks): no
 * piece over the bound, every triangle in exactly one piece, every vertex's joints, weights and morph deltas as they were.
 */
class BoneChunksTest {

    private static final int JOINTS = 300;

    /** A strip of quads, each pair of triangles weighted to two joints of its own, so the strip uses all of them. */
    @Test
    void aMeshWeightingTooManyJointsComesApartIntoPiecesThatEachFitAndKeepEverything() {
        String[] table = new String[JOINTS];
        Matrix4f[] inverse = new Matrix4f[JOINTS];
        for (int j = 0; j < JOINTS; j++) {
            table[j] = "joint_" + j;
            inverse[j] = new Matrix4f().translation(j, 0, 0);
        }
        int quads = JOINTS / 2;
        int vertices = quads * 4;
        float[] positions = new float[vertices * 3], normals = new float[vertices * 3], uv = new float[vertices * 2];
        float[] weights = new float[vertices * 4];
        int[] raw = new int[vertices * 4];
        int[] indices = new int[quads * 6];
        for (int q = 0; q < quads; q++) {
            for (int c = 0; c < 4; c++) {
                int v = q * 4 + c;
                positions[v * 3] = q + (c & 1);
                positions[v * 3 + 1] = c >> 1;
                normals[v * 3 + 2] = 1;
                uv[v * 2] = v;
                raw[v * 4] = 2 * q;
                raw[v * 4 + 1] = 2 * q + 1;
                // the third and fourth with no weight point past the table, as an export's padding may
                raw[v * 4 + 2] = 9999;
                raw[v * 4 + 3] = 0;
                weights[v * 4] = 0.75f;
                weights[v * 4 + 1] = 0.25f;
            }
            int[] quad = {0, 1, 2, 2, 1, 3};
            for (int k = 0; k < 6; k++) {
                indices[q * 6 + k] = q * 4 + quad[k];
            }
        }
        // a shape moving every tenth vertex
        List<Integer> moved = new ArrayList<>();
        for (int v = 0; v < vertices; v += 10) {
            moved.add(v);
        }
        int[] morphVertices = moved.stream().mapToInt(Integer::intValue).toArray();
        float[] deltas = new float[morphVertices.length * 3];
        for (int i = 0; i < morphVertices.length; i++) {
            deltas[i * 3 + 1] = morphVertices[i];
        }
        byte[] bytes = new byte[vertices * 4];
        SubMesh submesh = new SubMesh(0, positions, normals, uv, null, bytes, weights, indices, new MorphTarget[] {
            new MorphTarget("smile", morphVertices, deltas, null)
        });

        List<Mesh> pieces = BoneChunks.split("body", table, inverse, List.of(submesh), s -> raw, BoneChunks.MAX);

        assertEquals(2, pieces.size(), "300 joints in file order fill one piece and spill into a second");
        assertEquals(
                List.of("body_1", "body_2"), pieces.stream().map(Mesh::name).toList());
        int triangles = 0;
        Map<String, Integer> morphed = new HashMap<>();
        for (Mesh piece : pieces) {
            assertTrue(piece.skinJointCount() <= BoneChunks.MAX, piece.name() + " weights " + piece.skinJointCount());
            SubMesh part = piece.submesh(0);
            triangles += part.indices().length / 3;
            for (int v = 0; v < part.vertexCount(); v++) {
                // each vertex was the quad's own two joints, three quarters and a quarter, its inverse bind with it
                int quad = (int) part.uv0()[v * 2] / 4;
                String first = piece.skinJointName(part.joints()[v * 4] & 0xFF);
                String second = piece.skinJointName(part.joints()[v * 4 + 1] & 0xFF);
                assertEquals("joint_" + 2 * quad, first);
                assertEquals("joint_" + (2 * quad + 1), second);
                assertEquals(0.75f, part.weights()[v * 4]);
                assertEquals(0.25f, part.weights()[v * 4 + 1]);
                assertEquals(
                        2 * quad, piece.inverseBind(part.joints()[v * 4] & 0xFF).m30(), 1e-6f);
            }
            for (MorphTarget target : part.morphTargets()) {
                for (int i = 0; i < target.count(); i++) {
                    int vertex = target.vertices()[i];
                    int original = (int) part.uv0()[vertex * 2];
                    assertEquals(original, target.positionDeltas()[i * 3 + 1], "the delta stays on its vertex");
                    morphed.merge(target.name(), 1, Integer::sum);
                    if (i > 0) {
                        assertTrue(target.vertices()[i - 1] < vertex, "ascending");
                    }
                }
            }
        }
        assertEquals(quads * 2, triangles, "every triangle in exactly one piece");
        assertEquals(morphVertices.length, morphed.get("smile"), "every moved vertex moved in its piece");
    }

    @Test
    void aMeshWeightingFewEnoughOfABigTableIsOnePieceItsTableCutDown() {
        String[] table = new String[JOINTS];
        Matrix4f[] inverse = new Matrix4f[JOINTS];
        for (int j = 0; j < JOINTS; j++) {
            table[j] = "joint_" + j;
            inverse[j] = new Matrix4f();
        }
        float[] positions = {0, 0, 0, 1, 0, 0, 0, 1, 0};
        int[] raw = {280, 0, 0, 0, 281, 0, 0, 0, 282, 0, 0, 0};
        float[] weights = {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0};
        SubMesh submesh =
                new SubMesh(0, positions, new float[9], new float[6], null, new byte[12], weights, new int[] {0, 1, 2});

        List<Mesh> pieces = BoneChunks.split("hand", table, inverse, List.of(submesh), s -> raw, BoneChunks.MAX);

        assertEquals(1, pieces.size());
        assertEquals("hand", pieces.getFirst().name(), "one piece keeps the mesh's name");
        assertEquals(3, pieces.getFirst().skinJointCount(), "its table only the joints it weights");
        assertEquals(
                "joint_281",
                pieces.getFirst().skinJointName(pieces.getFirst().submesh(0).joints()[4] & 0xFF));
    }
}
