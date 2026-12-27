package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.client.far.FarDrawing;
import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.MaterialPass;
import com.lowdragmc.entitystudio.client.material.MaterialPassProviders;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ESShaders;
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
import com.lowdragmc.entitystudio.client.render.iris.PackFaceSplit;
import com.lowdragmc.entitystudio.client.render.iris.PackStage;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshLevels;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.client.render.mesh.MorphedMeshes;
import com.lowdragmc.entitystudio.client.render.mesh.SortedMeshes;
import com.lowdragmc.entitystudio.client.runtime.ESFrameDriver;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.mixin.client.EntityRenderDispatcherAccessor;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.CpuSkinner;
import com.lowdragmc.entitystudio.runtime.animation.PoseCopy;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.lowdragmc.entitystudio.runtime.prefab.ClothInstance;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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
 * for bit the ones the first one wrote — but under a shader pack: what lies over a pass another program drew (one of ours
 * over the pack's, {@link LatePass}; one the pack draws with another of its own, {@link PackStage}) is pulled towards
 * the camera instead.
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
        SkinnedMeshRendererComponent skinnedRenderer =
                renderer instanceof SkinnedMeshRendererComponent skinned ? skinned : null;
        ClothInstance worn = skinnedRenderer != null ? skinnedRenderer.clothInstance() : null;
        // asked of the renderer, not its running cloth: a cloth held still or not built yet leaves its stand-in out too
        int simulatedOnly = skinnedRenderer != null ? skinnedRenderer.hiddenClothSubmesh(mesh) : -1;
        // everything below looks up the level and the cut; not with a cloth, which writes back by the mesh's own vertex
        // indices
        boolean asAuthored = worn != null || simulatedOnly >= 0;
        int level = asAuthored ? 0 : MeshLevels.pick(mesh, pose.pose(), palette);
        context.drew(renderer, level);
        if (!asAuthored) {
            Mesh cut = PackFaceSplit.forDraw(mesh, level, pose.pose(), palette);
            if (cut != mesh) {
                mesh = cut; // of that level alone
                level = 0;
            }
        }
        // A renderer with morph weights draws its own copy of the geometry, so it cannot join the instanced batch
        // (doc 31 §3.3). One whose weights are all zero takes the shared buffers, which is why this asks the
        // renderer rather than the mesh.
        boolean morphed = MorphedMeshes.isMorphed(renderer, mesh);
        MeshRenderData gpuMesh =
                morphed ? MorphedMeshes.get(renderer, mesh) : MaterialPassCache.buffers(renderer, mesh);
        // the cloth blended into one section after its skinning (doc 72 §4.7); the stand-in it is simulated on, when
        // that is another section, left out
        ClothInstance cloth = palette == null ? null : clothFor(renderer, mesh, context);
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
                ? SortedMeshes.get(renderer, mesh, level, gpuMesh, pose.pose())
                : -1;
        // who is wearing this, for the sources and the material kinds that depend on it: made when a section's passes
        // are worked out, which a kept section's are not
        MaterialDrawContext materialContext = null;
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
        boolean instanced = !morphed && renderer.allowsInstancing() && context.allowInstancing();
        float[] customData = renderer.customPrimitiveDataForDraw();
        int light = lightFor(context, renderer, mesh, pose.pose());
        boolean batchedAway = renderer.staticBatchedSections() != 0 && StaticBatches.appliesTo(context);
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (s == simulatedOnly || batchedAway && renderer.isSectionStaticBatched(s)) {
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
                if (materialContext == null) {
                    materialContext = materialContextOf(renderer);
                }
                int slot = submesh.materialSlot();
                passes = passes(
                        slotMaterial,
                        slotOverlays,
                        pass -> renderer.withParameterValues(slot, pass),
                        materialContext,
                        overlays);
                MaterialPassCache.keep(renderer, s, overlays, slotMaterial, slotOverlays, passes);
            }
            record(host, slotMaterial, passes);
            if (passes.isEmpty()) {
                boolean fallback = skinnedRenderer != null && skinnedRenderer.fallbackWhenHidden();
                if (fallback && materialContext == null) {
                    materialContext = materialContextOf(renderer);
                }
                if (fallback && materialContext.preview()) {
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
                    level,
                    gpuMesh,
                    s,
                    passes,
                    pose,
                    palette,
                    deformSlot,
                    cloth,
                    morphed,
                    instanced,
                    sortedIndices,
                    customData,
                    light);
        }
        poseStack.popPose();
    }

    /**
     * Whether {@link #draw} draws section {@code s} of a skinned mesh in third person now, by its rules: what
     * {@link PoseCopy.Sections#SHOWN} asks, and a material that draws something this frame (an armour slot with no
     * armour in it draws nothing), or the editor's stand-in material for a hidden cloth. What a copy of the body takes.
     * Render thread.
     */
    public static boolean drawsSection(SkinnedMeshRendererComponent renderer, Mesh mesh, int s) {
        if (!PoseCopy.Sections.SHOWN.drawn(renderer, mesh, s)) {
            return false;
        }
        return slotPass(renderer, mesh.submesh(s).materialSlot()) != null
                || (renderer.fallbackWhenHidden() && materialContextOf(renderer).preview());
    }

    /** The first pass a material slot is drawn with this frame; null when it draws nothing. Render thread. */
    @Nullable
    public static DrawMaterial slotPass(MeshRendererBase renderer, int slot) {
        List<DrawMaterial> passes = passes(
                renderer.materialForSlot(slot),
                List.of(),
                pass -> renderer.withParameterValues(slot, pass),
                materialContextOf(renderer),
                false);
        return passes.isEmpty() ? null : passes.get(0);
    }

    /**
     * The packed light a renderer is drawn with: its tree's, marked to be taken where each vertex is
     * ({@link LevelLightVolume#PER_VERTEX}) when the renderer asks for that and it is drawn in the level, as itself
     * (doc 82). The box it stands in is asked of {@link LevelLightVolume} here, before any of its sections is queued.
     * Not into a screen, the hands' pass or an editor's viewport (none of which is culled by the level's view), nor a
     * shadow, which takes no light.
     */
    static int lightFor(PrefabRenderContext context, MeshRendererBase renderer, Mesh mesh, Matrix4f pose) {
        int light = context.packedLight();
        return litPerVertex(context, renderer.lightSampling(), mesh.bounds(), pose, renderer)
                ? light | LevelLightVolume.PER_VERTEX
                : light;
    }

    /**
     * Whether what fills {@code box} at {@code pose} is to be lit where each vertex is; if so its light has been asked
     * for, for this frame.
     *
     * @param renderer the mesh renderer it is, for how far its bones and cloth take it past the box; null for anything
     *                 else
     */
    static boolean litPerVertex(
            PrefabRenderContext context,
            LightSampling sampling,
            float[] box,
            Matrix4f pose,
            @Nullable MeshRendererBase renderer) {
        if (sampling == LightSampling.POINT
                || context.cull() == null
                || intoScreen()
                || IrisCompat.isShadowPass()
                || FarDrawing.isDrawingCopy()) {
            return false;
        }
        Vector3f corner = LIGHT_CORNER;
        if (sampling == LightSampling.AUTO) {
            // its own sides at the pose's scale along each: the same however it is turned
            pose.getScale(corner);
            float longest = Math.max(
                    (box[3] - box[0]) * corner.x, Math.max((box[4] - box[1]) * corner.y, (box[5] - box[2]) * corner.z));
            if (!sampling.perVertex(longest)) {
                return false;
            }
        }
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            pose.transformPosition(
                    (i & 1) == 0 ? box[0] : box[3],
                    (i & 2) == 0 ? box[1] : box[4],
                    (i & 4) == 0 ? box[2] : box[5],
                    corner);
            minX = Math.min(minX, corner.x);
            minY = Math.min(minY, corner.y);
            minZ = Math.min(minZ, corner.z);
            maxX = Math.max(maxX, corner.x);
            maxY = Math.max(maxY, corner.y);
            maxZ = Math.max(maxZ, corner.z);
        }
        // the pose is camera-relative; and where the culling has it drawn besides, which follows a skinned mesh's bones
        // and its cloth past the mesh as authored
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        AABB seen = renderer == null ? null : RenderBounds.seenBox(renderer);
        return seen == null
                ? LevelLightVolume.require(
                        Minecraft.getInstance().level,
                        camera.x + minX,
                        camera.y + minY,
                        camera.z + minZ,
                        camera.x + maxX,
                        camera.y + maxY,
                        camera.z + maxZ)
                : LevelLightVolume.require(
                        Minecraft.getInstance().level,
                        Math.min(camera.x + minX, seen.minX),
                        Math.min(camera.y + minY, seen.minY),
                        Math.min(camera.z + minZ, seen.minZ),
                        Math.max(camera.x + maxX, seen.maxX),
                        Math.max(camera.y + maxY, seen.maxY),
                        Math.max(camera.z + maxZ, seen.maxZ));
    }

    private static final Vector3f LIGHT_CORNER = new Vector3f();

    // ---- a still tree's renderer, drawn again from what it was drawn with (doc 79 §6.12)

    /**
     * What {@link #draw} does with a rigid renderer in the usual case, written down: its buffers, and for each section
     * the slot's material, its overlays and the passes {@link MaterialPassCache} kept for them, each pass queued for an
     * instanced draw. Drawn again from that ({@link #drawAgain}) while all of it is what the renderer still has and
     * {@link #keptDrawsHold} says the frame sends no section another way: what {@code draw} would do, without walking
     * its decisions, looking each section's mesh and passes up, or keying each pass's group again. A still tree's list
     * ({@code StillDraws}) is made of these.
     *
     * <p>Only what {@code draw} would queue as instances of a shared section, as it would queue them: no bone palette,
     * morph weights, cloth or sorted order, no overlay kept within a draw distance (which pass list a section takes
     * depends on the camera), no pass drawn late. Whatever else {@code draw} reads of the renderer is read again before
     * every draw, and anything that no longer holds sends the renderer the usual way, whole: no section is queued until
     * every section has been checked.
     */
    static final class KeptDraw {
        private final MeshRendererBase renderer;
        private final ESObject owner;
        private final Mesh mesh;
        private final MeshRenderData buffers;
        private final int morphVersion;
        private final float overlayReach;
        /**
         * Its object's matrix in the tree. Drawn again only from a still tree's list, which holds only while every TRS
         * it is worked out from reads as it was written down, and nothing it hangs from moves by itself
         * ({@code RenderBounds.Tape}): working it out again every frame was a twentieth of a level's render thread.
         */
        private final Matrix4f world;
        /** Per submesh: its material slot, and what it was drawn with. */
        private final int[] slots;

        private final Material[] materials;
        private final List<?>[] overlays;
        private final List<?>[] passes;

        /**
         * Whether any pass reads custom primitive data, so a draw asks the renderer for its data only then. It holds
         * while the passes are these, which every draw checks first.
         */
        private boolean readsCustomData;

        private KeptDraw(
                MeshRendererBase renderer, ESObject owner, Mesh mesh, MeshRenderData buffers, int sectionCount) {
            this.renderer = renderer;
            this.owner = owner;
            this.mesh = mesh;
            this.buffers = buffers;
            this.morphVersion = renderer.morphVersion();
            this.overlayReach = renderer.getOverlayMaterialMaxDrawDistance();
            this.world = new Matrix4f(owner.transform().localToWorld());
            this.slots = new int[sectionCount];
            this.materials = new Material[sectionCount];
            this.overlays = new List<?>[sectionCount];
            this.passes = new List<?>[sectionCount];
        }

        /**
         * What {@link #draw} would draw {@code renderer} with now, written down; null when it would take any other way
         * than the one written down here, or a section's passes are not kept (worked out every frame, or not yet).
         */
        @Nullable
        static KeptDraw of(MeshRendererBase renderer) {
            Mesh mesh = renderer.mesh();
            ESObject owner = renderer.owner();
            if (mesh == null
                    || owner == null
                    || renderer instanceof SkinnedMeshRendererComponent
                    || MorphedMeshes.isMorphed(renderer, mesh)
                    || !renderer.allowsInstancing()
                    || renderer.sortMode() == MeshSortMode.DISTANCE
                    || renderer.getOverlayMaterialMaxDrawDistance() > 0f) {
                return null;
            }
            MeshRenderData buffers = MaterialPassCache.buffers(renderer, mesh);
            if (buffers == null) {
                return null;
            }
            KeptDraw kept = new KeptDraw(renderer, owner, mesh, buffers, mesh.submeshCount());
            for (int s = 0; s < mesh.submeshCount(); s++) {
                int slot = mesh.submesh(s).materialSlot();
                Material material = renderer.materialForSlot(slot);
                List<Material> overlays = renderer.overlaysForSlot(slot);
                List<DrawMaterial> passes = MaterialPassCache.find(renderer, s, true, material, overlays);
                if (passes == null) {
                    return null;
                }
                for (int p = 0; p < passes.size(); p++) {
                    // drawn late in the level, whatever else holds, or once more there
                    if (passes.get(p).samplesScene() || passes.get(p).refracts()) {
                        return null;
                    }
                    kept.readsCustomData |= passes.get(p).customDataTexels() > 0;
                }
                kept.slots[s] = slot;
                kept.materials[s] = material;
                kept.overlays[s] = overlays;
                kept.passes[s] = passes;
            }
            return kept;
        }

        MeshRendererBase renderer() {
            return renderer;
        }

        /**
         * Queues the renderer as {@link #draw} would, at its object's place now; false, having queued nothing, when
         * anything written down no longer holds. {@link #keptDrawsHold} is the caller's to ask, once for a tree.
         */
        boolean drawAgain(PrefabRenderContext context) {
            if (renderer.mesh() != mesh
                    || renderer.owner() != owner
                    || buffers.isClosed()
                    || renderer.morphVersion() != morphVersion
                    || !renderer.allowsInstancing()
                    || renderer.sortMode() == MeshSortMode.DISTANCE
                    || renderer.getOverlayMaterialMaxDrawDistance() != overlayReach) {
                return false;
            }
            boolean batchedAway = renderer.staticBatchedSections() != 0 && StaticBatches.appliesTo(context);
            int drawn = 0;
            for (int s = 0; s < slots.length; s++) {
                if (!renderer.isSectionShown(s) || batchedAway && renderer.isSectionStaticBatched(s)) {
                    continue;
                }
                int slot = slots[s];
                Material material = renderer.materialForSlot(slot);
                List<Material> overlaysNow = renderer.overlaysForSlot(slot);
                if (material != materials[s]
                        || overlaysNow != overlays[s]
                        || MaterialPassCache.find(renderer, s, true, material, overlaysNow) != passes[s]) {
                    return false;
                }
                drawn++;
            }
            // as draw multiplies the object's matrix onto the pose stack's top, bit for bit
            Matrix4f model = KEPT_MODEL.set(context.poseStack().last().pose()).mul(world);
            int light = lightFor(context, renderer, mesh, model);
            int level = MeshLevels.pick(mesh, model, null);
            context.drew(renderer, level);
            int overlay = MeshDrawCall.defaultOverlay();
            float[] customData = readsCustomData ? renderer.customPrimitiveDataForDraw() : null;
            boolean takesDepths = LatePass.takesDepths();
            StudioProfiler.beginSubmit();
            for (int s = 0; s < slots.length; s++) {
                if (!renderer.isSectionShown(s) || batchedAway && renderer.isSectionStaticBatched(s)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                List<DrawMaterial> sectionPasses = (List<DrawMaterial>) passes[s];
                MeshSection section = buffers.streams().section(level, s);
                if (sectionPasses.isEmpty() || section.indexCount() == 0) {
                    continue; // a material that draws nothing, or nothing of it at this level, as draw skips it
                }
                for (int p = 0; p < sectionPasses.size(); p++) {
                    InstanceBatcher.enqueue(
                            buffers, section, sectionPasses.get(p), model, null, null, light, overlay, customData);
                }
                DrawMaterial first = sectionPasses.get(0);
                if (takesDepths && LatePass.needsDepth(first)) {
                    PoseStack.Pose pose = KEPT_POSE.last();
                    pose.pose().set(model);
                    LatePass.queueDepth(unsorted(first, buffers, section, null, null, pose, light, true, customData));
                }
                RenderPaths.count(RenderPath.RIGID);
            }
            StudioProfiler.endSubmit();
            MaterialPassCache.countKept(drawn);
            keptDrawnThisFrame++;
            return true;
        }
    }

    private static final Matrix4f KEPT_MODEL = new Matrix4f();
    /** That as a depth is queued with, for which no normal matters. */
    private static final PoseStack KEPT_POSE = new PoseStack();

    private static int keptDrawFrame = Integer.MIN_VALUE;
    private static int keptDrawnThisFrame, keptDrawnLastFrame;

    /**
     * Whether nothing about this draw would send a {@link KeptDraw}'s sections another way than it wrote down: no
     * shader pack or its shadow pass, nothing recorded for a scenario, not into a screen, and instancing on hand.
     */
    static boolean keptDrawsHold(PrefabRenderContext context) {
        int frame = ESFrameDriver.drawnFrame();
        if (frame != keptDrawFrame) {
            keptDrawnLastFrame = keptDrawFrame == frame - 1 ? keptDrawnThisFrame : 0;
            keptDrawnThisFrame = 0;
            keptDrawFrame = frame;
        }
        return recording == null
                && context.allowInstancing()
                && ESClientConfig.materialCache()
                && !IrisCompat.isShadowPass()
                && !IrisCompat.isUsingShaderPack()
                && InstanceBatcher.isAvailable()
                // what the renderer's buffers are kept under ({@code MaterialPassCache.buffers})
                && ESShaders.isAvailable()
                && !intoScreen();
    }

    /** Renderers drawn from what a still tree kept of them ({@link KeptDraw}), the frame before this one. */
    public static int keptDrawnLastFrame() {
        int frame = ESFrameDriver.drawnFrame();
        return keptDrawFrame == frame ? keptDrawnLastFrame : keptDrawFrame == frame - 1 ? keptDrawnThisFrame : 0;
    }

    /** The same, so far this frame: what a scenario reads at a frame's end. */
    public static int keptDrawnThisFrame() {
        return keptDrawFrame == ESFrameDriver.drawnFrame() ? keptDrawnThisFrame : 0;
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
        PoseStack.Pose pose = context.poseStack().last();
        mesh = PackFaceSplit.forDraw(mesh, 0, pose.pose(), null);
        MeshRenderData gpuMesh = MeshRenderCache.get(mesh);
        for (int s = 0; s < mesh.submeshCount(); s++) {
            List<DrawMaterial> passes = passes(material, List.of(), values, materialContext, !shadowPass);
            record(null, material, passes);
            if (!passes.isEmpty()) {
                drawSection(
                        context,
                        owner,
                        mesh,
                        0,
                        gpuMesh,
                        s,
                        passes,
                        pose,
                        null,
                        null,
                        null,
                        false,
                        false,
                        -1,
                        null,
                        context.packedLight());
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
     * @param owner      what the section is drawn for: the renderer, which a pack's batch keeps a subject against
     * @param level      the mesh's level to draw; the CPU, asked for a mesh with no buffers, draws the mesh itself
     * @param instanced  whether the section may join an instanced draw
     * @param customData the renderer's custom primitive data as drawn this frame, or null for none
     */
    private static void drawSection(
            PrefabRenderContext context,
            Object owner,
            Mesh mesh,
            int level,
            @Nullable MeshRenderData gpuMesh,
            int s,
            List<DrawMaterial> passes,
            PoseStack.Pose pose,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot deformSlot,
            @Nullable ClothInstance cloth,
            boolean morphed,
            boolean instanced,
            int sortedIndices,
            @Nullable float[] customData,
            int light) {
        boolean shadowPass = IrisCompat.isShadowPass();
        if (shadowPass && !anyCastsShadow(passes)) {
            return;
        }
        SubMesh submesh = mesh.submesh(s);
        MeshSection section = gpuMesh == null ? null : gpuMesh.streams().section(level, s);
        if (level > 0 && section != null && section.indexCount() == 0) {
            return; // too small to be seen at this level
        }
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
        if (onTheGpu && !shadowPass) {
            queueRefractions(passes, gpuMesh, section, sectionPalette, sectionSlot, pose, light, instanced, customData);
            if (LatePass.takesDepths() && LatePass.needsDepth(passes.get(0))) {
                LatePass.queueDepth(unsorted(
                        passes.get(0),
                        gpuMesh,
                        section,
                        sectionPalette,
                        sectionSlot,
                        pose,
                        light,
                        instanced,
                        customData));
            }
        }
        boolean packTakesIt = onTheGpu && (!LatePass.takesOurs() || IrisDrawCall.takes(skinned, sectionSlot));
        if (packTakesIt && !shadowPass) {
            passes = withStandIns(passes);
        }
        if (onTheGpu && !shadowPass && (!packTakesIt || LatePass.takes(passes.get(0)))) {
            queueLate(
                    passes,
                    gpuMesh,
                    section,
                    sectionPalette,
                    sectionSlot,
                    pose,
                    light,
                    sortedIndices,
                    instanced,
                    customData);
            RenderPaths.count(path);
            return;
        }
        // those a pack draws once it starts on what is see-through: the first that waits for it, and what lies over it;
        // but for those over it that hide it, which it draws with the rest
        List<DrawMaterial> waiting = List.of();
        List<DrawMaterial> hiding = List.of();
        List<DrawMaterial> all = passes;
        if (onTheGpu && !shadowPass) {
            int from = IrisCompat.isUsingShaderPack() ? firstWaiting(passes) : passes.size();
            passes = DrawMaterial.withoutHidden(passes, from);
            DrawMaterial first = from < passes.size() ? passes.get(from) : null;
            all = queueLateOverlays(
                    passes,
                    from,
                    gpuMesh,
                    section,
                    sectionPalette,
                    sectionSlot,
                    pose,
                    light,
                    sortedIndices,
                    instanced,
                    customData);
            passes = all;
            if (first != null) {
                int now = all.indexOf(first);
                passes = all.subList(0, now);
                waiting = all.subList(now, all.size());
                for (int p = now; p < all.size(); p++) {
                    if (all.get(p).hidesWaiting()) {
                        if (hiding.isEmpty()) {
                            hiding = new ArrayList<>();
                            waiting = new ArrayList<>(waiting);
                        }
                        hiding.add(all.get(p));
                        waiting.remove(all.get(p));
                    }
                }
            }
        }
        // Before the instanced branch, and that order is the decision: a pack's entity program has no
        // gl_InstanceID and no instance texture, so an instanced draw offered first would silently win. A pass of our
        // own left here (a screen's, drawn outside the late pass's window) is drawn our way, the section's other
        // passes with it; but in the shadow pass by the pack's shadow program, whose vertex stage distorts what ours
        // would draw undistorted.
        if (onTheGpu && IrisCompat.isUsingShaderPack() && (shadowPass || !anyOwnUnderPack(passes))) {
            PackDraw draw = new PackDraw(
                    context,
                    owner,
                    mesh,
                    gpuMesh,
                    section,
                    pose,
                    skinned,
                    palette != null,
                    deformSlot,
                    morphed,
                    sortedIndices,
                    customData,
                    light);
            // with the glows the pack's entity program leaves out, for the pack's programs alone: ours, drawing it
            // below when the pack cannot, add the glow themselves
            boolean shaded = passes.isEmpty()
                    || draw.of(shadowPass ? passes : DrawMaterial.withPackGlows(passes), PackStage.NOW);
            if (shaded) {
                if (!hiding.isEmpty()) {
                    draw.of(DrawMaterial.withPackGlows(hiding), PackStage.HIDES_WAITING);
                }
                if (waiting.size() == all.size()) {
                    draw.of(waiting, PackStage.WAITS);
                } else if (!waiting.isEmpty()) {
                    draw.of(DrawMaterial.withDepthUnderDecals(all, waiting), PackStage.WAITS_OVER);
                }
                RenderPaths.count(RenderPath.SHADER_PACK);
                return;
            }
            // fell through on purpose: false means this subject cannot go through the pack's program, so ours
            // draw it, as below; but into the shadow map, which only the pack's know how to lay out, through vanilla's
            // render type, whose program there is the pack's
            onTheGpu = !shadowPass;
        }
        passes = all; // the first of them the pack does not draw: ours draw them all
        if (onTheGpu && LatePass.takesOurs()) {
            // what the pack has no program for is drawn by ours after the pack, as a pass of ours is
            queueLate(
                    passes,
                    gpuMesh,
                    section,
                    sectionPalette,
                    sectionSlot,
                    pose,
                    light,
                    sortedIndices,
                    instanced,
                    customData);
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
                        light,
                        MeshDrawCall.defaultOverlay(),
                        customData);
            }
            StudioProfiler.endSubmit();
            // counted here though the draw happens at the flush: the batcher counts calls, not sections
            RenderPaths.count(path);
            return;
        }
        if (onTheGpu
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
                    light,
                    MeshDrawCall.defaultOverlay(),
                    sortedIndices,
                    customData);
            StudioProfiler.endSubmit();
            RenderPaths.count(path);
            return;
        }
        if (onTheGpu) {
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
                    light,
                    MeshDrawCall.defaultOverlay(),
                    sortedIndices,
                    customData);
            for (int p = 1; drawn && p < passes.size(); p++) {
                if (MeshDrawCall.draw(
                        gpuMesh,
                        section,
                        sectionPalette,
                        sectionSlot,
                        pose,
                        passes.get(p),
                        light,
                        MeshDrawCall.defaultOverlay(),
                        sortedIndices,
                        customData)) {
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
                    light,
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
     * A section drawn with the shader pack's programs.
     *
     * @param rigged whether the mesh is posed by a palette, whatever this section of it is
     */
    private record PackDraw(
            PrefabRenderContext context,
            Object owner,
            Mesh mesh,
            MeshRenderData gpuMesh,
            MeshSection section,
            PoseStack.Pose pose,
            boolean skinned,
            boolean rigged,
            @Nullable DeformPool.Slot deformSlot,
            boolean morphed,
            int sortedIndices,
            @Nullable float[] customData,
            int light) {

        /**
         * Draws {@code passes} of it, or keeps them for when the pack does: with the rest of what it draws then when they
         * can be, many subjects to a draw (doc 37 §8), and on their own when not.
         *
         * @return false when the pack cannot draw the first of them
         */
        boolean of(List<DrawMaterial> passes, PackStage stage) {
            StudioProfiler.beginSubmit();
            try {
                if (sortedIndices < 0
                        && !morphed
                        && IrisBatch.queue(
                                owner,
                                mesh,
                                gpuMesh,
                                section,
                                deformSlot,
                                rigged && mesh.isSkinned(),
                                pose,
                                passes,
                                light,
                                MeshDrawCall.defaultOverlay(),
                                customData,
                                stage,
                                context.bufferSource())) {
                    return true;
                }
                DeformPool.Slot sectionSlot = skinned ? deformSlot : null;
                if (sectionSlot != null) {
                    // the pack draws from the pool, so the dispatch has to have happened (a latency fix, as below)
                    DeformScheduler.runQueuedWork();
                }
                for (int p = 0; p < passes.size(); p++) {
                    boolean drawn = IrisDrawCall.draw(
                            mesh,
                            gpuMesh,
                            section,
                            skinned,
                            sectionSlot,
                            pose,
                            passes,
                            p,
                            light,
                            MeshDrawCall.defaultOverlay(),
                            sortedIndices,
                            customData,
                            stage);
                    if (!drawn && p == 0) {
                        // the rest only over a first pass the pack drew: over our own they would put the pack's
                        // lighting on half a section. One of them it has no program for is left out rather than drawn
                        // our way on top
                        return false;
                    }
                    if (drawn && !stage.waits()) {
                        RenderPaths.countDrawCall(); // what is kept is counted as it goes out
                    }
                }
                StudioProfiler.countDraw();
                return true;
            } finally {
                StudioProfiler.endSubmit();
            }
        }
    }

    /**
     * The first of a section's passes a shader pack draws once it starts on what is see-through, as many as there are
     * when none is: one whose program for that is still being built is ours to draw.
     */
    private static int firstWaiting(List<DrawMaterial> passes) {
        for (int p = 0; p < passes.size(); p++) {
            if (passes.get(p).waitsUnderPack() && !passes.get(p).ownUnderPack()) {
                return p;
            }
        }
        return passes.size();
    }

    /**
     * {@code passes} with what a pack drawing the level draws right under those of ours that have one ({@link
     * DrawMaterial#standIn}). The same list when none has; none of a section that is all ours, nor over a pass that
     * waits, over which the pack draws only what it lights.
     */
    private static List<DrawMaterial> withStandIns(List<DrawMaterial> passes) {
        if (!LatePass.takesOurs()
                || !IrisCompat.drawsLevel()
                || passes.get(0).standIn() == null && LatePass.takes(passes.get(0))
                || IrisCompat.unlitShader() == null) {
            return passes;
        }
        int from = firstWaiting(passes);
        List<DrawMaterial> with = null;
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial pass = passes.get(p);
            DrawMaterial under = p < from ? pass.standIn() : null;
            if (under != null && with == null) {
                with = new ArrayList<>(passes.size() + 1);
                with.addAll(passes.subList(0, p));
            }
            if (under != null) {
                with.add(under);
            }
            if (with != null) {
                with.add(pass);
            }
        }
        return with == null ? passes : with;
    }

    private static boolean anyCastsShadow(List<DrawMaterial> passes) {
        for (int p = 0; p < passes.size(); p++) {
            if (passes.get(p).castsShadow()) {
                return true;
            }
        }
        return false;
    }

    /** A whole section late, its overlays with it in order, so each lands on the pass under it (doc 77 §3.4). */
    private static void queueLate(
            List<DrawMaterial> passes,
            MeshRenderData gpuMesh,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            int light,
            int sortedIndices,
            boolean instanced,
            @Nullable float[] customData) {
        StudioProfiler.beginSubmit();
        if (slot != null) {
            DeformScheduler.runQueuedWork();
        }
        LatePass.Body body = new LatePass.Body(
                passes.get(0),
                gpuMesh,
                section,
                palette,
                slot,
                pose,
                light,
                MeshDrawCall.defaultOverlay(),
                sortedIndices,
                instanced,
                customData);
        LatePass.queue(body, passes);
        StudioProfiler.endSubmit();
    }

    /** What those of a section's passes that refract bend, whichever way the section itself is drawn. */
    private static void queueRefractions(
            List<DrawMaterial> passes,
            MeshRenderData gpuMesh,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            int light,
            boolean instanced,
            @Nullable float[] customData) {
        LatePass.Body body = null;
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial pass = passes.get(p);
            if (!pass.refracts() || body == null && !LatePass.takesRefraction()) {
                continue;
            }
            if (body == null) {
                body = unsorted(pass, gpuMesh, section, palette, slot, pose, light, instanced, customData);
            }
            LatePass.queueRefraction(body, pass, passes.get(passes.size() - 1).order());
        }
    }

    /** A section to be drawn late once more, in any order of its triangles. */
    private static LatePass.Body unsorted(
            DrawMaterial first,
            MeshRenderData gpuMesh,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            int light,
            boolean instanced,
            @Nullable float[] customData) {
        if (slot != null) {
            DeformScheduler.runQueuedWork();
        }
        return new LatePass.Body(
                first,
                gpuMesh,
                section,
                palette,
                slot,
                pose,
                light,
                MeshDrawCall.defaultOverlay(),
                -1,
                instanced,
                customData);
    }

    private static boolean anyOwnUnderPack(List<DrawMaterial> passes) {
        for (int p = 0; p < passes.size(); p++) {
            if (passes.get(p).ownUnderPack()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Queues those of a section's passes that lie over its first and are ours to draw late, and the glows that are ({@link
     * DrawMaterial#glowsLate}); under a pack they go over what it drew, pulled towards the camera (doc 77 §3.4).
     *
     * <p>The depth the pack wrote is not exact for our programs, so they draw that of its passes too ({@link
     * DrawMaterial#depthFor}): of those under a late pass that draws only where they did, of one that glows, for its glow
     * ({@link DrawMaterial#glowDepth}), and of those that cover it; for a glow aside, where nothing else goes by it
     * ({@link LatePass#queueAside}). What the pack blended before a late pass it lies over
     * is drawn over that once more ({@link DrawMaterial#onDepthUnder}).
     *
     * @param from the first that {@linkplain DrawMaterial#waitsUnderPack waits}, as many as there are for none: from
     *             there on, all the pack does not draw with it is late, its glow too
     * @return the passes that are not late; {@code passes} itself when nothing is
     */
    private static List<DrawMaterial> queueLateOverlays(
            List<DrawMaterial> passes,
            int from,
            MeshRenderData gpuMesh,
            MeshSection section,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            int light,
            int sortedIndices,
            boolean instanced,
            @Nullable float[] customData) {
        List<DrawMaterial> kept = passes;
        DrawMaterial first = null;
        // over what the pack drew only while it draws the level: in an editor's viewport ours drew it
        boolean overPack = LatePass.takesOurs();
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial pass = passes.get(p);
            boolean ours;
            if (p == 0 || p == from) {
                ours = false;
            } else if (p > from) {
                ours = !pass.hidesWaiting() && !pass.drawnOverWaiting();
            } else {
                // over one of ours, what the pack would blend with the passes under that one is drawn with ours too
                ours = LatePass.takes(pass) || overPack && kept != passes && pass.blends() && !pass.litByPack();
            }
            if (ours && kept == passes) {
                kept = new ArrayList<>(passes.subList(0, p));
            } else if (!ours && kept != passes) {
                kept.add(pass);
            }
            if (first == null) {
                first = ours ? pass : lateGlow(pass, p >= from);
            }
        }
        if (first == null) {
            return passes;
        }
        LatePass.Body body = new LatePass.Body(
                first,
                gpuMesh,
                section,
                palette,
                slot,
                pose,
                light,
                MeshDrawCall.defaultOverlay(),
                sortedIndices,
                instanced,
                customData);
        int last = kept.get(kept.size() - 1).order();
        boolean covered = false;
        boolean glowsCovered = false;
        boolean after = false;
        for (int p = 0, k = 0; p < passes.size(); p++) {
            DrawMaterial pass = passes.get(p);
            boolean ours = k == kept.size() || kept.get(k) != pass;
            if (!ours) {
                k++;
            }
            DrawMaterial late = ours ? pass : lateGlow(pass, p >= from);
            if (late == null) {
                continue;
            }
            LatePass.Lift lift = overPack ? LatePass.Lift.over(last, late.order()) : LatePass.Lift.NONE;
            if (overPack && late.glowDepth() != null) {
                for (int over = k; !glowsCovered && over < kept.size(); over++) {
                    DrawMaterial cover = kept.get(over);
                    if (!cover.blends()) {
                        LatePass.Lift above = LatePass.Lift.hiding(last, cover.order());
                        LatePass.queueAside(body, cover.depthFor(late.order()), above);
                    }
                }
                glowsCovered = true;
                LatePass.queueAside(body, late.glowDepth(), lift);
                LatePass.queueAside(body, late, lift);
                after = true;
                continue;
            }
            if (overPack && late.depthTest() == ShaderDescription.DepthTest.EQUAL) {
                for (int under = 0; under < p; under++) {
                    if (passes.get(under).writesDepthUnderPack()) {
                        LatePass.queue(body, passes.get(under).depthFor(late.order()), lift, true);
                        after = true;
                    }
                }
            }
            for (int over = k; overPack && !covered && over < kept.size(); over++) {
                DrawMaterial cover = kept.get(over);
                if (!cover.blends()) {
                    LatePass.Lift above = LatePass.Lift.hiding(last, cover.order());
                    LatePass.queue(body, cover.depthFor(late.order()), above, true);
                    after = true;
                }
            }
            covered = true; // the rest of what they go over too, all of it farther from the camera than their depth
            if (late.glowDepth() != null) {
                LatePass.queue(body, late.glowDepth(), lift, true);
            }
            LatePass.queue(body, late, lift, after || overPack && late.blends());
            after |= overPack || !late.depthWrite();
            for (int over = k;
                    overPack && !late.blends() && late.writesDepthUnderPack() && over < kept.size();
                    over++) {
                DrawMaterial blended = kept.get(over);
                if (blended.blends()) {
                    boolean glowsApart = lateGlow(blended, passes.indexOf(blended) >= from) != null;
                    LatePass.queue(body, blended.onDepthUnder(glowsApart), lift, true);
                }
            }
        }
        return kept;
    }

    /** @param waits whether the pass is the first that waits or one after it */
    @Nullable
    private static DrawMaterial lateGlow(DrawMaterial pass, boolean waits) {
        return waits && !pass.hidesWaiting() || pass.glowsLate() ? pass.lateGlow() : null;
    }

    /** Who is wearing {@code renderer} — the local player standing in for one in a preview — and where it is drawn. */
    private static MaterialDrawContext materialContextOf(MeshRendererBase renderer) {
        return new MaterialDrawContext(VanillaDrawing.hostFor(renderer), renderer.owner(), renderer.isEditorTree());
    }

    /**
     * Whether this draw is a body drawn into a screen: vanilla turns the entity dispatcher's shadows off around a doll's
     * draw ({@code InventoryScreen.renderEntityInInventory}), as {@code FirstPersonBody} also reads it.
     */
    static boolean intoScreen() {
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

    /**
     * Whether a section with these materials draws the same on every renderer and body and in any order, so a static
     * batch may draw it merged with others (doc 86): of the kinds and texture sources the pass cache keeps, with
     * passes that neither blend, read the scene behind them, nor read the object's own space (merged, the object is
     * the tree's root).
     */
    static boolean mergeable(MeshRendererBase renderer, @Nullable Material slot, List<Material> overlays) {
        if (slot == null || !MaterialPassProviders.fixed(slot)) {
            return false;
        }
        for (int i = 0; i < overlays.size(); i++) {
            if (!MaterialPassProviders.fixed(overlays.get(i))) {
                return false;
            }
        }
        List<DrawMaterial> passes = passes(slot, overlays, UnaryOperator.identity(), materialContextOf(renderer), true);
        if (passes.isEmpty()) {
            return false;
        }
        for (int i = 0; i < passes.size(); i++) {
            DrawMaterial pass = passes.get(i);
            if (!pass.fixed()
                    || pass.blends()
                    || pass.samplesScene()
                    || pass.program().readsObjectSpace()) {
                return false;
            }
        }
        return true;
    }

    private static final MaterialData CLOTH_PREVIEW_FALLBACK = MaterialData.defaultMaterial("cloth_preview");
    private static final List<List<MaterialPass>> COLLECTED = new ArrayList<>();
    private static final List<List<DrawMaterial>> PASSES = new ArrayList<>();
    private static int passesDepth;
}
