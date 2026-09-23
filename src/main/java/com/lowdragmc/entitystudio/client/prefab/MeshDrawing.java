package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.MeshDrawCall;
import com.lowdragmc.entitystudio.client.render.MeshDrawHelper;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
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
        // ⚠️ Asked once for the whole mesh, not once per section: a subject's stretch of the pool
        // covers all of its vertices, and asking per section would hand the same subject several.
        DeformPool.Slot deformSlot = gpuMesh != null && palette != null && mesh.isSkinned()
                && DeformPolicy.wants(renderer)
                ? DeformScheduler.request(renderer, gpuMesh, palette)
                : null;
        // ⚠️ Once for the whole mesh too, and for a second reason on top of that one: a sort orders
        // every section in one pass, so asking per section would invert the model matrix once per
        // section to arrive at the same answer. Only geometry drawn as authored — the centroids are
        // the mesh's own, so a deformed subject's triangles are no longer where they say.
        int sortedIndices = gpuMesh != null && palette == null
                && renderer.sortMode() == MeshSortMode.DISTANCE
                ? SortedMeshes.get(renderer, mesh, gpuMesh, pose.pose())
                : -1;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            SubMesh submesh = mesh.submesh(s);
            MeshSection section = gpuMesh == null ? null : gpuMesh.streams().section(s);
            MaterialData material = renderer.materialForSlot(submesh.materialSlot());
            DrawMaterial drawMaterial = DrawMaterial.of(material, renderer.hostEntity(), renderer.owner());

            if (recording != null) {
                String key = material == null ? "" : material.name();
                recording.put(key, drawMaterial.texture());
                var host = renderer.hostEntity();
                if (host != null) {
                    recordingByEntity.computeIfAbsent(host.getId(), id -> new LinkedHashMap<>())
                            .put(key, drawMaterial.texture());
                }
            }

            // ⚠️ Per section, not per mesh. A rigged model routinely carries a submesh with no
            // weights — a prop, a blade, a fixed eye — and that one is rigid geometry drawn at the
            // subject's transform even while the character around it deforms.
            boolean skinned = palette != null && submesh.isSkinned();
            // ⚠️ A section with no weights keeps the rigid path even inside a deformed mesh. The
            // compute pass did write vertices for it — the skin stream pins an unweighted vertex to
            // joint 0 — but drawing it that way would move a prop by the root bone, which is not
            // what it did before and not what anybody asked for.
            DeformPool.Slot sectionSlot = skinned ? deformSlot : null;
            SkinPalette sectionPalette = sectionSlot != null ? null : skinned ? palette : null;
            RenderPath path = sectionSlot != null ? RenderPath.COMPUTE_DEFORMED
                    : skinned ? RenderPath.VERTEX_SKINNED : RenderPath.RIGID;
            // ⚠️ Before the instanced branch, and that ordering is the decision: a pack's entity
            // program has no gl_InstanceID and no instance texture, so under a pack batching is not
            // available at all and offering it first would silently win. Morphed subjects keep the
            // old path — their vertices are CPU-deformed into a private buffer, which is the one
            // case where "the mesh's own stream" is not shared and doc 35 Q3 is about removing.
            if (gpuMesh != null && !morphed && IrisCompat.isUsingShaderPack()) {
                StudioProfiler.beginSubmit();
                if (sectionSlot != null) {
                    // the pack draws from the pool, so the dispatch has to have happened — see the
                    // note in the branch below for why running it here is a latency fix
                    DeformScheduler.runQueuedWork();
                }
                boolean shaded = IrisDrawCall.draw(mesh, gpuMesh, section, skinned, sectionSlot,
                        pose, drawMaterial, context.packedLight(), MeshDrawCall.defaultOverlay(),
                        sortedIndices);
                StudioProfiler.endSubmit();
                if (shaded) {
                    StudioProfiler.countDraw();
                    RenderPaths.count(RenderPath.SHADER_PACK);
                    RenderPaths.countDrawCall();
                    continue;
                }
                // fell through on purpose: IrisDrawCall says false when this subject cannot go
                // through the pack's program, and drawing it our way is better than not at all
            }
            if (gpuMesh != null && !morphed && renderer.allowsInstancing()
                    && context.allowInstancing() && InstanceBatcher.isAvailable()) {
                // instanced path: queue it, and the whole crowd goes out in one call per group at
                // the end of the entity pass
                StudioProfiler.beginSubmit();
                InstanceBatcher.enqueue(gpuMesh, section, drawMaterial, pose.pose(),
                        sectionPalette, sectionSlot, context.packedLight(),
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
                if (sectionSlot != null) {
                    // This subject's deformation runs now, and the barrier with it, because a GUI
                    // draw is not inside the frame's batched flush.
                    //
                    // ⚠️ It is a LATENCY fix, not the only flush — a correction to what this comment
                    // used to claim. The level still renders behind an open screen, so the world's
                    // AFTER_ENTITIES handler flushes whatever the viewport queued, one frame later.
                    // Without this line the preview would draw the pose it had last frame (and, on
                    // the very first frame, a stretch of pool nobody had written yet). Established
                    // by mutating it away and watching the picture not change — see
                    // tools/mutate_renderer.py, which records why it is not in the table.
                    DeformScheduler.runQueuedWork();
                }
                boolean drawn = MeshDrawCall.draw(gpuMesh, section, sectionPalette, sectionSlot, pose,
                        drawMaterial, context.packedLight(), MeshDrawCall.defaultOverlay(),
                        sortedIndices);
                StudioProfiler.endSubmit();
                if (drawn) {
                    StudioProfiler.countDraw();
                    RenderPaths.count(path);
                    RenderPaths.countDrawCall();
                    continue;
                }
            }

            // ⚠️ The CPU fallback honours the blend mode and nothing else a material says. A vanilla
            // RenderType is a fixed bundle of state — its cull mode and its 0.1 cutoff are baked
            // into the type, not settable — so this path cannot be made to agree with the two above.
            // That is one more reason it is a fallback and one more thing the counter exists to say.
            VertexConsumer consumer = context.bufferSource().getBuffer(drawMaterial.blends()
                    ? RenderType.entityTranslucentCull(drawMaterial.texture())
                    : RenderType.entityCutoutNoCull(drawMaterial.texture()));
            float r = drawMaterial.r();
            float g = drawMaterial.g();
            float b = drawMaterial.b();
            float a = drawMaterial.a();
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
