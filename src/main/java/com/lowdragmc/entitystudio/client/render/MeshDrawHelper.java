package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/**
 * Writes a submesh into a vanilla {@link VertexConsumer}: the CPU fallback ({@code RenderPath.CPU}), for rigid and
 * skinned meshes alike when the GPU path did not happen.
 *
 * <p>Every triangle goes out as a degenerate quad {@code (v0, v1, v2, v2)}, because the entity render types are
 * QUADS-mode.
 *
 * <p>The light is the caller's {@code packedLight}, the same number the GPU path puts in its uniform. It used to be
 * {@code LightTexture.FULL_BRIGHT} per vertex, so the same material was lit by the world on the GPU and fullbright on
 * the CPU, and an editor preview (on the GPU path) could not show what a shader-less client saw.
 */
public final class MeshDrawHelper {

    private MeshDrawHelper() {}

    /**
     * @param texture what the mesh's 0..1 UVs are mapped onto: the whole texture, or an atlas sprite's rectangle, as
     *                vanilla's {@code SpriteCoordinateExpander} maps a model drawn with one
     */
    public static void drawSubMesh(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            SubMesh submesh,
            float[] positions,
            float[] normals,
            float tintR,
            float tintG,
            float tintB,
            float tintA,
            int packedLight,
            ResolvedTexture texture) {
        int[] indices = submesh.indices();
        for (int i = 0; i < indices.length; i += 3) {
            emit(
                    consumer,
                    pose,
                    submesh,
                    positions,
                    normals,
                    indices[i],
                    tintR,
                    tintG,
                    tintB,
                    tintA,
                    packedLight,
                    texture);
            emit(
                    consumer,
                    pose,
                    submesh,
                    positions,
                    normals,
                    indices[i + 1],
                    tintR,
                    tintG,
                    tintB,
                    tintA,
                    packedLight,
                    texture);
            emit(
                    consumer,
                    pose,
                    submesh,
                    positions,
                    normals,
                    indices[i + 2],
                    tintR,
                    tintG,
                    tintB,
                    tintA,
                    packedLight,
                    texture);
            emit(
                    consumer,
                    pose,
                    submesh,
                    positions,
                    normals,
                    indices[i + 2],
                    tintR,
                    tintG,
                    tintB,
                    tintA,
                    packedLight,
                    texture);
        }
    }

    private static void emit(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            SubMesh submesh,
            float[] positions,
            float[] normals,
            int index,
            float tintR,
            float tintG,
            float tintB,
            float tintA,
            int packedLight,
            ResolvedTexture texture) {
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
        float u = texture.u0() + (texture.u1() - texture.u0()) * uv0[t];
        float v = texture.v0() + (texture.v1() - texture.v0()) * uv0[t + 1];
        int light = (packedLight & LevelLightVolume.PER_VERTEX) == 0
                ? packedLight
                : lightAt(pose, positions, normals, p, packedLight & ~LevelLightVolume.PER_VERTEX);
        consumer.addVertex(pose, positions[p], positions[p + 1], positions[p + 2])
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, normals[p], normals[p + 1], normals[p + 2]);
    }

    private static final Vector3f AT = new Vector3f();
    private static final Vector3f FACING = new Vector3f();

    /** A vertex's light where it stands, camera-relative as the pose puts it (doc 82). */
    private static int lightAt(PoseStack.Pose pose, float[] positions, float[] normals, int p, int fallback) {
        Vector3f at = pose.pose().transformPosition(positions[p], positions[p + 1], positions[p + 2], AT);
        Vector3f facing = pose.normal().transform(normals[p], normals[p + 1], normals[p + 2], FACING);
        float length = facing.length();
        if (length > 0f) {
            facing.div(length);
        }
        return LevelLightVolume.sample(at.x, at.y, at.z, facing.x, facing.y, facing.z, fallback);
    }
}
