package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The only vertex data a shader pack wants that we do not already have.
 *
 * <p>Iris compiles every entity program against {@code IrisVertexFormats.ENTITY}, whose nine
 * attributes we can supply from three places:
 *
 * <pre>
 *   Position, Normal       ← the geometry stream we already upload, or a deformation pool slot
 *   UV0, Color             ← the static stream we already upload
 *   UV1, UV2, iris_Entity   ← per SUBJECT, not per vertex: constant vertex attributes at draw time
 *   mc_midTexCoord, at_tangent ← here
 * </pre>
 *
 * <p>So this is 12 bytes a vertex, written once per mesh and shared by every subject of it; nothing is converted or
 * copied per frame. The three-stream split ({@code MeshStreams}) reaches a pack's format by adding a stream rather
 * than rewriting one.
 *
 * <pre>
 *   mc_midTexCoord  2 x float   8B
 *   at_tangent      4 x byte    4B
 *                              ----
 *                               12B
 * </pre>
 *
 * <p>No GL and no Iris types, so a test can hold the tangent basis to an exact answer instead of a screenshot.
 */
public final class IrisExtraStream {

    /** mc_midTexCoord (2 x float) + at_tangent (4 x byte, normalised). */
    public static final int STRIDE = 12;

    public static final int MID_TEX_OFFSET = 0;
    public static final int TANGENT_OFFSET = 8;

    private IrisExtraStream() {}

    public static int bytesFor(int vertexCount) {
        return vertexCount * STRIDE;
    }

    /**
     * Writes the stream for a whole mesh, submesh by submesh, in the same section order the other
     * streams use — so one base vertex indexes all of them.
     */
    public static void write(Mesh mesh, ByteBuffer out) {
        if (out.order() != ByteOrder.nativeOrder()) {
            throw new IllegalArgumentException("vertex data must be in native byte order");
        }
        for (int s = 0; s < mesh.submeshCount(); s++) {
            int[][] coarser = new int[mesh.lodCount()][];
            for (int level = 1; level <= coarser.length; level++) {
                coarser[level - 1] = mesh.indices(level, s);
            }
            writeSubMesh(mesh.submesh(s), coarser, out);
        }
    }

    private static void writeSubMesh(SubMesh submesh, int[][] coarser, ByteBuffer out) {
        float[] midTex = midTexCoords(submesh);
        byte[] tangents = tangents(submesh, coarser);
        for (int v = 0; v < submesh.vertexCount(); v++) {
            out.putFloat(midTex[v * 2]).putFloat(midTex[v * 2 + 1]);
            int t = v * 4;
            out.put(tangents[t]).put(tangents[t + 1]).put(tangents[t + 2]).put(tangents[t + 3]);
        }
    }

    /** How far past a vertex's own UV its tile centre is: half the tile a pack reads it in. */
    static final float TILE_HALF = 1f / 1024f;

    /**
     * The vertex's own UV moved a hair up U and up V: the centre of the atlas tile a pack thinks the vertex is in.
     *
     * <p>In vanilla this is the centre of the face's tile in the block atlas, and packs rebuild a fragment's UV from it:
     * {@code sign(uv - mid) * 0.5 + 0.5} times the tile's size {@code |uv - mid| * 2}, plus its corner (BSL with its
     * materials on, Kappa, Bliss, iterationRP's parallax), and some divide by that size. The rebuild is right only when
     * the three vertices of a triangle name one tile, which a triangle unwrapped anywhere on a texture never does: the
     * average of the faces' UV centres this used to be warped every texture under those packs (doc 37 §11). A centre
     * just past each vertex puts every vertex in the same corner of a tile that small, so the rebuild gives back the
     * UV itself, interpolated as it should be, and no size is zero. What a pack draws from the tile's size (generated
     * normals, coated textures, parallax depth) sees a tile too small to do anything: our textures are not tiles.
     */
    static float[] midTexCoords(SubMesh submesh) {
        float[] uv0 = submesh.uv0();
        float[] mid = new float[submesh.vertexCount() * 2];
        for (int i = 0; i < mid.length; i++) {
            mid[i] = pastOf(uv0[i]);
        }
        return mid;
    }

    /** Past {@code coordinate} by {@link #TILE_HALF}, or by more where a float that large could not tell them apart. */
    static float pastOf(float coordinate) {
        return coordinate + Math.max(TILE_HALF, Math.ulp(coordinate) * 4f);
    }

