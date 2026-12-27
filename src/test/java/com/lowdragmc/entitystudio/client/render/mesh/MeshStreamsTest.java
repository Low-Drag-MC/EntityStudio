package com.lowdragmc.entitystudio.client.render.mesh;

import static org.junit.jupiter.api.Assertions.*;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshLod;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/**
 * The split of a mesh into three GPU streams — every byte of it, without a graphics context.
 *
 * <p>Arithmetic that fails quietly: a stride off by four draws a model made of noise, a weight quantisation summing
 * to 256 inflates a character by half a percent, and a byte order read back through the buffer that wrote it agrees
 * with itself whatever GL would make of it. None of those throws.
 */
class MeshStreamsTest {

    private static final float EPS = 1e-6f;

    /** Two vertices, enough for a stride to be observable, with distinct values in every channel. */
    private static SubMesh submesh(int materialSlot, boolean skinned, boolean coloured) {
        float[] positions = {1, 2, 3, 4, 5, 6};
        float[] normals = {1, 0, 0, 0, -1, 0};
        float[] uv0 = {0.25f, 0.5f, 0.75f, 1f};
        byte[] colors = coloured
                ? new byte[] {
                    (byte) 10, (byte) 20, (byte) 30, (byte) 40,
                    (byte) 50, (byte) 60, (byte) 70, (byte) 80
                }
                : null;
        byte[] joints = skinned ? new byte[] {1, 2, 3, 4, 5, 6, 7, 8} : null;
        float[] weights = skinned ? new float[] {0.25f, 0.25f, 0.25f, 0.25f, 1f, 0f, 0f, 0f} : null;
        int[] indices = {0, 1, 0};
        return new SubMesh(materialSlot, positions, normals, uv0, colors, joints, weights, indices);
    }

    private static Mesh mesh(SubMesh... submeshes) {
        boolean skinned = false;
        for (SubMesh submesh : submeshes) {
            skinned |= submesh.isSkinned();
        }
        String[] joints = skinned ? new String[] {"a", "b", "c", "d", "e", "f", "g", "h", "i"} : new String[0];
        Matrix4f[] binds = new Matrix4f[joints.length];
        Arrays.setAll(binds, i -> new Matrix4f());
        return new Mesh("m", joints, binds, submeshes);
    }

