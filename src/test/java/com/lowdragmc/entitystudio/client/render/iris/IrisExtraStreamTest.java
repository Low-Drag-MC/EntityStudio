package com.lowdragmc.entitystudio.client.render.iris;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.junit.jupiter.api.Test;

/**
 * The tangent basis and UV midpoints a shader pack reads off our meshes.
 *
 * <p>⚠️ Until this file existed, doc 37 Q5 was literally "nothing asserts that this is right" — 261
 * lines of arithmetic that decides how every normal-mapping pack lights our characters, verified
 * only by the character not looking obviously broken. A wrong tangent does not look broken: it looks
 * like a normal map applied at the wrong angle, which reads as the texture's fault.
 *
 * <p>It is all pure, so none of this needs a GL context or a pack.
 */
class IrisExtraStreamTest {

    /** A unit quad on the XY plane, normals +Z, UVs running with X and Y. Two triangles. */
    private static SubMesh quad(float[] uv0) {
        float[] positions = {
            0, 0, 0,
            1, 0, 0,
            1, 1, 0,
            0, 1, 0,
        };
        float[] normals = {
            0, 0, 1,
            0, 0, 1,
            0, 0, 1,
            0, 0, 1,
        };
        int[] indices = {0, 1, 2, 0, 2, 3};
        return new SubMesh(0, positions, normals, uv0, null, null, null, indices);
    }

    private static SubMesh quad() {
        return quad(new float[] {0, 0, 1, 0, 1, 1, 0, 1});
    }

    private static float unorm(byte b) {
        return b / 127f;
    }

    @Test
    void tangentFollowsIncreasingU() {
        byte[] tangents = IrisExtraStream.tangents(quad());
        for (int v = 0; v < 4; v++) {
            int t = v * 4;
            assertEquals(1f, unorm(tangents[t]), 0.02f, "vertex " + v + " tangent x");
            assertEquals(0f, unorm(tangents[t + 1]), 0.02f, "vertex " + v + " tangent y");
            assertEquals(0f, unorm(tangents[t + 2]), 0.02f, "vertex " + v + " tangent z");
        }
    }

    @Test
    void handednessFlipsWhenTheUnwrapIsMirrored() {
        // V running the other way is a mirrored unwrap, and the only thing that may change is the
        // sign in w — a pack builds its bitangent as cross(tangent, normal) * w, so getting this
        // backwards inverts the lighting of every normal-mapped surface rather than breaking it
        byte[] straight = IrisExtraStream.tangents(quad());
        byte[] mirrored = IrisExtraStream.tangents(quad(new float[] {0, 1, 1, 1, 1, 0, 0, 0}));

        assertEquals(1f, unorm(straight[3]), 0.02f);
        assertEquals(-1f, unorm(mirrored[3]), 0.02f);
    }

    @Test
    void tangentStaysPerpendicularToTheNormal() {
        // ⚠️ The Gram-Schmidt step is what guarantees this, and it is the one property a pack's TBN
        // matrix cannot survive losing: a tangent leaning out of the surface tilts the whole basis,
        // and the resulting lighting error moves with the camera, which reads as a shading bug.
        //
        // ⚠️⚠️ THE NORMAL HAS TO LEAN ALONG U, or this test asserts nothing. The first version used
        // a normal already perpendicular to the raw tangent, which makes the projection a no-op —
        // it passed, and a mutation removing Gram-Schmidt passed with it. A smooth-shaded mesh is
        // exactly this case: its vertex normals are averages, not the face's.
        float[] positions = {
            0, 0, 0,
            1, 0, 0,
            1, 1, 0,
            0, 1, 0,
        };
        float leaning = (float) (1 / Math.sqrt(2));
        float[] normals = new float[12];
        for (int v = 0; v < 4; v++) {
            normals[v * 3] = leaning; // ← along the U direction, so the projection has work
            normals[v * 3 + 1] = 0f;
            normals[v * 3 + 2] = leaning;
        }
        SubMesh submesh =
                new SubMesh(0, positions, normals, new float[] {0, 0, 1, 0, 1, 1, 0, 1}, null, null, null, new int[] {
                    0, 1, 2, 0, 2, 3
                });

        byte[] tangents = IrisExtraStream.tangents(submesh);
        for (int v = 0; v < 4; v++) {
            int t = v * 4;
            float dot = unorm(tangents[t]) * normals[v * 3]
                    + unorm(tangents[t + 1]) * normals[v * 3 + 1]
                    + unorm(tangents[t + 2]) * normals[v * 3 + 2];
            assertEquals(0f, dot, 0.03f, "vertex " + v + " tangent is not perpendicular");
        }
    }

