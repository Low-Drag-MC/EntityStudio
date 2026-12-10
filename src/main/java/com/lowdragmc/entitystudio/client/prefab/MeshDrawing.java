package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.MaterialPass;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.InstanceBatcher;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.client.render.MeshDrawCall;
import com.lowdragmc.entitystudio.client.render.MeshDrawHelper;
import com.lowdragmc.entitystudio.client.render.RenderPath;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.deform.DeformPolicy;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisBatch;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.iris.IrisDrawCall;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.mixin.client.EntityRenderDispatcherAccessor;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.runtime.prefab.SkinnedMeshRendererComponent;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Submits a mesh renderer's geometry — everything the two drawers have in common.
 *
 * <p>Every client type in the renderer path is confined here: {@code PoseStack}, {@code RenderType}, the GPU buffers,
 * the batcher. The components mention none of them, so a dedicated server loads them and knows an object carries a
 * renderer without having anything to draw with.
 *
 * <p>A section is drawn as a list of passes over the same vertices (design doc 48 §5.4): its slot's material — one
 * pass for a shader material, as many as a material kind decides on for this draw, or none — then the renderer's
 * overlays. Every pass of a section takes the same path, so the vertices a later pass is depth-tested against are bit
 * for bit the ones the first one wrote — but one: an overlay of our own program over a pass a shader pack drew, which
 * the pack cannot draw, and which {@link LatePass} pulls towards the camera instead.
 */
public final class MeshDrawing {

    /** Scratch for the CPU fallback. One buffer, because drawing is single-threaded. */
    private static final CpuSkinner SKINNER = new CpuSkinner();

    private static final Vector3f TRANSLATION = new Vector3f();

    private MeshDrawing() {}

    /**
     * Which texture each material's submeshes have drawn with since recording was switched on, by material name, in
     * first-use order; null while nothing records. A scenario's only window into which texture a material resolved to
     * at the draw (a screenshot shows a colour, not a binding), and which material got it: a skin on the blade and the
     * blade's texture on the body would pass a flat set of textures.
     */
    @Nullable
    private static Map<String, ResourceLocation> recording;
    /**
     * The same, per wearer: entity id → material name → texture. The built-in player material is
     * one name on every body, and two bodies in it are two skins.
     */
    private static final Map<Integer, Map<String, ResourceLocation>> recordingByEntity = new LinkedHashMap<>();
    /**
     * Per wearer, every pass drawn since recording started: entity id → the passes' textures, in order, per section.
     */
    private static final Map<Integer, List<List<ResourceLocation>>> passesByEntity = new LinkedHashMap<>();
    /** By the slot's material name, the passes it was last drawn with — a preview has no wearer to key on. */
    private static final Map<String, List<ResourceLocation>> passesByMaterial = new LinkedHashMap<>();
    /**
     * By the slot's material name, the tint its first pass was last drawn with — what went to the GPU, a script's
     * values on it.
     */
    private static final Map<String, float[]> tintsByMaterial = new LinkedHashMap<>();

