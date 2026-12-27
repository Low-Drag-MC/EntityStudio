package com.lowdragmc.entitystudio.client.uitest;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Takes what is drawn into it to nowhere, and counts the vertices into {@code count[0]}. */
record CountedVertices(int[] count) implements VertexConsumer {

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        count[0]++;
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        return this;
    }
}
