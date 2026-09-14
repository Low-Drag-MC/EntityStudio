package com.lowdragmc.entitystudio.client.render.deform;

import java.nio.ByteBuffer;

/**
 * <b>The same skinning as {@code es_skin.comp}, in Java.</b>
 *
 * <p>This exists to be an oracle, and it is the single most valuable piece of testing in the
 * renderer: the deformation output is a buffer, so it can be read back and compared against a number
 * somebody computed independently. Without that, "the compute shader is skinning correctly" is
 * something you look at a screenshot and believe.
 *
 * <p><b>It models the lossy parts, not the ideal maths.</b> The GPU reads eight-bit weights and an
 * eight-bit packed normal and writes an eight-bit packed normal back; an oracle that worked in full
 * precision would disagree with a correct shader and agree with several wrong ones. So the packing
 * conventions here are GLSL's, exactly:
 *
 * <ul>
 *   <li>{@code unpackSnorm4x8}: {@code clamp(b / 127.0, -1, 1)}</li>
 *   <li>{@code unpackUnorm4x8}: {@code b / 255.0}</li>
 *   <li>{@code packSnorm4x8}: {@code round(clamp(v, -1, 1) * 127.0)}</li>
 * </ul>
 *
 * <p>⚠️ <b>Not a fallback path.</b> {@code CpuSkinner} is the fallback and works in floats on the
 * unpacked mesh; this one is deliberately useless for drawing and exists only to be compared
 * against. Two implementations of the same thing are a liability unless one of them is checking the
 * other, which is what these two are doing.
 */
public final class DeformReference {

    private DeformReference() {
    }

    /**
     * Skins {@code vertexCount} vertices, reading the same bytes the compute shader reads.
     *
     * @param geometry the geometry stream as {@code MeshStreams} wrote it, positioned at vertex zero
     * @param skin     the skin stream, likewise
     * @param palette  three vec4 rows per bone, as the pool holds them
     * @return four floats a vertex, exactly the layout the pool holds: x, y, z, and the packed
     *         normal reinterpreted as a float — which is what reading the pool back yields
     */
    public static float[] skin(ByteBuffer geometry, ByteBuffer skin, float[] palette,
                               int vertexCount) {
        float[] out = new float[vertexCount * 4];
        for (int v = 0; v < vertexCount; v++) {
            int g = v * com.lowdragmc.entitystudio.client.render.mesh.MeshStreams.GEOMETRY_STRIDE;
            int s = v * com.lowdragmc.entitystudio.client.render.mesh.MeshStreams.SKIN_STRIDE;

            float px = geometry.getFloat(g);
            float py = geometry.getFloat(g + 4);
            float pz = geometry.getFloat(g + 8);
            float nx = unpackSnorm(geometry.get(g + 12));
            float ny = unpackSnorm(geometry.get(g + 13));
            float nz = unpackSnorm(geometry.get(g + 14));

            float[] row0 = new float[4];
            float[] row1 = new float[4];
            float[] row2 = new float[4];
            for (int influence = 0; influence < 4; influence++) {
                int joint = skin.get(s + influence) & 0xFF;
                float weight = (skin.get(s + 4 + influence) & 0xFF) / 255f;
                if (weight == 0f) {
                    continue;
                }
                int base = joint * 12;
                for (int c = 0; c < 4; c++) {
                    row0[c] += palette[base + c] * weight;
                    row1[c] += palette[base + 4 + c] * weight;
                    row2[c] += palette[base + 8 + c] * weight;
                }
            }

            out[v * 4] = row0[0] * px + row0[1] * py + row0[2] * pz + row0[3];
            out[v * 4 + 1] = row1[0] * px + row1[1] * py + row1[2] * pz + row1[3];
            out[v * 4 + 2] = row2[0] * px + row2[1] * py + row2[2] * pz + row2[3];

            float tx = row0[0] * nx + row0[1] * ny + row0[2] * nz;
            float ty = row1[0] * nx + row1[1] * ny + row1[2] * nz;
            float tz = row2[0] * nx + row2[1] * ny + row2[2] * nz;
            float length = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (length > 0f) {
                tx /= length;
                ty /= length;
                tz /= length;
            }
            int packed = (packSnorm(tx) & 0xFF)
                    | ((packSnorm(ty) & 0xFF) << 8)
                    | ((packSnorm(tz) & 0xFF) << 16);
            out[v * 4 + 3] = Float.intBitsToFloat(packed);
        }
        return out;
    }

    /** GLSL's {@code unpackSnorm4x8} for one component. */
    public static float unpackSnorm(byte value) {
        return Math.max(-1f, Math.min(1f, value / 127f));
    }

    /** GLSL's {@code packSnorm4x8} for one component. */
    public static int packSnorm(float value) {
        return Math.round(Math.max(-1f, Math.min(1f, value)) * 127f);
    }

    /**
     * How far apart two deformed vertices are, in blocks — what a comparison reports rather than a
     * bare "not equal".
     *
     * <p>⚠️ Compares positions only. The normal is eight bits a component, so two arithmetically
     * equivalent orders of operations can land a unit apart on it and neither is wrong; a position
     * is a float and should agree to within rounding.
     */
    public static float positionDistance(float[] expected, float[] actual, int vertex) {
        float dx = expected[vertex * 4] - actual[vertex * 4];
        float dy = expected[vertex * 4 + 1] - actual[vertex * 4 + 1];
        float dz = expected[vertex * 4 + 2] - actual[vertex * 4 + 2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
