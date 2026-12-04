package com.lowdragmc.entitystudio.client.render.iris;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import org.junit.jupiter.api.Test;

/**
 * The tangent basis and UV midpoints a shader pack reads off our meshes.
 *
 * <p>This arithmetic decides how every normal-mapping pack lights our characters, and without this file nothing
 * asserted it (doc 37 Q5). A wrong tangent does not look broken: it looks like a normal map applied at the wrong
 * angle, which reads as the texture's fault.
 *
 * <p>All pure, so none of it needs a GL context or a pack.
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
    void packBitangentRunsWithIncreasingV() {
        // A pack builds its bitangent as cross(tangent, normal) * w, and Iris's block tangents make that increasing V,
        // down the texture, where LabPBR's green points. Backwards, every normal map is lit upside down, not broken.
        assertEquals(1f, packBitangentY(quad()), 0.02f);
        // V running the other way is a mirrored unwrap: only w may change
        assertEquals(-1f, packBitangentY(quad(new float[] {0, 1, 1, 1, 1, 0, 0, 0})), 0.02f);
    }

    /** The y of {@code cross(tangent, normal) * w} at the first vertex of a quad facing +Z: {@code -tangent.x * w}. */
    private static float packBitangentY(SubMesh quad) {
        byte[] tangents = IrisExtraStream.tangents(quad);
        return -unorm(tangents[0]) * unorm(tangents[3]);
    }

    @Test
    void tangentStaysPerpendicularToTheNormal() {
        // The Gram-Schmidt step guarantees this, and a pack's TBN matrix cannot survive losing it: a tangent leaning
        // out of the surface tilts the whole basis, and the lighting error moves with the camera like a shading bug.
        //
        // The normal has to lean along U, or this asserts nothing: a normal already perpendicular to the raw tangent
        // makes the projection a no-op, and the first version passed with Gram-Schmidt removed. A smooth-shaded mesh
        // is exactly this case: its vertex normals are averages, not the face's.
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
        // The answer that matters is "something unit-length and perpendicular", not any particular direction: a zero
        // tangent makes the pack's bitangent NaN, which paints the surface black on some drivers and white on others.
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
        // Not (0,0): a coordinate pointing at the origin of the texture is a real place, and a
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
