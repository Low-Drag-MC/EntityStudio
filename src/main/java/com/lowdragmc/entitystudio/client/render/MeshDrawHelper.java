package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Writes a submesh into a vanilla {@link VertexConsumer}: the CPU fallback ({@code RenderPath.CPU}), for rigid and
 * skinned meshes alike when the GPU path did not happen. Into which buffer is {@link FallbackBuffers}'s.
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
     * Whether a section goes into the pass's own buffers. Asked once for all its passes: a glint is drawn only where the
     * base has left its depth, so it must not be drawn before it.
     */
    public static boolean share(SubMesh submesh, int passes) {
        return FallbackBuffers.share(submesh.indices().length / 3 * 4L * passes);
    }

    /**
     * @param texture what the mesh's 0..1 UVs are mapped onto: the whole texture, or an atlas sprite's rectangle, as
     *                vanilla's {@code SpriteCoordinateExpander} maps a model drawn with one
     * @param shared  {@link #share}'s answer for the section
     */
    public static void drawSubMesh(
            MultiBufferSource buffers,
            RenderType type,
            PoseStack.Pose pose,
            SubMesh submesh,
            float[] positions,
            float[] normals,
            float tintR,
            float tintG,
            float tintB,
            float tintA,
            int packedLight,
            ResolvedTexture texture,
            boolean shared) {
        int[] indices = submesh.indices();
        int[] lights = (packedLight & LevelLightVolume.PER_VERTEX) == 0
                ? null
                : light(pose, positions, normals, indices, packedLight & ~LevelLightVolume.PER_VERTEX);
        int triangles = indices.length / 3;
        int step = shared ? triangles : FallbackBuffers.OWN_TRIANGLES;
        for (int from = 0; from < triangles; from += step) {
            write(
                    shared ? buffers.getBuffer(type) : FallbackBuffers.own(type),
                    pose,
                    submesh,
                    positions,
                    normals,
                    from,
                    Math.min(from + step, triangles),
                    tintR,
                    tintG,
                    tintB,
                    tintA,
                    packedLight,
                    lights,
                    texture);
            if (!shared) {
                FallbackBuffers.drawOwn(type);
            }
            RenderPaths.countDrawCall();
        }
    }

    /**
     * Triangles {@code from} to {@code to}, the last not among them.
     *
     * @param lights each vertex's own, or null for {@code packedLight} on all
     */
    static void write(
            VertexConsumer consumer,
            PoseStack.Pose pose,
            SubMesh submesh,
            float[] positions,
            float[] normals,
            int from,
            int to,
            float tintR,
            float tintG,
            float tintB,
            float tintA,
            int packedLight,
            int @Nullable [] lights,
            ResolvedTexture texture) {
        int[] indices = submesh.indices();
        for (int i = from * 3; i < to * 3; i += 3) {
            for (int corner = 0; corner < 4; corner++) {
                int index = indices[i + Math.min(corner, 2)];
                emit(
                        consumer,
                        pose,
                        submesh,
                        positions,
                        normals,
                        index,
                        tintR,
                        tintG,
                        tintB,
                        tintA,
                        lights == null ? packedLight : lights[index],
                        texture);
            }
        }
    }

    private static int[] lights = new int[0];
    private static int[] litIn = new int[0];
    private static int draw;

    /**
     * The light of each vertex the triangles use, where it stands (doc 82): once a draw, not once for every corner it is
     * of — the lookup costs more than the rest of a vertex.
     */
    private static int[] light(PoseStack.Pose pose, float[] positions, float[] normals, int[] indices, int fallback) {
        // a skinner's arrays can be longer than this mesh
        int count = positions.length / 3;
        if (lights.length < count) {
            lights = new int[count];
            litIn = new int[count];
        }
        if (++draw == 0) {
            Arrays.fill(litIn, 0);
            draw = 1;
        }
        for (int index : indices) {
            if (litIn[index] != draw) {
                litIn[index] = draw;
                lights[index] = lightAt(pose, positions, normals, index * 3, fallback);
            }
        }
        return lights;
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
            int light,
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