    private static ByteBuffer buffer(int bytes) {
        return ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder());
    }

    // ============================================================ sections

    @Test
    void sectionsAccumulateAcrossSubmeshes() {
        MeshStreams streams = new MeshStreams(mesh(submesh(0, false, false), submesh(3, false, false)));

        MeshSection first = streams.section(0);
        MeshSection second = streams.section(1);
        assertEquals(0, first.baseVertex());
        assertEquals(0, first.indexOffset());
        assertEquals(2, second.baseVertex(), "the second submesh starts where the first ended");
        assertEquals(3, second.indexOffset());
        assertEquals(3, second.materialSlot(), "the slot is the submesh's own, not its position");
        assertEquals(4, streams.vertexCount());
        assertEquals(6, streams.indexCount());
        assertEquals(12L, second.indexByteOffset());
    }

    @Test
    void aSectionKnowsWhetherItAloneIsSkinned() {
        MeshStreams streams = new MeshStreams(mesh(submesh(0, true, false), submesh(1, false, false)));

        assertTrue(streams.section(0).skinned());
        assertFalse(
                streams.section(1).skinned(),
                "a rigged model routinely carries an unweighted prop submesh, and a deformation "
                        + "pass that took the mesh's word for it would move that prop by joint 0");
        assertTrue(streams.isSkinned(), "while the mesh as a whole has a skin stream");
    }

    /** Level after level behind the mesh's own sections: other indices over the same vertices. */
    @Test
    void aCoarserLevelsSectionsAreOverTheMeshsVertices() {
        SubMesh first = submesh(0, false, false), second = submesh(3, false, false);
        Mesh mesh = mesh(first, second)
                .withLods(
                        new MeshLod(new int[][] {{1, 0, 1, 0, 0, 1}, {0, 0, 1}}, 0.1f),
                        new MeshLod(new int[][] {{}, {1, 1, 0}}, 0.2f));
        MeshStreams streams = new MeshStreams(mesh);

        assertEquals(2, streams.submeshCount());
        assertEquals(6, streams.sections().length);
        assertEquals(4, streams.vertexCount(), "the vertices are in the streams once");
        assertEquals(6 + 9 + 3, streams.indexCount());
        assertSame(streams.section(3), streams.section(1, 1));
        assertEquals(3, streams.section(1, 1).index());
        assertEquals(3, streams.section(1, 1).materialSlot());
        assertEquals(2, streams.section(1, 1).baseVertex());
        assertEquals(12, streams.section(1, 1).indexOffset());
        assertEquals(0, streams.section(2, 0).indexCount(), "one nothing is left of keeps its place");
        assertEquals(0, streams.section(2, 0).baseVertex());
        assertEquals(15, streams.section(2, 1).indexOffset());

        ByteBuffer out = buffer(streams.indexBytes());
        streams.writeIndices(mesh, out);
        out.flip();
        int[] written = new int[streams.indexCount()];
        out.asIntBuffer().get(written);
        assertArrayEquals(new int[] {0, 1, 0, 0, 1, 0, 1, 0, 1, 0, 0, 1, 0, 0, 1, 1, 1, 0}, written);

        ByteBuffer geometry = buffer(streams.geometryBytes());
        streams.writeGeometry(mesh, geometry, null);
        assertEquals(streams.geometryBytes(), geometry.position());

        float[] centroids = streams.centroids(mesh);
        assertEquals(streams.indexCount(), centroids.length);
        assertEquals((4f + 1f + 4f) / 3f, centroids[6], EPS, "level 1's first triangle, after the mesh's two");
        assertEquals((4f + 4f + 1f) / 3f, centroids[15], EPS, "level 2's only one");
    }

    // ============================================================ stream sizes

    @Test
    void aStaticMeshAllocatesNoSkinStream() {
        MeshStreams streams = new MeshStreams(mesh(submesh(0, false, false)));

        assertFalse(streams.isSkinned());
        assertEquals(
                0,
                streams.skinBytes(),
                "the single interleaved format this replaced made every static vertex carry a joint "
                        + "index and four weights, pinned to joint 0 — eight bytes a vertex to say "
                        + "it has no bones");
        assertEquals(2 * MeshStreams.GEOMETRY_STRIDE, streams.geometryBytes());
        assertEquals(2 * MeshStreams.STATIC_STRIDE, streams.staticBytes());
        assertEquals(3 * Integer.BYTES, streams.indexBytes());
    }

    @Test
    void theThreeStreamsAreSmallerThanTheOneTheyReplace() {
        assertEquals(
                36,
                MeshStreams.GEOMETRY_STRIDE + MeshStreams.STATIC_STRIDE + MeshStreams.SKIN_STRIDE,
                "44 bytes a vertex before — float weights were 16 of them. What matters more is "
                        + "that a deformed draw binds only the 12 static ones");
    }

    // ============================================================ geometry stream

    @Test
    void theGeometryStreamIsPositionThenAPackedNormal() {
        Mesh mesh = mesh(submesh(0, false, false));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = buffer(streams.geometryBytes());
        streams.writeGeometry(mesh, out, null);

        assertEquals(streams.geometryBytes(), out.position(), "wrote exactly the stream's length");
        out.flip();
        assertEquals(1f, out.getFloat(), EPS);
        assertEquals(2f, out.getFloat(), EPS);
        assertEquals(3f, out.getFloat(), EPS);
        assertEquals(127, out.get(), "+1 is the largest positive the byte convention carries");
        assertEquals(0, out.get());
        assertEquals(0, out.get());
        assertEquals(0, out.get(), "the fourth byte is padding, so the stride stays 16");
        assertEquals(4f, out.getFloat(), EPS);
        out.position(MeshStreams.GEOMETRY_STRIDE + 12);
        assertEquals(0, out.get());
        assertEquals(-127, out.get(), "and -1 the largest negative");
    }

    @Test
    void deformedPositionsReplaceTheSubmeshsOwnPerSubmesh() {
        Mesh mesh = mesh(submesh(0, false, false), submesh(1, false, false));
        MeshStreams streams = new MeshStreams(mesh);
        MeshStreams.Deformed[] deformed = new MeshStreams.Deformed[2];
        deformed[0] = new MeshStreams.Deformed(new float[] {9, 9, 9, 9, 9, 9}, new float[] {0, 0, 1, 0, 0, 1});

        ByteBuffer out = buffer(streams.geometryBytes());
        streams.writeGeometry(mesh, out, deformed);
        out.flip();

        assertEquals(9f, out.getFloat(), EPS, "the first submesh took its deformed copy");
        out.position(2 * MeshStreams.GEOMETRY_STRIDE);
        assertEquals(
                1f,
                out.getFloat(),
                EPS,
                "and the second, whose entry is null, kept its own — a face with one shape driven "
                        + "must not drag the rest of the model with it");
    }

    @Test
    void normalsAreClampedBeforeTheyArePacked() {
        assertEquals(
                127,
                MeshStreams.packNormal(1.5f),
                "a denormalised normal would wrap to a " + "negative byte and light the face from behind");
        assertEquals(-127, MeshStreams.packNormal(-2f));
        assertEquals(0, MeshStreams.packNormal(0f));
        assertEquals(64, MeshStreams.packNormal(0.5f), "rounded, not truncated");
    }

    // ============================================================ static stream

    @Test
    void aMeshWithoutVertexColoursWritesOpaqueWhite() {
        Mesh mesh = mesh(submesh(0, false, false));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = buffer(streams.staticBytes());
        streams.writeStatic(mesh, out);
        out.flip();

        assertEquals(0.25f, out.getFloat(), EPS);
        assertEquals(0.5f, out.getFloat(), EPS);
        for (int channel = 0; channel < 4; channel++) {
            assertEquals(
                    0xFF,
                    out.get() & 0xFF,
                    "white is the identity for the multiply the shader does, so a mesh with no "
                            + "colours costs the shader nothing to support");
        }
    }

    @Test
    void vertexColoursReachTheGpuAtAll() {
        Mesh mesh = mesh(submesh(0, false, true));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = buffer(streams.staticBytes());
        streams.writeStatic(mesh, out);
        out.flip();
        out.position(8);

        assertEquals(
                10,
                out.get() & 0xFF,
                "the interleaved format had no room for colour, so the CPU submission path applied "
                        + "it and the GPU path silently dropped it — one model, two appearances, "
                        + "decided by which path happened to draw it");
        assertEquals(20, out.get() & 0xFF);
        assertEquals(30, out.get() & 0xFF);
        assertEquals(40, out.get() & 0xFF);
    }

    // ============================================================ skin stream

    @Test
    void skinWeightsQuantiseToExactlyFullInfluence() {
        Mesh mesh = mesh(submesh(0, true, false));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = buffer(streams.skinBytes());
        streams.writeSkin(mesh, out);
        out.flip();

        assertEquals(1, out.get(), "joint indices ride through unchanged");
        out.position(4);
        int sum = 0;
        for (int i = 0; i < 4; i++) {
            sum += out.get() & 0xFF;
        }
        assertEquals(
                255,
                sum,
                "four weights of a quarter each round to 64 and sum to 256 — a "
                        + "vertex held harder than fully is pushed away from every bone that holds it");
    }

    @Test
    void anUnskinnedSubmeshInsideARiggedModelIsHeldRigidlyByTheFirstJoint() {
        Mesh mesh = mesh(submesh(0, true, false), submesh(1, false, false));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = buffer(streams.skinBytes());
        streams.writeSkin(mesh, out);
        out.flip();
        out.position(2 * MeshStreams.SKIN_STRIDE); // past the skinned submesh's two vertices

        assertEquals(0, out.get());
        out.position(2 * MeshStreams.SKIN_STRIDE + 4);
        assertEquals(
                255,
                out.get() & 0xFF,
                "it has to write something — the stream is one array across the mesh — and zero "
                        + "weight everywhere would collapse it onto the rig's origin");
    }

    @Test
    void quantisationSpreadsTheRemainderToWhoeverLostMost() {
        byte[] out = new byte[4];

        MeshStreams.quantiseWeights(new float[] {0.25f, 0.25f, 0.25f, 0.25f}, 0, out);
        assertArrayEquals(new byte[] {64, 64, 64, 63}, out);

        MeshStreams.quantiseWeights(new float[] {1f, 0f, 0f, 0f}, 0, out);
        assertArrayEquals(new byte[] {(byte) 255, 0, 0, 0}, out);

        MeshStreams.quantiseWeights(new float[] {0.5f, 0.5f, 0f, 0f}, 0, out);
        assertArrayEquals(new byte[] {(byte) 128, 127, 0, 0}, out);

        MeshStreams.quantiseWeights(new float[] {0.1f, 0.2f, 0.3f, 0.4f}, 0, out);
        assertEquals(255, (out[0] & 0xFF) + (out[1] & 0xFF) + (out[2] & 0xFF) + (out[3] & 0xFF));
        assertEquals(102, out[3] & 0xFF, "the largest influence stays the largest");
    }

    @Test
    void weightsThatDoNotSumToOneAreNormalisedFirst() {
        byte[] out = new byte[4];
        MeshStreams.quantiseWeights(new float[] {2f, 2f, 0f, 0f}, 0, out);
        assertArrayEquals(
                new byte[] {(byte) 128, 127, 0, 0},
                out,
                "an exporter is not obliged to normalise, and a sum of four would otherwise "
                        + "quantise to four times the influence");
    }

    @Test
    void aVertexWithNoInfluenceIsLeftWithNone() {
        byte[] out = {1, 2, 3, 4};
        MeshStreams.quantiseWeights(new float[] {0f, 0f, 0f, 0f}, 0, out);
        assertArrayEquals(
                new byte[] {0, 0, 0, 0},
                out,
                "which collapses it onto the rig origin at draw — wrong, pre-existing, and the "
                        + "importer's to fix rather than the quantiser's");
    }

    @Test
    void weightsAreReadFromTheOffsetTheyWereGiven() {
        byte[] out = new byte[4];
        MeshStreams.quantiseWeights(new float[] {9f, 9f, 9f, 9f, 1f, 0f, 0f, 0f}, 4, out);
        assertArrayEquals(
                new byte[] {(byte) 255, 0, 0, 0},
                out,
                "the offset is a vertex stride into a flat array; ignoring it would skin every "
                        + "vertex like the first one");
    }

    // ============================================================ indices

    @Test
    void indicesStaySubmeshLocal() {
        Mesh mesh = mesh(submesh(0, false, false), submesh(1, false, false));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer out = buffer(streams.indexBytes());
        streams.writeIndices(mesh, out);
        out.flip();
        out.position(3 * Integer.BYTES);

        assertEquals(
                0,
                out.getInt(),
                "the second submesh's first index is still 0. The draw adds its base vertex, which "
                        + "GL also adds to gl_VertexID — bake the offset in and a shader that pulls "
                        + "a stream by vertex id disagrees with the one that fetches attributes");
    }

    // ============================================================ the silent one

    @Test
    void aBufferInTheWrongByteOrderIsRefused() {
        Mesh mesh = mesh(submesh(0, true, true));
        MeshStreams streams = new MeshStreams(mesh);
        ByteBuffer wrong = ByteBuffer.allocate(streams.geometryBytes()).order(ByteOrder.BIG_ENDIAN);

        assertThrows(IllegalArgumentException.class, () -> streams.writeGeometry(mesh, wrong, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> streams.writeStatic(
                        mesh, ByteBuffer.allocate(streams.staticBytes()).order(ByteOrder.BIG_ENDIAN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> streams.writeSkin(
                        mesh, ByteBuffer.allocate(streams.skinBytes()).order(ByteOrder.BIG_ENDIAN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> streams.writeIndices(
                        mesh, ByteBuffer.allocate(streams.indexBytes()).order(ByteOrder.BIG_ENDIAN)));
    }

    @Test
    void aCentroidIsTheAverageOfItsTrianglesCorners() {
        // the fixture's one triangle is indices {0, 1, 0} over positions (1,2,3) and (4,5,6),
        // so two corners at the first vertex and one at the second
        Mesh mesh = mesh(submesh(0, false, false));
        float[] centroids = new MeshStreams(mesh).centroids(mesh);

        assertEquals(3, centroids.length, "one triangle, three floats");
        assertEquals((1f + 4f + 1f) / 3f, centroids[0], 1e-6f);
        assertEquals((2f + 5f + 2f) / 3f, centroids[1], 1e-6f);
        assertEquals((3f + 6f + 3f) / 3f, centroids[2], 1e-6f);
    }

    @Test
    void centroidsRunAcrossEverySubmeshInSectionOrder() {
        // The layout a sort indexes into: one entry per triangle of the whole mesh, submeshes concatenated in section
        // order. A per-submesh array would need the caller to know which is which — the section offsets' job already.
        Mesh mesh = mesh(submesh(0, false, false), submesh(1, false, false));
        MeshStreams streams = new MeshStreams(mesh);

        assertEquals(6, streams.centroids(mesh).length, "two triangles now");
        assertEquals(2, streams.indexCount() / 3);
        assertArrayEquals(
                Arrays.copyOfRange(streams.centroids(mesh), 0, 3),
                Arrays.copyOfRange(streams.centroids(mesh), 3, 6),
                "the two submeshes are identical, so their centroids must be too");
    }

    @Test
    void centroidsAreComputedOnceAndKept() {
        // sorting asks for them every time it re-sorts; recomputing a hundred-thousand-triangle
        // model's centroids on each would undo the point of sorting on a threshold
        Mesh mesh = mesh(submesh(0, false, false));
        MeshStreams streams = new MeshStreams(mesh);
        assertSame(streams.centroids(mesh), streams.centroids(mesh));
    }
}
