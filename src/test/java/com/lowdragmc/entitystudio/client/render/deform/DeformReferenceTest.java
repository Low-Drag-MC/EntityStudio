package com.lowdragmc.entitystudio.client.render.deform;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/**
 * <b>The oracle, judged.</b>
 *
 * <p>{@code DeformReference} is what the compute shader is compared against, so a defect in it does
 * not show up as a broken oracle — it shows up as a broken GPU. That is the worst failure mode a
 * test suite has: a red that points somewhere else entirely, and a green that means the two are
 * wrong in the same way.
 *
 * <p>So the reference is checked here against numbers worked out by hand, on transforms simple
 * enough to do in your head and awkward enough to catch the mistakes that matter — a translation
 * that would survive dropping the fourth column, a non-uniform scale that would survive a missing
 * renormalisation, and a split influence that would survive reading one weight twice.
 */
class DeformReferenceTest {

    private static final float EPS = 1e-5f;

    /** One vertex's worth of geometry stream: a position and a packed normal. */
    private static ByteBuffer geometry(float x, float y, float z, float nx, float ny, float nz) {
        ByteBuffer out = ByteBuffer.allocate(MeshStreams.GEOMETRY_STRIDE).order(ByteOrder.nativeOrder());
        out.putFloat(x).putFloat(y).putFloat(z);
        out.put(MeshStreams.packNormal(nx))
                .put(MeshStreams.packNormal(ny))
                .put(MeshStreams.packNormal(nz))
                .put((byte) 0);
        return out;
    }

    /** One vertex's worth of skin stream. */
    private static ByteBuffer skin(int[] joints, int[] weights) {
        ByteBuffer out = ByteBuffer.allocate(MeshStreams.SKIN_STRIDE).order(ByteOrder.nativeOrder());
        for (int joint : joints) {
            out.put((byte) joint);
        }
        for (int weight : weights) {
            out.put((byte) weight);
        }
        return out;
    }

    /** Three affine rows for one bone: the identity, translated. */
    private static float[] translation(float x, float y, float z) {
        return new float[] {1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z};
    }

    /** Three affine rows: a diagonal scale. */
    private static float[] scale(float x, float y, float z) {
        return new float[] {x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0};
    }

    private static float[] concat(float[]... bones) {
        float[] out = new float[bones.length * 12];
        for (int i = 0; i < bones.length; i++) {
            System.arraycopy(bones[i], 0, out, i * 12, 12);
        }
        return out;
    }

    @Test
    void aSingleBoneMovesTheVertexByExactlyItsTranslation() {
        float[] out = DeformReference.skin(
                geometry(1, 2, 3, 0, 0, 1),
                skin(new int[] {0, 0, 0, 0}, new int[] {255, 0, 0, 0}),
                translation(10, 20, 30),
                1);

        assertEquals(11f, out[0], EPS);
        assertEquals(
                22f,
                out[1],
                EPS,
                "⚠️ the fourth column is the translation. Dropping it leaves every bone a rotation "
                        + "about the rig origin, which for a character at the origin looks right");
        assertEquals(33f, out[2], EPS);
    }

    @Test
    void twoBonesAtHalfWeightLandHalfWayBetweenThem() {
        float[] out = DeformReference.skin(
                geometry(0, 0, 0, 0, 1, 0),
                skin(new int[] {0, 1, 0, 0}, new int[] {128, 127, 0, 0}),
                concat(translation(0, 0, 0), translation(8, 0, 0)),
                1);

        assertEquals(
                8f * 127f / 255f,
                out[0],
                EPS,
                "128/255 and 127/255, not a half each — the quantisation is part of what the GPU "
                        + "sees, and an oracle that rounded it away would forgive a real difference");
    }

    @Test
    void aWeightOfZeroContributesNothingEvenWhenItsJointIsSetToSomethingWild() {
        float[] out = DeformReference.skin(
                geometry(1, 0, 0, 0, 0, 1),
                skin(new int[] {0, 1, 1, 1}, new int[] {255, 0, 0, 0}),
                concat(translation(0, 0, 0), translation(1000, 1000, 1000)),
                1);

        assertEquals(
                1f,
                out[0],
                EPS,
                "an unused influence slot names SOME joint, and a kernel that read it anyway would "
                        + "drag every vertex towards whatever happened to be in slot one");
    }

