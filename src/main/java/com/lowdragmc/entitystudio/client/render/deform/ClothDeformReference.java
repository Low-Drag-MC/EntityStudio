package com.lowdragmc.entitystudio.client.render.deform;

import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;

/**
 * The same blending as {@code es_cloth.comp}, in Java: a test oracle, as {@link DeformReference} is for skinning. It
 * takes what the kernel reads — the pool as skinning left it, the normal as eight bits a component — and gives back
 * what the kernel should have written, so a read-back can be compared with it vertex by vertex.
 */
public final class ClothDeformReference {

    private ClothDeformReference() {}

    /**
     * @param skinned     four floats a vertex as {@link DeformReference#skin} gives them, the whole mesh
     * @param sectionBase where the cloth's section starts among them
     * @param positions   the particles, the tree's root space; {@code normals} unit, the same
     * @return a copy of {@code skinned} with the section's vertices blended toward the cloth
     */
    public static float[] blend(
            float[] skinned,
            int sectionBase,
            ClothRenderMapping mapping,
            float[] positions,
            float[] normals,
            float scale,
            float blendWeight) {
        float[] out = skinned.clone();
        float[] rebuilt = new float[6];
        for (int v = 0; v < mapping.vertexCount(); v++) {
            float alpha = blendWeight * mapping.reconstruct(positions, normals, scale, v, rebuilt);
            if (!(alpha > 0f)) {
                continue;
            }
            int at = (sectionBase + v) * 4;
            int packed = Float.floatToRawIntBits(skinned[at + 3]);
            float nx = DeformReference.unpackSnorm((byte) packed);
            float ny = DeformReference.unpackSnorm((byte) (packed >> 8));
            float nz = DeformReference.unpackSnorm((byte) (packed >> 16));
            float keep = 1 - alpha;
            out[at] = skinned[at] * keep + rebuilt[0] * alpha;
            out[at + 1] = skinned[at + 1] * keep + rebuilt[1] * alpha;
            out[at + 2] = skinned[at + 2] * keep + rebuilt[2] * alpha;
            nx = nx * keep + rebuilt[3] * alpha;
            ny = ny * keep + rebuilt[4] * alpha;
            nz = nz * keep + rebuilt[5] * alpha;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1.0e-8f) {
                nx /= length;
                ny /= length;
                nz /= length;
            }
            int repacked = (DeformReference.packSnorm(nx) & 0xFF)
                    | ((DeformReference.packSnorm(ny) & 0xFF) << 8)
                    | ((DeformReference.packSnorm(nz) & 0xFF) << 16);
            out[at + 3] = Float.intBitsToFloat(repacked);
        }
        return out;
    }
}
