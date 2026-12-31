package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * {@link CpuSkinner} blends a vertex's bones by the shares its weights are of their sum, negatives as none, as the GPU
 * does ({@code MeshStreams.quantiseWeights}): a mesh built in code need not sum to one (doc 95).
 */
class CpuSkinnerTest {

    /** Joint 0 where it was bound; joint 1 four blocks up. */
    private static final Matrix4f[] BONES = {new Matrix4f(), new Matrix4f().translation(0, 4, 0)};

    @Test
    void weightsThatDoNotSumToOneAreTakenAsShares() {
        Vector3f halfAndHalf = skin(new float[] {0.25f, 0.25f, 0f, 0f});
        assertTrue(
                halfAndHalf.distance(1, 2, 0) < 1e-5f,
                "a quarter on each is half on each: half way up, " + halfAndHalf);
        Vector3f heavy = skin(new float[] {1f, 3f, 0f, 0f});
        assertTrue(heavy.distance(1, 3, 0) < 1e-5f, "1 to 3 is a quarter and three quarters: " + heavy);
        Vector3f summed = skin(new float[] {0.5f, 0.5f, 0f, 0f});
        assertTrue(summed.distance(1, 2, 0) < 1e-5f, "control: summing to one is as it was, " + summed);
    }

    @Test
    void aNegativeWeightCountsAsNone() {
        Vector3f skinned = skin(new float[] {1f, -0.5f, 0f, 0f});
        assertTrue(skinned.distance(1, 0, 0) < 1e-5f, "all on joint 0, where it was bound: " + skinned);
    }

    @Test
    void aVertexWeighingNothingStaysAtTheOrigin() {
        Vector3f skinned = skin(new float[] {0f, 0f, 0f, 0f});
        assertTrue(skinned.length() < 1e-6f, "as on the GPU: " + skinned);
    }

    @Test
    void aFaceFlattenedAlongItsNormalFacesTheWayTheFlatSurfaceDoes() {
        Vector3f east = new Vector3f(1, 0, 0);
        Matrix4f flat = new Matrix4f().scaling(0, 1, 1);
        Vector3f skinned = normal(east, flat, flat);
        assertTrue(skinned.distance(1, 0, 0) < 1e-5f, "as on the GPU, and not up: " + skinned);
        Vector3f half = normal(east, flat, new Matrix4f().scaling(0.001f, 1, 1));
        assertTrue(half.distance(1, 0, 0) < 1e-5f, "blended of two bones as well: " + half);
        Vector3f point = normal(east, new Matrix4f().scaling(0), new Matrix4f().scaling(0));
        assertTrue(point.distance(0, 1, 0) < 1e-5f, "a point faces no way: up, " + point);
    }

    @Test
    void anyOtherNormalIsTheBonesBlendedTransformOfIt() {
        Matrix4f turned = new Matrix4f().rotationZ((float) Math.PI / 2).translate(3, 0, 0);
        Matrix4f stretched = new Matrix4f().scaling(4, 1, 1);
        Vector3f skinned = normal(new Vector3f(0.6f, 0.8f, 0), turned, stretched);
        // half of (-0.8, 0.6) and half of (2.4, 0.8)
        Vector3f expected = new Vector3f(0.8f, 0.7f, 0).normalize();
        assertTrue(skinned.distance(expected) < 1e-5f, "of unit length, and no translation in it: " + skinned);
    }

    /** That normal, skinned half by each. */
    private static Vector3f normal(Vector3f of, Matrix4f first, Matrix4f second) {
        float[] n = skin(new float[] {0.5f, 0.5f, 0f, 0f}, of, first, second).normals();
        return new Vector3f(n[0], n[1], n[2]);
    }

    /** One vertex at (1, 0, 0) on joints 0 and 1 with these weights, skinned by {@link #BONES}. */
    private static Vector3f skin(float[] weights) {
        float[] p = skin(weights, new Vector3f(0, 0, 1), BONES).positions();
        return new Vector3f(p[0], p[1], p[2]);
    }

    private static CpuSkinner skin(float[] weights, Vector3f normal, Matrix4f... bones) {
        SubMesh submesh = new SubMesh(
                0,
                new float[] {1, 0, 0, 1, 0, 0, 1, 0, 0},
                new float[] {normal.x, normal.y, normal.z, normal.x, normal.y, normal.z, normal.x, normal.y, normal.z},
                new float[6],
                null,
                new byte[] {0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0},
                new float[] {
                    weights[0], weights[1], weights[2], weights[3],
                    weights[0], weights[1], weights[2], weights[3],
                    weights[0], weights[1], weights[2], weights[3]
                },
                new int[] {0, 1, 2});
        Mesh mesh = new Mesh(
                "one", new String[] {"A", "B"}, new Matrix4f[] {new Matrix4f(), new Matrix4f()}, new SubMesh[] {submesh
                });
        SkinPalette palette = new SkinPalette(mesh);
        palette.update(bones);
        CpuSkinner skinner = new CpuSkinner();
        skinner.skin(submesh, palette);
        return skinner;
    }
}
