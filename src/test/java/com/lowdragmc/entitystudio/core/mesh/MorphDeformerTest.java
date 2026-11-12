package com.lowdragmc.entitystudio.core.mesh;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Applying morph weights — design doc 31 §3.3. */
class MorphDeformerTest {

    private static final float EPS = 1e-5f;

    /** Three vertices along X; {@code Smile} moves vertex 1, {@code Frown} moves vertices 0 and 1. */
    private static SubMesh mesh() {
        float[] positions = {0, 0, 0, 1, 0, 0, 2, 0, 0};
        float[] normals = {0, 1, 0, 0, 1, 0, 0, 1, 0};
        float[] uv0 = new float[6];
        int[] indices = {0, 1, 2};
        MorphTarget smile = new MorphTarget("Smile", new int[] {1}, new float[] {0, 2, 0}, null);
        MorphTarget frown = new MorphTarget(
                "Frown", new int[] {0, 1}, new float[] {0, -1, 0, 0, -4, 0}, new float[] {1, 0, 0, 1, 0, 0});
        return new SubMesh(0, positions, normals, uv0, null, null, null, indices, new MorphTarget[] {smile, frown});
    }

    private static float[][] deform(float... weights) {
        SubMesh mesh = mesh();
        float[] positions = new float[mesh.vertexCount() * 3];
        float[] normals = new float[mesh.vertexCount() * 3];
        MorphDeformer.deform(mesh, weights, positions, normals);
        return new float[][] {positions, normals};
    }

    @Test
    void atZeroWeightEveryVertexIsExactlyWhereTheMeshPutIt() {
        float[][] out = deform(0f, 0f);
        assertArrayEquals(new float[] {0, 0, 0, 1, 0, 0, 2, 0, 0}, out[0], EPS);
        assertArrayEquals(new float[] {0, 1, 0, 0, 1, 0, 0, 1, 0}, out[1], EPS);
    }

    @Test
    void afullWeightMovesOnlyTheVerticesThatShapeNames() {
        float[][] out = deform(1f, 0f);
        assertEquals(0f, out[0][1], EPS, "vertex 0 is not in Smile");
        assertEquals(2f, out[0][4], EPS, "vertex 1 moved by the whole delta");
        assertEquals(0f, out[0][7], EPS, "vertex 2 is not in Smile either");
    }

    @Test
    void halfAWeightIsHalfTheDelta() {
        assertEquals(1f, deform(0.5f, 0f)[0][4], EPS);
    }

    /** ⚠️ Two shapes on one vertex <b>add</b>: that is what makes expressions composable. */
    @Test
    void twoShapesOnOneVertexAddUp() {
        float[][] out = deform(1f, 1f);
        assertEquals(-1f, out[0][1], EPS, "vertex 0 only has Frown");
        assertEquals(-2f, out[0][4], EPS, "vertex 1 has Smile's +2 and Frown's -4");
    }

    @Test
    void aWeightBelowTheThresholdIsSkippedEntirely() {
        assertEquals(0f, deform(1e-5f, 0f)[0][4], EPS);
        assertFalse(MorphDeformer.anyActive(new float[] {0f, 1e-5f}));
        assertTrue(MorphDeformer.anyActive(new float[] {0f, 0.5f}));
        assertTrue(MorphDeformer.anyActive(new float[] {-0.5f}), "a negative weight is a weight");
    }

    /**
     * ⚠️ Normals are renormalised where a shape moved them — an accumulated normal is not a unit
     * vector, and lighting that drifts as a weight comes up is the symptom.
     */
    @Test
    void aMovedNormalComesBackNormalisedAndAnUntouchedOneIsLeftAlone() {
        float[][] out = deform(0f, 1f);
        float x = out[1][0], y = out[1][1], z = out[1][2];
        assertEquals(1f, (float) Math.sqrt(x * x + y * y + z * z), 1e-4f, "vertex 0's normal is unit");
        assertEquals(0.7071f, x, 1e-3f, "(1,1,0) normalised");
        assertArrayEquals(
                new float[] {0, 1, 0},
                new float[] {out[1][6], out[1][7], out[1][8]},
                EPS,
                "vertex 2 was not in either shape and is untouched, not renormalised");
    }

    @Test
    void aShapeWithoutNormalDeltasLeavesTheNormalsAlone() {
        float[][] out = deform(1f, 0f);
        assertArrayEquals(new float[] {0, 1, 0, 0, 1, 0, 0, 1, 0}, out[1], EPS);
    }

    @Test
    void aWeightArrayShorterThanTheTargetsIsTakenAsFarAsItGoes() {
        SubMesh mesh = mesh();
        float[] positions = new float[9];
        float[] normals = new float[9];
        MorphDeformer.deform(mesh, new float[] {1f}, positions, normals);
        assertEquals(2f, positions[4], EPS, "Smile applied");
        assertEquals(0f, positions[1], EPS, "and Frown, which the array did not mention, did not");
    }

    @Test
    void anOutputArrayTooSmallToHoldTheMeshIsRefused() {
        SubMesh mesh = mesh();
        assertThrows(
                IllegalArgumentException.class,
                () -> MorphDeformer.deform(mesh, new float[] {1f}, new float[3], new float[9]));
    }
}
