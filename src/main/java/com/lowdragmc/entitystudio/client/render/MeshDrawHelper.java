package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * Writes a submesh into a vanilla {@link VertexConsumer} — the CPU path, taken when the GPU
 * skinning shader is unavailable and for every rigid mesh.
 *
 * <p>Every triangle goes out as a degenerate quad {@code (v0, v1, v2, v2)}, because the entity
 * render types are QUADS-mode.
 *
 * <p>⚠️ The light is the caller's {@code packedLight}, the same number the GPU path puts in its
 * uniform. It used to be {@code LightTexture.FULL_BRIGHT} per vertex, so the two paths disagreed:
 * the same material was lit by the world on the GPU and fullbright on the CPU, and an editor
 * preview — which is on the GPU single-draw path — could not show what a shader-less client saw.
 */
public final class MeshDrawHelper {

    private MeshDrawHelper() {
    }

    public static void drawSubMesh(VertexConsumer consumer, PoseStack.Pose pose, SubMesh submesh,
                                   float tintR, float tintG, float tintB, float tintA, int packedLight) {
        drawSubMesh(consumer, pose, submesh, submesh.positions(), submesh.normals(), tintR, tintG, tintB, tintA,
                packedLight);
    }

    public static void drawSubMesh(VertexConsumer consumer, PoseStack.Pose pose, SubMesh submesh,
                                   float[] positions, float[] normals,
                                   float tintR, float tintG, float tintB, float tintA, int packedLight) {
        int[] indices = submesh.indices();
        for (int i = 0; i < indices.length; i += 3) {
            emit(consumer, pose, submesh, positions, normals, indices[i], tintR, tintG, tintB, tintA, packedLight);
            emit(consumer, pose, submesh, positions, normals, indices[i + 1], tintR, tintG, tintB, tintA, packedLight);
            emit(consumer, pose, submesh, positions, normals, indices[i + 2], tintR, tintG, tintB, tintA, packedLight);
            emit(consumer, pose, submesh, positions, normals, indices[i + 2], tintR, tintG, tintB, tintA, packedLight);
        }
    }

    private static void emit(VertexConsumer consumer, PoseStack.Pose pose, SubMesh submesh,
                             float[] positions, float[] normals, int index,
                             float tintR, float tintG, float tintB, float tintA, int packedLight) {
        float[] uv0 = submesh.uv0();
        byte[] colors = submesh.colors();
        int p = index * 3;
        int t = index * 2;
        float r = tintR, g = tintG, b = tintB, a = tintA;
        if (colors != null) {
            int c = index * 4;
            r *= (colors[c] & 0xFF) / 255f;
            g *= (colors[c + 1] & 0xFF) / 255f;
            b *= (colors[c + 2] & 0xFF) / 255f;
            a *= (colors[c + 3] & 0xFF) / 255f;
        }
        consumer.addVertex(pose, positions[p], positions[p + 1], positions[p + 2])
                .setColor(r, g, b, a)
                .setUv(uv0[t], uv0[t + 1])
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(packedLight)
                .setNormal(pose, normals[p], normals[p + 1], normals[p + 2]);
    }
}