    /**
     * A per-vertex tangent basis, four signed bytes: the tangent direction and the handedness of the
     * bitangent — the convention {@code at_tangent} carries and packs read as
     * {@code cross(at_tangent.xyz, gl_Normal) * at_tangent.w}.
     *
     * <p>Lengyel's method: accumulate each triangle's UV-space derivative onto its three corners,
     * then orthogonalise against the vertex normal. A degenerate triangle in UV space (zero area,
     * which is what a mesh with no unwrap has) contributes nothing rather than an infinity.
     *
     * @param coarser the triangles of the coarser levels over these vertices: a level its author made has vertices of its
     *                own, which only its triangles say the tangents of; the rest are left as the mesh has them
     */
    static byte[] tangents(SubMesh submesh, int[]... coarser) {
        int vertices = submesh.vertexCount();
        float[] positions = submesh.positions();
        float[] normals = submesh.normals();
        float[] uv0 = submesh.uv0();

        float[] tan = new float[vertices * 3];
        float[] bitan = new float[vertices * 3];
        boolean[] said = new boolean[vertices];
        for (int level = 0; level <= coarser.length; level++) {
            int[] indices = level == 0 ? submesh.indices() : coarser[level - 1];
            for (int i = 0; i + 2 < indices.length; i += 3) {
                if (!said[indices[i]]) {
                    accumulateTriangle(positions, uv0, indices[i], indices[i + 1], indices[i + 2], tan, bitan);
                }
            }
            for (int index : indices) {
                said[index] = true;
            }
        }

        byte[] out = new byte[vertices * 4];
        for (int v = 0; v < vertices; v++) {
            int p = v * 3;
            float nx = normals[p];
            float ny = normals[p + 1];
            float nz = normals[p + 2];
            float tx = tan[p];
            float ty = tan[p + 1];
            float tz = tan[p + 2];
            // Gram-Schmidt: the part of the accumulated tangent that is perpendicular to the normal
            float dot = nx * tx + ny * ty + nz * tz;
            tx -= nx * dot;
            ty -= ny * dot;
            tz -= nz * dot;
            float length = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (length < 1e-8f) {
                // no usable unwrap here — any direction in the tangent plane is as good as another,
                // and a zero vector would make the pack's binormal NaN
                float[] fallback = perpendicular(nx, ny, nz);
                tx = fallback[0];
                ty = fallback[1];
                tz = fallback[2];
            } else {
                tx /= length;
                ty /= length;
                tz /= length;
            }
            // handedness: does the accumulated bitangent agree with tangent x normal, or oppose it. As Iris signs its
            // block tangents (NormalHelper.computeTangent), so a pack reads green as LabPBR has it, down the texture
            float cx = ty * nz - tz * ny;
            float cy = tz * nx - tx * nz;
            float cz = tx * ny - ty * nx;
            float w = cx * bitan[p] + cy * bitan[p + 1] + cz * bitan[p + 2] < 0f ? -1f : 1f;
            int t = v * 4;
            out[t] = snorm(tx);
            out[t + 1] = snorm(ty);
            out[t + 2] = snorm(tz);
            out[t + 3] = snorm(w);
        }
        return out;
    }

    private static void accumulateTriangle(
            float[] positions, float[] uv0, int a, int b, int c, float[] tan, float[] bitan) {
        int pa = a * 3;
        int pb = b * 3;
        int pc = c * 3;
        float e1x = positions[pb] - positions[pa];
        float e1y = positions[pb + 1] - positions[pa + 1];
        float e1z = positions[pb + 2] - positions[pa + 2];
        float e2x = positions[pc] - positions[pa];
        float e2y = positions[pc + 1] - positions[pa + 1];
        float e2z = positions[pc + 2] - positions[pa + 2];

        int ta = a * 2;
        int tb = b * 2;
        int tc = c * 2;
        float du1 = uv0[tb] - uv0[ta];
        float dv1 = uv0[tb + 1] - uv0[ta + 1];
        float du2 = uv0[tc] - uv0[ta];
        float dv2 = uv0[tc + 1] - uv0[ta + 1];

        float determinant = du1 * dv2 - du2 * dv1;
        if (Math.abs(determinant) < 1e-12f) {
            return;
        }
        float r = 1f / determinant;
        float tx = (e1x * dv2 - e2x * dv1) * r;
        float ty = (e1y * dv2 - e2y * dv1) * r;
        float tz = (e1z * dv2 - e2z * dv1) * r;
        float bx = (e2x * du1 - e1x * du2) * r;
        float by = (e2y * du1 - e1y * du2) * r;
        float bz = (e2z * du1 - e1z * du2) * r;
        accumulate(tan, bitan, a, tx, ty, tz, bx, by, bz);
        accumulate(tan, bitan, b, tx, ty, tz, bx, by, bz);
        accumulate(tan, bitan, c, tx, ty, tz, bx, by, bz);
    }

    private static void accumulate(
            float[] tan, float[] bitan, int vertex, float tx, float ty, float tz, float bx, float by, float bz) {
        int at = vertex * 3;
        tan[at] += tx;
        tan[at + 1] += ty;
        tan[at + 2] += tz;
        bitan[at] += bx;
        bitan[at + 1] += by;
        bitan[at + 2] += bz;
    }

    /** Any unit vector perpendicular to n — picked off the smallest component so it never degenerates. */
    private static float[] perpendicular(float nx, float ny, float nz) {
        float ax = Math.abs(nx);
        float ay = Math.abs(ny);
        float az = Math.abs(nz);
        float ux = 0f;
        float uy = 0f;
        float uz = 0f;
        if (ax <= ay && ax <= az) {
            ux = 1f;
        } else if (ay <= az) {
            uy = 1f;
        } else {
            uz = 1f;
        }
        float cx = ny * uz - nz * uy;
        float cy = nz * ux - nx * uz;
        float cz = nx * uy - ny * ux;
        float length = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
        if (length < 1e-8f) {
            return new float[] {1f, 0f, 0f};
        }
        return new float[] {cx / length, cy / length, cz / length};
    }

    /** The same convention as {@code MeshStreams.packNormal} and GLSL's {@code packSnorm4x8}. */
    static byte snorm(float value) {
        float clamped = Math.max(-1f, Math.min(1f, value));
        return (byte) Math.round(clamped * 127f);
    }
}
