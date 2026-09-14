package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawHelper;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.MeshDrawCall;
import com.lowdragmc.entitystudio.client.render.TextureSources;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.core.material.BlendMode;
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

    private MeshDrawing() {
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
    /**
     * The same, per wearer: entity id → material name → texture. The built-in player material is
     * one name on every body, and two bodies in it are two skins.
     */
    private static final Map<Integer, Map<String, ResourceLocation>> recordingByEntity = new LinkedHashMap<>();

    /** What the drawer bound for one entity's materials since recording started; empty for an entity it never drew. */
    public static Map<String, ResourceLocation> recordedTexturesForEntity(int entityId) {
        Map<String, ResourceLocation> drawn = recordingByEntity.get(entityId);
        return drawn == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(drawn));
    }

    /** Starts recording afresh, or stops. Off outside a scenario: it is a map write per submesh per frame. */
    public static void recordTextures(boolean on) {
        recording = on ? new LinkedHashMap<>() : null;
        recordingByEntity.clear();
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
        // ⚠️ A renderer with morph weights draws its OWN copy of the geometry, and therefore cannot
        // join the instanced batch — geometry shared by a crowd is exactly what it is not (doc 31
        // §3.3). Everything whose weights are all zero takes the shared buffers and is unaffected,
        // which is why this asks the renderer rather than the mesh.
        boolean morphed = MorphedMeshes.isMorphed(renderer, mesh);
        MeshRenderData gpuMesh = morphed ? MorphedMeshes.get(renderer, mesh) : MeshRenderCache.get(mesh);
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            MeshSection section = gpuMesh == null ? null : gpuMesh.streams().section(s);
            MaterialData material = renderer.materialForSlot(submesh.materialSlot());

            ResourceLocation texture = MissingTextureAtlasSprite.getLocation();
            float r = 1, g = 1, b = 1, a = 1;
            boolean translucent = false;
            if (material != null) {
                // the base color by whatever its binding means — a texture by name, or a source the
                // game supplies for this wearer, asked per draw and never cached by name
                texture = TextureSources.resolve(material.baseColor(), renderer.hostEntity());
                float[] tint = material.tint();
                r = tint[0];
                g = tint[1];
                b = tint[2];
                a = tint[3];
                translucent = material.blend() == BlendMode.TRANSLUCENT;
            }

            if (recording != null) {
                String key = material == null ? "" : material.name();
                recording.put(key, texture);
                var host = renderer.hostEntity();
                if (host != null) {
                    recordingByEntity.computeIfAbsent(host.getId(), id -> new LinkedHashMap<>()).put(key, texture);
                }
            }

            // ⚠️ Per section, not per mesh. A rigged model routinely carries a submesh with no
            // weights — a prop, a blade, a fixed eye — and that one is rigid geometry drawn at the
            // subject's transform even while the character around it deforms.
            boolean skinned = palette != null && submesh.isSkinned();
            SkinPalette sectionPalette = skinned ? palette : null;
            RenderPath path = skinned ? RenderPath.VERTEX_SKINNED : RenderPath.RIGID;
            if (gpuMesh != null && !morphed
                    && context.allowInstancing() && InstanceBatcher.isAvailable()) {
                // instanced path: queue it, and the whole crowd goes out in one call per group at
                // the end of the entity pass
                StudioProfiler.beginSubmit();
                InstanceBatcher.enqueue(gpuMesh, section, texture, translucent, pose.pose(),
                        sectionPalette, r, g, b, a, context.packedLight(),
                        MeshDrawCall.defaultOverlay());
                StudioProfiler.endSubmit();
                // the path is decided here even though the draw happens at the frame's flush: what
                // this section got is a fact about this queueing, and the batcher's own count is of
                // calls, not of sections
                RenderPaths.count(path);
                continue;
            }
            if (gpuMesh != null) {
                StudioProfiler.beginSubmit();
                boolean drawn = MeshDrawCall.draw(gpuMesh, section, sectionPalette, pose, texture,
                        r, g, b, a, context.packedLight(), MeshDrawCall.defaultOverlay());
                StudioProfiler.endSubmit();
                if (drawn) {
                    StudioProfiler.countDraw();
                    RenderPaths.count(path);
                    RenderPaths.countDrawCall();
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
                StudioProfiler.beginSkin();
                SKINNER.skin(submesh, palette);
                StudioProfiler.endSkin();
                StudioProfiler.beginSubmit();
                MeshDrawHelper.drawSubMesh(consumer, pose, submesh,
                        SKINNER.positions(), SKINNER.normals(), r, g, b, a, context.packedLight());
                StudioProfiler.endSubmit();
            } else {
                StudioProfiler.beginSubmit();
                MeshDrawHelper.drawSubMesh(consumer, pose, submesh, r, g, b, a, context.packedLight());
                StudioProfiler.endSubmit();
            }
            StudioProfiler.countDraw();
            // ⚠️ Both branches, not just the skinned one. Re-submitting a rigid mesh's vertices
            // every frame is the same fault as skinning them on the CPU — the same 22µs a submesh
            // that doc 08 §6.2 measured — and it has been uncounted because nothing was looking at
            // rigid geometry. Naming it is what makes it fixable.
            RenderPaths.count(RenderPath.CPU);
            RenderPaths.countDrawCall();
        }
        poseStack.popPose();
    }
}
