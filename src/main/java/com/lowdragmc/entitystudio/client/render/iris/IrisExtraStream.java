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
 * <p>So this is 12 bytes a vertex, written once per mesh and shared by every subject of it —
 * <b>nothing is converted and nothing is copied per frame</b>. That is the same property the whole
 * three-stream split was built for ({@code MeshStreams}); a pack's format turns out to be reachable
 * from it by adding a stream rather than by rewriting one.
 *
 * <pre>
 *   mc_midTexCoord  2 x float   8B
 *   at_tangent      4 x byte    4B
 *                              ----
 *                               12B
 * </pre>
 *
 * <p><b>Pure.</b> No GL and no Iris types — it arranges bytes, which is what makes the tangent
 * basis something a test can hold to an exact answer instead of a screenshot.
 */
public final class IrisExtraStream {

    /** mc_midTexCoord (2 x float) + at_tangent (4 x byte, normalised). */
    public static final int STRIDE = 12;
    public static final int MID_TEX_OFFSET = 0;
    public static final int TANGENT_OFFSET = 8;

    private IrisExtraStream() {
    }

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
            writeSubMesh(mesh.submesh(s), out);
        }
    }

    private static void writeSubMesh(SubMesh submesh, ByteBuffer out) {
        float[] midTex = midTexCoords(submesh);
        byte[] tangents = tangents(submesh);
        for (int v = 0; v < submesh.vertexCount(); v++) {
            out.putFloat(midTex[v * 2]).putFloat(midTex[v * 2 + 1]);
            int t = v * 4;
            out.put(tangents[t]).put(tangents[t + 1]).put(tangents[t + 2]).put(tangents[t + 3]);
        }
    }

    /**
     * The UV midpoint of the face a vertex belongs to, averaged over the faces sharing it.
     *
     * <p>⚠️ <b>An approximation, and the reason is worth stating.</b> In vanilla this attribute
     * means "the centre of this face's tile in the block atlas", and packs use {@code texCoord -
     * midCoord} to find where inside a tile a fragment sits — for generated normals, coated
     * textures and parallax. Our UVs are not an atlas and a vertex is shared between triangles, so
     * there is no single tile centre to report; the average of the incident triangles' UV centroids
     * is the closest honest answer, and it keeps the sign and magnitude of the offset sane, which
     * is all those effects read.
     */
    static float[] midTexCoords(SubMesh submesh) {
        int vertices = submesh.vertexCount();
        float[] uv0 = submesh.uv0();
        int[] indices = submesh.indices();
        float[] sum = new float[vertices * 2];
        int[] hits = new int[vertices];
        for (int i = 0; i + 2 < indices.length; i += 3) {
            int a = indices[i];
            int b = indices[i + 1];
            int c = indices[i + 2];
            float u = (uv0[a * 2] + uv0[b * 2] + uv0[c * 2]) / 3f;
            float v = (uv0[a * 2 + 1] + uv0[b * 2 + 1] + uv0[c * 2 + 1]) / 3f;
            sum[a * 2] += u;
            sum[a * 2 + 1] += v;
            hits[a]++;
            sum[b * 2] += u;
            sum[b * 2 + 1] += v;
            hits[b]++;
            sum[c * 2] += u;
            sum[c * 2 + 1] += v;
            hits[c]++;
        }
        for (int v = 0; v < vertices; v++) {
            if (hits[v] == 0) {
                // an unreferenced vertex: report its own UV, so texCoord - midCoord is zero rather
                // than a coordinate pointing at the origin of the texture
                sum[v * 2] = uv0[v * 2];
                sum[v * 2 + 1] = uv0[v * 2 + 1];
            } else {
                sum[v * 2] /= hits[v];
                sum[v * 2 + 1] /= hits[v];
            }
        }
        return sum;
    }

    /**
     * A per-vertex tangent basis, four signed bytes: the tangent direction and the handedness of the
     * bitangent — the convention {@code at_tangent} carries and packs read as
     * {@code cross(at_tangent.xyz, gl_Normal) * at_tangent.w}.
     *
     * <p>Lengyel's method: accumulate each triangle's UV-space derivative onto its three corners,
     * then orthogonalise against the vertex normal. A degenerate triangle in UV space (zero area,
     * which is what a mesh with no unwrap has) contributes nothing rather than an infinity.
     */
    static byte[] tangents(SubMesh submesh) {
        int vertices = submesh.vertexCount();
        float[] positions = submesh.positions();
        float[] normals = submesh.normals();
        float[] uv0 = submesh.uv0();
        int[] indices = submesh.indices();

        float[] tan = new float[vertices * 3];
        float[] bitan = new float[vertices * 3];
        for (int i = 0; i + 2 < indices.length; i += 3) {
            accumulateTriangle(positions, uv0, indices[i], indices[i + 1], indices[i + 2], tan, bitan);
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
            // handedness: does the accumulated bitangent agree with normal x tangent, or oppose it
            float cx = ny * tz - nz * ty;
            float cy = nz * tx - nx * tz;
            float cz = nx * ty - ny * tx;
            float w = cx * bitan[p] + cy * bitan[p + 1] + cz * bitan[p + 2] < 0f ? -1f : 1f;
            int t = v * 4;
            out[t] = snorm(tx);
            out[t + 1] = snorm(ty);
            out[t + 2] = snorm(tz);
            out[t + 3] = snorm(w);
        }
        return out;
    }

    private static void accumulateTriangle(float[] positions, float[] uv0, int a, int b, int c,
                                           float[] tan, float[] bitan) {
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

    private static void accumulate(float[] tan, float[] bitan, int vertex,
                                   float tx, float ty, float tz, float bx, float by, float bz) {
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
            return new float[]{1f, 0f, 0f};
        }
        return new float[]{cx / length, cy / length, cz / length};
    }

    /** The same convention as {@code MeshStreams.packNormal} and GLSL's {@code packSnorm4x8}. */
    static byte snorm(float value) {
        float clamped = Math.max(-1f, Math.min(1f, value));
        return (byte) Math.round(clamped * 127f);
    }
}
