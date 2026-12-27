package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Lights what Minecraft's own renderers draw where each vertex is ({@link LevelLightVolume#sample}), as the shader does
 * a mesh. The light a vertex comes with is its model's own glow, and is the least it is drawn with.
 */
final class SampledLight implements VertexConsumer {

    private final VertexConsumer target;
    private final int fallback;
    private float x, y, z;

    /** @param fallback the light where the level's is not known */
    SampledLight(VertexConsumer target, int fallback) {
        this.target = target;
        this.fallback = fallback;
    }

    private int light(float nx, float ny, float nz, int glow) {
        int light = LevelLightVolume.sample(x, y, z, nx, ny, nz, fallback);
        return Math.max(light & 0xFFFF, glow & 0xFFFF) | Math.max(light >>> 16, glow >>> 16) << 16;
    }

    @Override
    public void addVertex(
            float x,
            float y,
            float z,
            int color,
            float u,
            float v,
            int packedOverlay,
            int packedLight,
            float normalX,
            float normalY,
            float normalZ) {
        this.x = x;
        this.y = y;
        this.z = z;
        int light = light(normalX, normalY, normalZ, packedLight);
        target.addVertex(x, y, z, color, u, v, packedOverlay, light, normalX, normalY, normalZ);
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
        target.addVertex(x, y, z);
        return this;
    }

    /** Before the normal is known, so taken at the vertex itself. */
    @Override
    public VertexConsumer setUv2(int u, int v) {
        int light = light(0f, 0f, 0f, u | v << 16);
        target.setUv2(light & 0xFFFF, light >>> 16);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        target.setColor(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        target.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        target.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float normalX, float normalY, float normalZ) {
        target.setNormal(normalX, normalY, normalZ);
        return this;
    }
}