    @Test
    void aMeshWithNoUnwrapGetsAUsableTangentRatherThanZeroOrNaN() {
        // Every vertex on the same UV is zero area in UV space, so Lengyel's accumulation is 0/0.
        // ⚠️ The answer that matters is "something unit-length and perpendicular", not any
        // particular direction: a zero tangent makes the pack's bitangent NaN, and a NaN in a TBN
        // paints the surface black on some drivers and white on others.
        byte[] tangents = IrisExtraStream.tangents(quad(new float[] {0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f}));

        for (int v = 0; v < 4; v++) {
            int t = v * 4;
            float x = unorm(tangents[t]);
            float y = unorm(tangents[t + 1]);
            float z = unorm(tangents[t + 2]);
            assertEquals(
                    1f, (float) Math.sqrt(x * x + y * y + z * z), 0.03f, "vertex " + v + " tangent is not unit length");
            assertEquals(0f, z, 0.03f, "vertex " + v + " tangent left the surface");
            assertNotEquals(0f, Math.abs(x) + Math.abs(y), "vertex " + v + " tangent is zero");
        }
    }

    @Test
    void theMidpointIsAveragedOverTheTrianglesSharingAVertex() {
        // vertices 0 and 2 belong to both triangles, 1 and 3 to one each — so the shared ones get
        // the mean of two centroids and the others get their own triangle's
        float[] mid = IrisExtraStream.midTexCoords(quad());

        float centroidA = (0 + 1 + 1) / 3f; // triangle 0,1,2 in u
        float centroidB = (0 + 1 + 0) / 3f; // triangle 0,2,3 in u
        assertEquals((centroidA + centroidB) / 2f, mid[0], 1e-5f, "shared vertex 0");
        assertEquals(centroidA, mid[1 * 2], 1e-5f, "vertex 1 is in one triangle");
        assertEquals(centroidB, mid[3 * 2], 1e-5f, "vertex 3 is in the other");
    }

    @Test
    void aVertexNoTriangleUsesKeepsItsOwnCoordinate() {
        // ⚠️ Not (0,0): a coordinate pointing at the origin of the texture is a real place, and a
        // pack computing texCoord - midCoord from it gets an offset the size of the whole UV space.
        float[] uv0 = {0, 0, 1, 0, 1, 1, 0.3f, 0.7f};
        SubMesh submesh = new SubMesh(
                0,
                new float[] {0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0},
                new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1},
                uv0,
                null,
                null,
                null,
                new int[] {0, 1, 2});

        float[] mid = IrisExtraStream.midTexCoords(submesh);
        assertEquals(0.3f, mid[3 * 2], 1e-5f);
        assertEquals(0.7f, mid[3 * 2 + 1], 1e-5f);
    }

    @Test
    void theStrideMatchesWhatIsWritten() {
        assertEquals(12, IrisExtraStream.STRIDE);
        assertEquals(0, IrisExtraStream.MID_TEX_OFFSET);
        assertEquals(8, IrisExtraStream.TANGENT_OFFSET);
        assertEquals(4 * 12, IrisExtraStream.bytesFor(4));
    }
}
