package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * Which joints a mesh is actually skinned to — the question the clip editor's Skeleton Tree greys a
 * bone on, and Unreal's ({@code FSkeletonTreeBoneItem::IsBoneWeighted}).
 *
 * <p>⚠️ These exist because the real fixture cannot tell the answer apart from a wrong one. The
 * imported character's skin table happens to contain exactly the joints its vertices are bound to,
 * so "every joint in the table" and "every joint with a weight" are the same set there — a mutation
 * replacing one with the other left the whole client suite green. A hand-built mesh whose table
 * lists a joint nothing is bound to is the only thing that can separate them.
 */
class MeshWeightedJointsTest {

    /** One triangle, four influences per vertex, bound to whichever joints the caller names. */
    private static Mesh meshBoundTo(String[] skinTable, int[][] jointsPerVertex, float[][] weightsPerVertex) {
        int vertices = jointsPerVertex.length;
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv0 = new float[vertices * 2];
        byte[] joints = new byte[vertices * 4];
        float[] weights = new float[vertices * 4];
        for (int v = 0; v < vertices; v++) {
            for (int i = 0; i < 4; i++) {
                joints[v * 4 + i] = (byte) jointsPerVertex[v][i];
                weights[v * 4 + i] = weightsPerVertex[v][i];
            }
        }
        SubMesh submesh = new SubMesh(0, positions, normals, uv0, null, joints, weights, new int[] {0, 1, 2});
        Matrix4f[] bind = new Matrix4f[skinTable.length];
        for (int i = 0; i < bind.length; i++) {
            bind[i] = new Matrix4f();
        }
        return new Mesh("test", skinTable, bind, new SubMesh[] {submesh});
    }

    @Test
    void aJointInTheSkinTableThatNothingIsBoundToDoesNotCount() {
        // three joints in the table; every vertex is bound to Hip and Thigh, none to Helper
        Mesh mesh = meshBoundTo(
                new String[] {"Hip", "Thigh", "Helper"},
                new int[][] {{0, 1, 2, 2}, {0, 1, 2, 2}, {1, 0, 2, 2}},
                new float[][] {{0.6f, 0.4f, 0f, 0f}, {0.5f, 0.5f, 0f, 0f}, {1f, 0f, 0f, 0f}});

        Set<String> weighted = mesh.weightedJointNames(new HashSet<>());

        assertEquals(
                Set.of("Hip", "Thigh"),
                weighted,
                "Helper is in the skin table and carries no weight, so it is not skinned to");
        assertEquals(3, mesh.skinJointCount(), "and the table itself is untouched");
    }

    @Test
    void aStaticSubmeshContributesNothingRatherThanThrowing() {
        SubMesh unskinned =
                new SubMesh(0, new float[9], new float[9], new float[6], null, null, null, new int[] {0, 1, 2});
        Mesh mesh =
                new Mesh("static", new String[] {"Hip"}, new Matrix4f[] {new Matrix4f()}, new SubMesh[] {unskinned});

        assertEquals(Set.of(), mesh.weightedJointNames(new HashSet<>()));
    }

    /** The set is added to, so several meshes on one model answer together. */
    @Test
    void theAnswerIsAUnionAcrossMeshes() {
        Mesh body = meshBoundTo(
                new String[] {"Hip", "Spine"},
                new int[][] {{0, 0, 0, 0}, {0, 0, 0, 0}, {0, 0, 0, 0}},
                new float[][] {{1f, 0f, 0f, 0f}, {1f, 0f, 0f, 0f}, {1f, 0f, 0f, 0f}});
        Mesh hair = meshBoundTo(
                new String[] {"Head"},
                new int[][] {{0, 0, 0, 0}, {0, 0, 0, 0}, {0, 0, 0, 0}},
                new float[][] {{1f, 0f, 0f, 0f}, {1f, 0f, 0f, 0f}, {1f, 0f, 0f, 0f}});

        Set<String> weighted = new HashSet<>();
        body.weightedJointNames(weighted);
        hair.weightedJointNames(weighted);

        assertEquals(Set.of("Hip", "Head"), weighted);
    }
}
