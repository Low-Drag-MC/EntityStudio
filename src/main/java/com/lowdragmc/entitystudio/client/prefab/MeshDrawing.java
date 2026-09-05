package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.ESTextureCache;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawHelper;
import com.lowdragmc.entitystudio.client.render.PlayerSkinTexture;
import com.lowdragmc.entitystudio.client.render.SkinnedDrawCall;
import com.lowdragmc.entitystudio.client.render.SkinnedMeshBuffers;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.core.material.AlphaMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Submits a mesh renderer's geometry — everything the two drawers have in common.
 *
 * <p>This is where every client type in the renderer path is confined: {@code PoseStack},
 * {@code RenderType}, the GPU buffers, the batcher. The components themselves mention none of them,
 * which is what lets a dedicated server load them and know that an object carries a renderer without
 * having anything to draw with.
 */
public final class MeshDrawing {

    /** Scratch for the CPU fallback. One buffer, because drawing is single-threaded. */
    private static final CpuSkinner SKINNER = new CpuSkinner();

    /** How many submeshes have been skinned on the CPU because the GPU path was unavailable. */
    private static int cpuSkinFallbacks;

    private MeshDrawing() {
    }

    /**
     * The count of CPU-skinned submeshes.
     *
     * <p>Asserted to be zero by the editor scenarios: the fallback is correct but an order of
     * magnitude slower, and otherwise entirely silent.
     */
    public static int cpuSkinFallbackCount() {
        return cpuSkinFallbacks;
    }

    /**
     * Which texture each material's submeshes have drawn with since recording was switched on, by
     * material name, in first-use order; null while nothing records. A scenario's only window into
     * which texture a material actually resolved to at the draw — a screenshot shows a colour, not a
     * binding — and <i>which</i> material got it: a skin on the blade and the blade's texture on the
     * body would pass a flat set of textures.
     */
    @Nullable
    private static Map<String, ResourceLocation> recording;

    /** Starts recording afresh, or stops. Off outside a scenario: it is a map write per submesh per frame. */
    public static void recordTextures(boolean on) {
        recording = on ? new LinkedHashMap<>() : null;
    }

    /** Every texture drawn with since {@link #recordTextures} switched recording on, in first-use order; empty when off. */
    public static Set<ResourceLocation> recordedTextures() {
        return recording == null ? Set.of()
                : java.util.Collections.unmodifiableSet(new LinkedHashSet<>(recording.values()));
    }

    /** The same, by the name of the material that drew with it ({@code ""} for an unassigned slot); empty when off. */
    public static Map<String, ResourceLocation> recordedTexturesByMaterial() {
        return recording == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(recording));
    }

    /**
     * Draws every submesh at {@code matrix}, deforming by {@code palette} when there is one.
     *
     * @param palette null for rigid geometry; otherwise the bone matrices for this mesh, already
     *                refreshed for this frame
     */
    public static void draw(PrefabRenderContext context, MeshRendererBase renderer, Matrix4f matrix,
                     @Nullable SkinPalette palette) {
        Mesh mesh = renderer.mesh();
        if (mesh == null) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.mulPose(matrix);
        PoseStack.Pose pose = poseStack.last();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            MaterialData material = renderer.materialForSlot(submesh.materialSlot());

            ResourceLocation texture = MissingTextureAtlasSprite.getLocation();
            float r = 1, g = 1, b = 1, a = 1;
            boolean translucent = false;
            if (material != null) {
                if (material.usesPlayerSkin()) {
                    // whose skin depends on who is wearing the mesh, so it is asked per draw and
                    // never cached by name
                    texture = PlayerSkinTexture.resolve(renderer.hostEntity());
                } else if (!material.baseColorTex().isEmpty()) {
                    texture = ESTextureCache.get(material.baseColorTex());
                }
                float[] baseColor = material.baseColor();
                r = baseColor[0];
                g = baseColor[1];
                b = baseColor[2];
                a = baseColor[3];
                translucent = material.alphaMode() == AlphaMode.BLEND;
            }

            if (recording != null) {
                recording.put(material == null ? "" : material.name(), texture);
            }

            boolean skinned = palette != null && submesh.isSkinned();
            var gpuMesh = SkinnedMeshBuffers.get(submesh);
            if (skinned && gpuMesh != null && context.allowInstancing() && InstanceBatcher.isAvailable()) {
                // instanced path: queue it, and the whole crowd goes out in one call per mesh at
                // the end of the entity pass
                StudioProfiler.beginSubmit();
                InstanceBatcher.enqueue(submesh, texture, translucent, pose.pose(), palette,
                        r, g, b, a, context.packedLight(), SkinnedDrawCall.defaultOverlay());
                StudioProfiler.endSubmit();
                continue;
            }
            if (skinned && gpuMesh != null) {
                StudioProfiler.beginSubmit();
                boolean drawn = SkinnedDrawCall.draw(gpuMesh, palette, pose, texture, r, g, b, a,
                        context.packedLight(), SkinnedDrawCall.defaultOverlay());
                StudioProfiler.endSubmit();
                if (drawn) {
                    StudioProfiler.countDraw();
                    continue;
                }
            }

            VertexConsumer consumer = context.bufferSource().getBuffer(translucent
                    ? RenderType.entityTranslucentCull(texture)
                    : RenderType.entityCutoutNoCull(texture));
            // the two halves are separated because they are fixed by different work: skinning moves
            // to the vertex shader, re-submission is fixed by uploading the mesh once
            if (skinned) {
                // the GPU path was expected and did not happen: either the shader failed to load or
                // the mesh has no uploaded buffer. Correct, but an order of magnitude slower, and
                // silent — so it is counted, and the editor scenarios assert the count stays zero.
                cpuSkinFallbacks++;
                StudioProfiler.beginSkin();
                SKINNER.skin(submesh, palette);
                StudioProfiler.endSkin();
                StudioProfiler.beginSubmit();
                MeshDrawHelper.drawSubMesh(consumer, pose, submesh,
                        SKINNER.positions(), SKINNER.normals(), r, g, b, a);
                StudioProfiler.endSubmit();
            } else {
                StudioProfiler.beginSubmit();
                MeshDrawHelper.drawSubMesh(consumer, pose, submesh, r, g, b, a);
                StudioProfiler.endSubmit();
            }
            StudioProfiler.countDraw();
        }
        poseStack.popPose();
    }
}
