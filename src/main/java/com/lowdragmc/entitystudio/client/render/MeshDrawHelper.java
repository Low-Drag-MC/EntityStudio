package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * Shared triangle emitter for {@link SubMesh} geometry, used by the scene renderer component
 * and the resource-panel previews. Entity render types are QUADS-mode, so every triangle is
 * emitted as a degenerate quad (v0, v1, v2, v2).
 */
public final class MeshDrawHelper {
    private MeshDrawHelper() {
    }

    /** Emits every triangle of the submesh as a degenerate quad with the given tint. */
    public static void drawSubMesh(VertexConsumer consumer, PoseStack.Pose pose, SubMesh submesh,
                                   float tintR, float tintG, float tintB, float tintA) {
        drawSubMesh(consumer, pose, submesh, submesh.positions(), submesh.normals(), tintR, tintG, tintB, tintA);
    }

    /**
     * Same, but with externally supplied position/normal arrays — the skinned path feeds the
     * CPU-deformed buffers here while UVs/colors/indices still come from the submesh.
     */
    public static void drawSubMesh(VertexConsumer consumer, PoseStack.Pose pose, SubMesh submesh,
                                   float[] positions, float[] normals,
                                   float tintR, float tintG, float tintB, float tintA) {
        int[] indices = submesh.indices();
        for (int i = 0; i < indices.length; i += 3) {
            emit(consumer, pose, submesh, positions, normals, indices[i], tintR, tintG, tintB, tintA);
            emit(consumer, pose, submesh, positions, normals, indices[i + 1], tintR, tintG, tintB, tintA);
            emit(consumer, pose, submesh, positions, normals, indices[i + 2], tintR, tintG, tintB, tintA);
            emit(consumer, pose, submesh, positions, normals, indices[i + 2], tintR, tintG, tintB, tintA);
        }
    }

    /** Emits one fullbright vertex; per-vertex colors (when present) multiply into the tint. */
    private static void emit(VertexConsumer consumer, PoseStack.Pose pose, SubMesh submesh,
                            float[] positions, float[] normals, int index,
                            float tintR, float tintG, float tintB, float tintA) {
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
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, normals[p], normals[p + 1], normals[p + 2]);
    }
}
