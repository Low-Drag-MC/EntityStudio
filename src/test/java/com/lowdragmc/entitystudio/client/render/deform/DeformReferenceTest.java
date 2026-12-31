package com.lowdragmc.entitystudio.client.render.deform;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.client.render.mesh.MeshStreams;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The oracle, judged.
 *
 * <p>{@code DeformReference} is what the compute shader is compared against, so a defect in it shows up as a broken
 * GPU: a red that points somewhere else, and a green that means both are wrong the same way.
 *
 * <p>So it is checked against numbers worked out by hand, on transforms simple enough to do in your head and awkward
 * enough to catch the mistakes that matter — a translation that would survive dropping the fourth column, a
 * non-uniform scale that would survive a missing renormalisation, a split influence that would survive reading one
 * weight twice.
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
    void aFaceFlattenedAlongItsNormalFacesTheWayTheFlatSurfaceDoes() {
        assertEquals(127, normalOf(scale(0f, 1f, 1f), 1, 0, 0));
        assertEquals(127 << 8, normalOf(scale(0f, 1f, 1f), 0, 1, 0), "the others as they are");
        // flat in the plane of z and of x = y, that plane's normal
        float[] slanted = {0.5f, 0.5f, 0, 0, 0.5f, 0.5f, 0, 0, 0, 0, 1, 0};
        assertEquals(90 | (-90 & 0xFF) << 8, normalOf(slanted, 1, -1, 0));
        assertEquals(127 << 8, normalOf(scale(0f, 0f, 0f), 1, 0, 0), "a point faces no way: up");
    }

    /** Bound any way round, the 8 bits of a normal are off its bone's axis, which is all that is left of it then. */
    @Test
    void aFlattenedFaceDoesSoHoweverItsBoneIsTurned() {
        for (int degrees = 0; degrees < 360; degrees += 5) {
            Quaternionf bound = turned(degrees);
            Vector3f normal = bound.transform(new Vector3f(1, 0, 0));

            assertFaces(normal, alongBound(bound, 0f), normal, "flat, bound at " + degrees);
            assertFaces(normal, alongBound(bound, 0.001f), normal, "nearly flat, bound at " + degrees);
            assertFaces(
                    normal.negate(new Vector3f()),
                    alongBound(bound, -0.001f),
                    normal,
                    "nearly flat and mirrored, bound at " + degrees);
        }
    }

    @Test
    void aThinBoneIsNotAFlatOne() {
        for (int degrees = 0; degrees < 360; degrees += 5) {
            Quaternionf bound = turned(degrees);
            Matrix4f thin = alongBound(bound, 0.01f);
            Vector3f normal = bound.transform(new Vector3f(1, 0, 0));
            Vector3f stored = new Vector3f(stored(normal.x), stored(normal.y), stored(normal.z));

            assertFaces(thin.transformDirection(stored).normalize(), thin, normal, "bound at " + degrees);
        }
    }

    @Test
    void whatIsLeftOfABoneFlattenedAlongTwoAxesFacesNoWay() {
        for (int degrees = 0; degrees < 360; degrees += 5) {
            Quaternionf bound = turned(degrees);
            Matrix4f line = new Matrix4f().rotate(bound).scale(0f, 0f, 1f).rotate(bound.conjugate(new Quaternionf()));
            Vector3f normal = bound.transform(new Vector3f(1, 0, 0));

            assertEquals(127 << 8, normalOf(rows(line), normal.x, normal.y, normal.z), "bound at " + degrees);
        }
    }

    private static Quaternionf turned(int degrees) {
        return new Quaternionf().rotationXYZ((float) Math.toRadians(degrees), 0.4f, (float) Math.toRadians(30));
    }

    /** Scaled along the x axis of a bone bound that way round. */
    private static Matrix4f alongBound(Quaternionf bound, float scale) {
        return new Matrix4f().rotate(bound).scale(scale, 1f, 1f).rotate(bound.conjugate(new Quaternionf()));
    }

    private static float[] rows(Matrix4f m) {
        return new float[] {
            m.m00(), m.m10(), m.m20(), m.m30(), m.m01(), m.m11(), m.m21(), m.m31(), m.m02(), m.m12(), m.m22(), m.m32()
        };
    }

    private static float stored(float component) {
        return DeformReference.unpackSnorm(MeshStreams.packNormal(component));
    }

    private static void assertFaces(Vector3f expected, Matrix4f pose, Vector3f normal, String what) {
        int packed = normalOf(rows(pose), normal.x, normal.y, normal.z);
        for (int axis = 0; axis < 3; axis++) {
            assertEquals(expected.get(axis) * 127, (byte) (packed >> axis * 8), 1.5f, what + ", axis " + axis);
        }
    }

    private static int normalOf(float[] palette, float x, float y, float z) {
        float[] out = DeformReference.skin(
                geometry(0, 0, 0, x, y, z), skin(new int[] {0, 0, 0, 0}, new int[] {255, 0, 0, 0}), palette, 1);
        return Float.floatToRawIntBits(out[3]);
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
        // Asserted on the helpers directly: everything that uses them renormalises, and a wrong divisor round-trips
        // through that — dividing by 128 survived every other test here (-127/128 is 0.992, which normalises back to
        // -1 and re-packs to -127).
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