    /** What the drawer bound for one entity's materials since recording started; empty for an entity it never drew. */
    public static Map<String, ResourceLocation> recordedTexturesForEntity(int entityId) {
        Map<String, ResourceLocation> drawn = recordingByEntity.get(entityId);
        return drawn == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(drawn));
    }

    /**
     * The passes one entity's sections were last drawn with since recording started — each section's
     * textures in drawing order, a glint's included. Empty for an entity it never drew, and for a
     * section whose material drew nothing.
     */
    public static List<List<ResourceLocation>> recordedPassesForEntity(int entityId) {
        List<List<ResourceLocation>> drawn = passesByEntity.get(entityId);
        return drawn == null ? List.of() : List.copyOf(drawn);
    }

    /**
     * The textures, in drawing order, of the passes a slot holding that material was last drawn with —
     * an armor piece's layers, its trim, its glint. Absent when nothing drew it, empty when it drew
     * nothing (no armor in the slot).
     */
    @Nullable
    public static List<ResourceLocation> recordedPassesForMaterial(String materialName) {
        List<ResourceLocation> drawn = passesByMaterial.get(materialName);
        return drawn == null ? null : List.copyOf(drawn);
    }

    /**
     * The RGBA tint a slot holding that material was last drawn with — after the renderer's own parameter
     * values ({@link MeshRendererBase#withParameterValues}), so what a script set as it reached the draw.
     * Null when nothing drew it.
     */
    @Nullable
    public static float[] recordedTintForMaterial(String materialName) {
        float[] drawn = tintsByMaterial.get(materialName);
        return drawn == null ? null : drawn.clone();
    }

    /** Starts recording afresh, or stops. Off outside a scenario: it is a map write per submesh per frame. */
    public static void recordTextures(boolean on) {
        recording = on ? new LinkedHashMap<>() : null;
        recordingByEntity.clear();
        passesByEntity.clear();
        passesByMaterial.clear();
        tintsByMaterial.clear();
    }

    /**
     * Every texture drawn with since {@link #recordTextures} switched recording on, in first-use order; empty when
     * off.
     */
    public static Set<ResourceLocation> recordedTextures() {
        return recording == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(recording.values()));
    }

    /** The same, by the name of the material that drew with it ({@code ""} for an unassigned slot); empty when off. */
    public static Map<String, ResourceLocation> recordedTexturesByMaterial() {
        return recording == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(recording));
    }

    /**
     * Draws every submesh at {@code matrix}, deforming by {@code palette} when there is one.
     *
     * @param palette null for rigid geometry; otherwise the bone matrices for this mesh, already
     *                refreshed for this frame
     */
    public static void draw(
            PrefabRenderContext context, MeshRendererBase renderer, Matrix4f matrix, @Nullable SkinPalette palette) {
        Mesh mesh = renderer.mesh();
        if (mesh == null || (!renderer.castsShadow() && IrisCompat.isShadowPass())) {
            return;
        }
        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.mulPose(matrix);
        PoseStack.Pose pose = poseStack.last();
        // A renderer with morph weights draws its own copy of the geometry, so it cannot join the instanced batch
        // (doc 31 §3.3). One whose weights are all zero takes the shared buffers, which is why this asks the
        // renderer rather than the mesh.
        boolean morphed = MorphedMeshes.isMorphed(renderer, mesh);
        MeshRenderData gpuMesh = morphed ? MorphedMeshes.get(renderer, mesh) : MeshRenderCache.get(mesh);
        // the cloth blended into one section after its skinning (doc 72 §4.7); the stand-in it is simulated on, when
        // that is another section, left out
        ClothInstance cloth = palette == null ? null : clothFor(renderer, mesh, context);
        SkinnedMeshRendererComponent skinnedRenderer =
                renderer instanceof SkinnedMeshRendererComponent skinned ? skinned : null;
        ClothInstance worn = skinnedRenderer != null ? skinnedRenderer.clothInstance() : null;
        // asked of the renderer, not its running cloth: a cloth held still or not built yet leaves its stand-in out too
        int simulatedOnly = skinnedRenderer != null ? skinnedRenderer.hiddenClothSubmesh(mesh) : -1;
        // a cloth is simulated only while its renderer is drawn: told below once this draw draws anything of it, or
        // leaves a section out only because it is switched off (the cloth editor's All but the Cloth, a script). A body
        // drawn into a screen (the inventory's doll) does not count: it is posed with the screen's angles, not as it
        // stands in the level, and stepping its cloth there flings it; the doll shows the cloth as the level left it
        boolean tellsCloth = worn != null && !intoScreen() && !(context.firstPerson() && worn.collapsedInFirstPerson());
        // once for the whole mesh, not per section: a subject's stretch of the pool covers all of its vertices, and
        // asking per section would hand the same subject several
        DeformPool.Slot deformSlot =
                gpuMesh != null && palette != null && mesh.isSkinned() && DeformPolicy.wants(renderer)
                        ? DeformScheduler.request(renderer, gpuMesh, palette, cloth)
                        : null;
        // Once for the whole mesh too: a sort orders every section in one pass, and asking per section would invert
        // the model matrix per section for the same answer. Only geometry drawn as authored: the centroids are the
        // mesh's own, so a deformed subject's triangles are no longer where they say.
        int sortedIndices = gpuMesh != null && palette == null && renderer.sortMode() == MeshSortMode.DISTANCE
                ? SortedMeshes.get(renderer, mesh, gpuMesh, pose.pose())
                : -1;
        // who is wearing this — the local player standing in for one in a preview — for the sources
        // and the material kinds that depend on it: a skin, the armor in a slot
        MaterialDrawContext materialContext =
                new MaterialDrawContext(VanillaDrawing.hostFor(renderer), renderer.owner(), renderer.isEditorTree());
        // Unreal's overlay batch casts no shadow and is culled past its draw distance; the pose's
        // translation is camera-relative, so its length is the distance from the eye
        float overlayReach = renderer.getOverlayMaterialMaxDrawDistance();
        boolean overlays = !IrisCompat.isShadowPass()
                && (overlayReach <= 0f
                        || pose.pose().getTranslation(TRANSLATION).lengthSquared() <= overlayReach * overlayReach);
        var host = renderer.hostEntity();
        if (recording != null && host != null) {
            passesByEntity.put(host.getId(), new ArrayList<>());
        }
        UnaryOperator<MaterialData> values = renderer::withParameterValues;
        boolean instanced = !morphed && renderer.allowsInstancing() && context.allowInstancing();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (s == simulatedOnly) {
                continue;
            }
            SubMesh submesh = mesh.submesh(s);
            if (!renderer.isSectionShown(s)
                    || (skinnedRenderer != null && !skinnedRenderer.isMaterialSectionShown(submesh.materialSlot()))) {
                if (tellsCloth) {
                    tellsCloth = false;
                    worn.noteDrawn();
                }
                continue;
            }
            Material slotMaterial = renderer.materialForSlot(submesh.materialSlot());
            List<Material> slotOverlays = overlays ? renderer.overlaysForSlot(submesh.materialSlot()) : List.of();
            List<DrawMaterial> passes = MaterialPassCache.get(renderer, s, overlays, slotMaterial, slotOverlays);
            if (passes == null) {
                passes = passes(slotMaterial, slotOverlays, values, materialContext, overlays);
                MaterialPassCache.keep(renderer, s, overlays, slotMaterial, slotOverlays, passes);
            }
            record(host, slotMaterial, passes);
            if (passes.isEmpty()) {
                if (skinnedRenderer != null && skinnedRenderer.fallbackWhenHidden() && materialContext.preview()) {
                    passes = List.of(DrawMaterial.of(CLOTH_PREVIEW_FALLBACK, false, null, materialContext, 0));
                } else {
                    continue; // a material that draws nothing this frame — no armor in that slot
                }
            }
            if (tellsCloth) {
                tellsCloth = false;
                worn.noteDrawn();
            }
            drawSection(
                    context,
                    renderer,
                    mesh,
                    gpuMesh,
                    s,
                    passes,
                    pose,
                    palette,
                    deformSlot,
                    cloth,
                    morphed,
                    instanced,
                    sortedIndices);
        }
        poseStack.popPose();
    }

    /**
     * Draws geometry no renderer holds with one material, at the pose stack's top — a World UI's panel. Every section
     * goes as a renderer's rigid section does, so the material is drawn the way it is on a mesh: lit, under a shader
     * pack, late, into a shadow.
     *
     * @param owner  what the geometry is drawn for, which a pack's batch keeps its posed vertices against
     * @param values the material of each pass as it is to be drawn
     */
    public static void drawWithMaterial(
            PrefabRenderContext context,
            Object owner,
            Mesh mesh,
            @Nullable Material material,
            MaterialDrawContext materialContext,
            UnaryOperator<MaterialData> values,
            boolean castsShadow) {
        boolean shadowPass = IrisCompat.isShadowPass();
        if (!castsShadow && shadowPass) {
            return;
        }
        MeshRenderData gpuMesh = MeshRenderCache.get(mesh);
        PoseStack.Pose pose = context.poseStack().last();
        for (int s = 0; s < mesh.submeshCount(); s++) {
            List<DrawMaterial> passes = passes(material, List.of(), values, materialContext, !shadowPass);
            record(null, material, passes);
            if (!passes.isEmpty()) {
                drawSection(context, owner, mesh, gpuMesh, s, passes, pose, null, null, null, false, false, -1);
            }
        }
    }

    /** What a scenario reads of one section's passes ({@link #recordTextures}); nothing while nothing records. */
    private static void record(@Nullable Entity host, @Nullable Material slotMaterial, List<DrawMaterial> passes) {
        if (recording == null) {
            return;
        }
        String key = slotMaterial == null ? "" : slotMaterial.name();
        List<ResourceLocation> textures = new ArrayList<>(passes.size());
        for (DrawMaterial pass : passes) {
            textures.add(pass.texture());
        }
        passesByMaterial.put(key, textures);
        if (!passes.isEmpty()) {
            DrawMaterial first = passes.get(0);
            recording.put(key, first.texture());
            tintsByMaterial.put(key, new float[] {first.r(), first.g(), first.b(), first.a()});
        }
        if (host != null && !passes.isEmpty()) {
            recordingByEntity
                    .computeIfAbsent(host.getId(), id -> new LinkedHashMap<>())
                    .put(key, passes.get(0).texture());
            passesByEntity.get(host.getId()).add(textures);
        }
    }

    /**
     * Draws one section's passes by the first path that can take them: late, in a pack's batch, through
     * a pack's program, by our programs after the pack, instanced, one draw, or on the CPU.
     *
     * @param owner     what the section is drawn for: the renderer, which a pack's batch keeps a subject against
     * @param instanced whether the section may join an instanced draw
     */
    private static void drawSection(
            PrefabRenderContext context,
            Object owner,
            Mesh mesh,
            @Nullable MeshRenderData gpuMesh,
            int s,
            List<DrawMaterial> passes,
            PoseStack.Pose pose,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            @Nullable ClothInstance cloth,
            boolean morphed,
            boolean instanced,
            int sortedIndices) {
        SubMesh submesh = mesh.submesh(s);
        MeshSection section = gpuMesh == null ? null : gpuMesh.streams().section(s);
        // Per section, not per mesh: a rigged model routinely carries a submesh with no weights (a prop, a blade,
        // a fixed eye), rigid geometry drawn at the subject's transform while the character around it deforms.
        boolean skinned = palette != null && submesh.isSkinned();
        // So it keeps the rigid path even inside a deformed mesh. The compute pass did write its vertices (the
        // skin stream pins an unweighted vertex to joint 0), but drawing them would move a prop by the root bone.
        DeformPool.Slot sectionSlot = skinned ? deformSlot : null;
        SkinPalette sectionPalette = sectionSlot != null ? null : skinned ? palette : null;
        RenderPath path = sectionSlot != null
                ? RenderPath.COMPUTE_DEFORMED
                : skinned ? RenderPath.VERTEX_SKINNED : RenderPath.RIGID;
        // A cloth's section with no room in the pool, or no compute stage, has only the CPU to blend it on: the
        // vertex shader skins and knows nothing of the cloth.
        boolean clothSection = cloth != null && skinned && s == cloth.renderSubmesh();
        boolean cpuOnly = clothSection && sectionSlot == null;
        if (clothSection) {
            RenderPaths.countCloth(!cpuOnly);
        }
        // A morphed subject draws its own copy of the vertices, deformed on the CPU, the one case where the mesh's
        // own stream is not shared (doc 35 Q3 is about removing it): every path below takes it, but it never joins
        // an instanced draw or a pack's batch.
        boolean onTheGpu = gpuMesh != null && !cpuOnly;
        if (onTheGpu && LatePass.takes(passes.get(0))) {
            // the whole section late, its overlays with it in order, so each lands on the pass
            // under it (doc 77 §3.4)
            StudioProfiler.beginSubmit();
            if (sectionSlot != null) {
                DeformScheduler.runQueuedWork();
            }
            boolean shadowPass = IrisCompat.isShadowPass();
            boolean beforeTranslucent = LatePass.drawsBeforeTranslucent(passes.get(0));
            for (DrawMaterial pass : passes) {
                if (!shadowPass) {
                    LatePass.queue(
                            gpuMesh,
                            section,
                            sectionPalette,
                            sectionSlot,
                            pose,
                            pass,
                            context.packedLight(),
                            MeshDrawCall.defaultOverlay(),
                            sortedIndices,
                            instanced,
                            false,
                            beforeTranslucent);
                } else if (pass.castsShadow()) {
                    // the pack's shadow program casts it, a silhouette: the pack's shadow vertex stage distorts
                    // what ours would draw undistorted
                    IrisDrawCall.draw(
                            mesh,
                            gpuMesh,
                            section,
                            skinned,
                            sectionSlot,
                            pose,
                            pass,
                            context.packedLight(),
                            MeshDrawCall.defaultOverlay(),
                            sortedIndices);
                }
            }
            StudioProfiler.endSubmit();
            // only its shadow is the pack's
            RenderPaths.count(shadowPass ? RenderPath.SHADER_PACK : path);
            return;
        }
        if (onTheGpu && passes.size() > 1 && !IrisCompat.isShadowPass()) {
            passes = queueLateOverlays(
                    passes, gpuMesh, section, sectionPalette, sectionSlot, pose, context, sortedIndices, instanced);
        }
        // Before the instanced branch, and that order is the decision: a pack's entity program has no
        // gl_InstanceID and no instance texture, so under a pack batching is unavailable and offering it first
        // would silently win. A pass of our own left here outside the shadow pass (the hands', a screen's: drawn
        // after the late pass's window) is drawn our way, the section's other passes with it; in the shadow pass
        // the pack's shadow program casts it.
        boolean ownPass = false;
        for (DrawMaterial pass : passes) {
            ownPass |= pass.ownUnderPack();
        }
        if (onTheGpu && IrisCompat.isUsingShaderPack() && (!ownPass || IrisCompat.isShadowPass())) {
            // drawn with the rest of the pass's when it can be, many subjects to a draw (doc 37 §8)
            StudioProfiler.beginSubmit();
            boolean batched = sortedIndices < 0
                    && !morphed
                    && IrisBatch.queue(
                            owner,
                            mesh,
                            gpuMesh,
                            section,
                            deformSlot,
                            palette != null && mesh.isSkinned(),
                            pose,
                            passes,
                            context.packedLight(),
                            MeshDrawCall.defaultOverlay(),
                            context.bufferSource());
            StudioProfiler.endSubmit();
            if (batched) {
                RenderPaths.count(RenderPath.SHADER_PACK);
                return;
            }
            StudioProfiler.beginSubmit();
            if (sectionSlot != null) {
                // the pack draws from the pool, so the dispatch has to have happened (a latency fix, as below)
                DeformScheduler.runQueuedWork();
            }
            boolean shaded = IrisDrawCall.draw(
                    mesh,
                    gpuMesh,
                    section,
                    skinned,
                    sectionSlot,
                    pose,
                    passes.get(0),
                    context.packedLight(),
                    MeshDrawCall.defaultOverlay(),
                    sortedIndices);
            // the rest only over a first pass the pack drew: over our own they would put the pack's lighting on
            // half a section. A pass the pack has no program for is left out rather than drawn our way on top
            for (int p = 1; shaded && p < passes.size(); p++) {
                if (IrisDrawCall.draw(
                        mesh,
                        gpuMesh,
                        section,
                        skinned,
                        sectionSlot,
                        pose,
                        passes.get(p),
                        context.packedLight(),
                        MeshDrawCall.defaultOverlay(),
                        sortedIndices)) {
                    RenderPaths.countDrawCall();
                }
            }
            StudioProfiler.endSubmit();
            if (shaded) {
                StudioProfiler.countDraw();
                RenderPaths.count(RenderPath.SHADER_PACK);
                RenderPaths.countDrawCall();
                return;
            }
            // fell through on purpose: false means this subject cannot go through the pack's program, so ours
            // draw it, as below
        }
        if (onTheGpu && !IrisCompat.isShadowPass() && LatePass.takesOurs()) {
            // what the pack's programs cannot take (skinned with no room in the pool) is drawn by ours after the
            // pack, as a pass of ours is
            StudioProfiler.beginSubmit();
            if (sectionSlot != null) {
                DeformScheduler.runQueuedWork();
            }
            for (DrawMaterial pass : passes) {
                LatePass.queue(
                        gpuMesh,
                        section,
                        sectionPalette,
                        sectionSlot,
                        pose,
                        pass,
                        context.packedLight(),
                        MeshDrawCall.defaultOverlay(),
                        sortedIndices,
                        instanced,
                        false,
                        false);
            }
            StudioProfiler.endSubmit();
            RenderPaths.count(path);
            return;
        }
        if (onTheGpu && instanced && InstanceBatcher.isAvailable()) {
            // instanced path: queue it, and the whole crowd goes out in one call per group at
            // the end of the entity pass — pass by pass, so every overlay lands on its base
            StudioProfiler.beginSubmit();
            for (DrawMaterial pass : passes) {
                InstanceBatcher.enqueue(
                        gpuMesh,
                        section,
                        pass,
                        pose.pose(),
                        sectionPalette,
                        sectionSlot,
                        context.packedLight(),
                        MeshDrawCall.defaultOverlay());
            }
            StudioProfiler.endSubmit();
            // counted here though the draw happens at the flush: the batcher counts calls, not sections
            RenderPaths.count(path);
            return;
        }
        if (gpuMesh != null
                && !cpuOnly
                && context.allowInstancing()
                && sectionPalette == null
                && !InstanceBatcher.orderFree(passes.get(0))
                && InstanceBatcher.isAvailable()
                && !IrisCompat.isUsingShaderPack()) {
            // where a flush follows, a section whose order matters (one that blends, say) waits for it, so the groups'
            // opaque surfaces are under it rather than drawn after it (doc 79 §6.3)
            StudioProfiler.beginSubmit();
            InstanceBatcher.defer(
                    gpuMesh,
                    section,
                    sectionSlot,
                    pose,
                    passes,
                    context.packedLight(),
                    MeshDrawCall.defaultOverlay(),
                    sortedIndices);
            StudioProfiler.endSubmit();
            RenderPaths.count(path);
            return;
        }
        if (gpuMesh != null && !cpuOnly) {
            StudioProfiler.beginSubmit();
            if (sectionSlot != null) {
                // This subject's deformation runs now, with its barrier, because a draw that is not batched (an
                // inventory doll) is not inside any flush. A latency fix, not the only flush: the level still renders
                // behind an open screen, so the world's AFTER_ENTITIES handler runs what such a draw queued, a frame
                // later. Without this it would draw last frame's pose (and, on the very first frame, a stretch of pool
                // nobody had written yet).
                DeformScheduler.runQueuedWork();
            }
            boolean drawn = MeshDrawCall.draw(
                    gpuMesh,
                    section,
                    sectionPalette,
                    sectionSlot,
                    pose,
                    passes.get(0),
                    context.packedLight(),
                    MeshDrawCall.defaultOverlay(),
                    sortedIndices);
            for (int p = 1; drawn && p < passes.size(); p++) {
                if (MeshDrawCall.draw(
                        gpuMesh,
                        section,
                        sectionPalette,
                        sectionSlot,
                        pose,
                        passes.get(p),
                        context.packedLight(),
                        MeshDrawCall.defaultOverlay(),
                        sortedIndices)) {
                    RenderPaths.countDrawCall();
                }
            }
            StudioProfiler.endSubmit();
            if (drawn) {
                StudioProfiler.countDraw();
                RenderPaths.count(path);
                RenderPaths.countDrawCall();
                return;
            }
        }

        // The CPU fallback honours the blend mode and nothing else a material says: a vanilla RenderType is a
        // fixed bundle of state (its cull mode and 0.1 cutoff are baked in), so this path cannot agree with the
        // two above — one more reason it is a fallback and counted. Each pass goes through the render type its
        // shader names for this (a glint through vanilla's entityGlintDirect), which the buffer source draws
        // after the entity batches. Skinning and re-submission are separate halves because different work fixes
        // them: skinning moves to the vertex shader, re-submission is fixed by uploading the mesh once.
        if (skinned) {
            // the GPU path was expected and did not happen: the shader failed to load or the mesh has no uploaded
            // buffer. Correct, but an order of magnitude slower and silent, so it is counted and scenarios assert
            // the count stays zero.
            StudioProfiler.beginSkin();
            SKINNER.skin(submesh, palette);
            if (cpuOnly) {
                cloth.blend(SKINNER.positions(), SKINNER.normals());
            }
            StudioProfiler.endSkin();
        }
        StudioProfiler.beginSubmit();
        for (DrawMaterial pass : passes) {
            VertexConsumer consumer = context.bufferSource().getBuffer(pass.cpuRenderType());
            MeshDrawHelper.drawSubMesh(
                    consumer,
                    pose,
                    submesh,
                    skinned ? SKINNER.positions() : submesh.positions(),
                    skinned ? SKINNER.normals() : submesh.normals(),
                    pass.r(),
                    pass.g(),
                    pass.b(),
                    pass.a(),
                    context.packedLight(),
                    pass.packTexture());
            RenderPaths.countDrawCall();
        }
        StudioProfiler.endSubmit();
        StudioProfiler.countDraw();
        // Both branches, not just the skinned one: re-submitting a rigid mesh's vertices every frame is the same
        // fault as skinning them on the CPU (the 22 µs a submesh doc 08 §6.2 measured), and went uncounted.
        RenderPaths.count(RenderPath.CPU);
    }

    /**
     * The passes of a section drawn now, its first among them: those after it that the late pass takes are queued
     * there, to be drawn over it — under a pack over what the pack drew, and so pulled towards the camera (doc 77
     * §3.4). The list as it was when none is.
     */
    private static List<DrawMaterial> queueLateOverlays(
            List<DrawMaterial> passes,
            MeshRenderData gpuMesh,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            PrefabRenderContext context,
            int sortedIndices,
            boolean instanced) {
        List<DrawMaterial> now = null;
        boolean beforeTranslucent = false;
        for (int p = 1; p < passes.size(); p++) {
            DrawMaterial pass = passes.get(p);
            if (LatePass.takes(pass)) {
                if (now == null) {
                    now = new ArrayList<>(passes.subList(0, p));
                    beforeTranslucent = LatePass.drawsBeforeTranslucent(pass);
                }
                LatePass.queue(
                        gpuMesh,
                        section,
                        palette,
                        slot,
                        pose,
                        pass,
                        context.packedLight(),
                        MeshDrawCall.defaultOverlay(),
                        sortedIndices,
                        instanced,
                        // over what the pack drew only while it draws the level: in an editor's viewport ours drew it
                        LatePass.takesOurs(),
                        beforeTranslucent);
            } else if (now != null) {
                now.add(pass);
            }
        }
        return now == null ? passes : now;
    }

    /**
     * Whether this draw is a body drawn into a screen: vanilla turns the entity dispatcher's shadows off around a doll's
     * draw ({@code InventoryScreen.renderEntityInInventory}), as {@code FirstPersonBody} also reads it.
     */
    private static boolean intoScreen() {
        return !((EntityRenderDispatcherAccessor) Minecraft.getInstance().getEntityRenderDispatcher())
                .entitystudio$shouldRenderShadow();
    }

    /**
     * The cloth this draw blends into its section, or null: none on the renderer, none simulated yet, built on another
     * mesh than this one (the renderer's mesh changed since its last step), or drawn from inside the body where a bone
     * it hangs from is collapsed — then its part is collapsed with the rest, skinned.
     */
    @Nullable
    private static ClothInstance clothFor(MeshRendererBase renderer, Mesh mesh, PrefabRenderContext context) {
        if (!(renderer instanceof SkinnedMeshRendererComponent skinned)) {
            return null;
        }
        ClothInstance cloth = skinned.clothInstance();
        if (cloth == null || !cloth.drawsOn(mesh)) {
            return null;
        }
        return context.firstPerson() && cloth.collapsedInFirstPerson() ? null : cloth;
    }

    /**
     * One section's passes for this draw: its slot's material's, then its overlays', each as {@code values} has it —
     * with a renderer's parameter values on it ({@link MeshRendererBase#withParameterValues}).
     *
     * <p>None at all when the slot's material makes none (no armor in that slot), and then no overlays either: a
     * glint over nothing would be a glint on the air. An unassigned slot, or a kind this client cannot draw, draws
     * visibly unassigned.
     */
    private static List<DrawMaterial> passes(
            @Nullable Material slotMaterial,
            List<Material> overlays,
            UnaryOperator<MaterialData> values,
            MaterialDrawContext context,
            boolean withOverlays) {
        // A pair of lists per depth, not one shared scratch: a resolver may draw (a camera's picture), and a draw
        // that came back in here would clear the lists the outer one is filling. The section is drawn before the
        // next one asks at the same depth, so a depth's lists are free by then.
        int depth = passesDepth++;
        try {
            while (COLLECTED.size() <= depth) {
                COLLECTED.add(new ArrayList<>(4));
                PASSES.add(new ArrayList<>(4));
            }
            List<MaterialPass> collected = COLLECTED.get(depth);
            List<DrawMaterial> out = PASSES.get(depth);
            collected.clear();
            out.clear();
            if (slotMaterial == null || !MaterialPassProviders.collect(slotMaterial, context, false, collected)) {
                out.add(DrawMaterial.ofUnassigned(context));
            } else if (collected.isEmpty()) {
                return out;
            }
            if (withOverlays) {
                for (Material overlay : overlays) {
                    MaterialPassProviders.collect(overlay, context, true, collected);
                }
            }
            for (MaterialPass pass : collected) {
                // an overlay a material kind made for itself (an armor piece's glint) keeps the overlay rules
                // too: out of reach, or in a shadow pass, it is not drawn
                if (pass.overlay() && !withOverlays) {
                    continue;
                }
                out.add(DrawMaterial.of(
                        values.apply(pass.material()), pass.overlay(), pass.packItem(), context, out.size()));
            }
            return out;
        } finally {
            passesDepth--;
        }
    }

    private static final MaterialData CLOTH_PREVIEW_FALLBACK = MaterialData.defaultMaterial("cloth_preview");
    private static final List<List<MaterialPass>> COLLECTED = new ArrayList<>();
    private static final List<List<DrawMaterial>> PASSES = new ArrayList<>();
    private static int passesDepth;
}