    @Test
    void aNonUniformScaleLeavesTheNormalRenormalised() {
        float[] out = DeformReference.skin(
                geometry(0, 0, 0, 1, 1, 0),
                skin(new int[] {0, 0, 0, 0}, new int[] {255, 0, 0, 0}),
                scale(4f, 1f, 1f),
                1);

        int packed = Float.floatToRawIntBits(out[3]);
        float nx = DeformReference.unpackSnorm((byte) packed);
        float ny = DeformReference.unpackSnorm((byte) (packed >> 8));
        float length = (float) Math.sqrt(nx * nx + ny * ny);
        assertEquals(
                1f,
                length,
                0.02f,
                "a bone may be scaled, so the transformed normal is not a unit vector any more — "
                        + "left that way it lights the surface brighter the more the bone stretches");
        assertTrue(nx > ny, "and it leans towards the stretched axis, which is what the geometry did");
    }

    @Test
    void theNormalIsPackedBackTheWayTheStreamPacksIt() {
        float[] out = DeformReference.skin(
                geometry(0, 0, 0, 0, 0, -1),
                skin(new int[] {0, 0, 0, 0}, new int[] {255, 0, 0, 0}),
                translation(5, 0, 0),
                1);

        int packed = Float.floatToRawIntBits(out[3]);
        assertEquals(0, (byte) packed);
        assertEquals(0, (byte) (packed >> 8));
        assertEquals(
                -127,
                (byte) (packed >> 16),
                "the same convention MeshStreams.packNormal uses and GLSL's packSnorm4x8 uses, "
                        + "because all three have to agree for the comparison to mean anything");
    }

    @Test
    void everyVertexIsSkinnedByItsOwnInfluences() {
        ByteBuffer geometry =
                ByteBuffer.allocate(MeshStreams.GEOMETRY_STRIDE * 2).order(ByteOrder.nativeOrder());
        geometry.put(geometry(0, 0, 0, 0, 1, 0).array());
        geometry.put(geometry(0, 0, 0, 0, 1, 0).array());
        ByteBuffer skin = ByteBuffer.allocate(MeshStreams.SKIN_STRIDE * 2).order(ByteOrder.nativeOrder());
        skin.put(skin(new int[] {0, 0, 0, 0}, new int[] {255, 0, 0, 0}).array());
        skin.put(skin(new int[] {1, 0, 0, 0}, new int[] {255, 0, 0, 0}).array());

        float[] out = DeformReference.skin(geometry, skin, concat(translation(1, 0, 0), translation(0, 7, 0)), 2);

        assertEquals(1f, out[0], EPS);
        assertEquals(
                7f,
                out[1 * 4 + 1],
                EPS,
                "the second vertex reads the second vertex's influences — an offset that ignored "
                        + "the vertex index would skin the whole mesh like its first vertex");
    }

    @Test
    void theSignedPackingIsGlslsOwnConventionOnBothSides() {
        // ⚠️ Asserted on the helpers directly, because everything that uses them renormalises and
        // a wrong divisor round-trips perfectly through that. A mutation dividing by 128 survived
        // every other test in this file: -127/128 is 0.992, which normalises straight back to -1
        // and re-packs to -127.
        assertEquals(
                1f,
                DeformReference.unpackSnorm((byte) 127),
                EPS,
                "GLSL's unpackSnorm4x8 is clamp(b / 127, -1, 1), so the largest byte IS one — over "
                        + "128 it is 0.992, and every normal in the model is quietly short");
        assertEquals(-1f, DeformReference.unpackSnorm((byte) -127), EPS);
        assertEquals(0f, DeformReference.unpackSnorm((byte) 0), EPS);
        assertEquals(-1f, DeformReference.unpackSnorm((byte) -128), EPS, "clamped, not wrapped");

        assertEquals(127, DeformReference.packSnorm(1f));
        assertEquals(-127, DeformReference.packSnorm(-1f));
        assertEquals(127, DeformReference.packSnorm(2f), "clamped on the way in too");
        assertEquals(64, DeformReference.packSnorm(0.5f), "rounded, as packSnorm4x8 rounds");
    }

    @Test
    void theDistanceHelperMeasuresPositionsAndIgnoresThePackedNormal() {
        float[] a = {0, 0, 0, Float.intBitsToFloat(0x7F)};
        float[] b = {3, 4, 0, Float.intBitsToFloat(0x00)};

        assertEquals(
                5f,
                DeformReference.positionDistance(a, b, 0),
                EPS,
                "⚠️ positions only. A normal is eight bits a component, so two equivalent orders of "
                        + "operations can land a step apart and neither is wrong");
    }
}
