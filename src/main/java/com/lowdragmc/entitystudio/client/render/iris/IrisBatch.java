package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.shadergraph.ESShaderCompiler;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
import com.lowdragmc.entitystudio.client.render.GlCaps;
import com.lowdragmc.entitystudio.client.render.RenderPaths;
import com.lowdragmc.entitystudio.client.render.ScratchCapacity;
import com.lowdragmc.entitystudio.client.render.StorageBindings;
import com.lowdragmc.entitystudio.client.render.Winding;
import com.lowdragmc.entitystudio.client.render.deform.ComputeProgram;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.lowdraglib2.client.shader.management.ShaderSSBO;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Our subjects under a shader pack, drawn as vanilla's entities are: many to a draw (doc 37 §8).
 *
 * <p>A pack's entity program has no {@code gl_InstanceID} and reads one ModelViewMat, so instancing is closed to it and
 * {@link IrisDrawCall} draws subject by subject: the pack's program applied, its framebuffer and samplers bound, and all
 * of it put back, for every subject in every pass — measured at 7 µs a draw, against vanilla's handful of draws for a
 * crowd. Vanilla's crowd is one draw because its renderers write every vertex where it stands, camera-relative, on the
 * CPU; this does the same on the GPU ({@code es_iris_pose.comp}), into {@link IrisPosedPool}, after the skinning that
 * runs there under a pack anyway. Then every subject in one material, of whichever mesh, is one
 * {@code glMultiDrawElementsBaseVertex}, with the level's ModelViewMat, as vanilla's entities are drawn: every pooled
 * mesh's indices are in one buffer. The subjects drawn as authored are posed in one dispatch for the same reason.
 *
 * <p>A pack's program with a shader graph in it (doc 85) is batched the same way: the graph's code asks for the object's
 * own transform and custom primitive data, which it finds by the row its draw carries ({@link IrisSubjectRows}).
 *
 * <p>Queued while the pack draws the level ({@link IrisCompat#drawsLevel}) and drawn when its entities go out: for the
 * level at {@code AFTER_ENTITIES} ({@link #flushLevel}), queued only from the start of the frame until then, so nothing
 * drawn later (a mob in a spawner, the hands) waits for a submission that already happened; for the shadow pass, which
 * has no event, when its buffer source submits {@link #SHADOW_HOOK}, a type that draws nothing. Each pass poses its
 * own: the shadow pass hands an entity renderer a pose with its own view in it ({@code ShadowRenderer.MODELVIEW}), which
 * is taken out to pose and put back to draw.
 *
 * <p>What is lit and blends, in a pack whose entity program would have it cover what is behind it, is drawn once the pack
 * starts on what is see-through ({@link #flushWaiting}), in front of the opaque world the pack has lit by then and behind
 * its water. What {@link IrisDrawCall} draws on its own waits with the batch and is drawn in one order with it.
 *
 * <p>A batch goes out in vanilla's order: everything opaque, then everything that blends, then what is laid over either
 * (a glint). Better than the subject-by-subject order it replaces, where a blended part was drawn before the opaque
 * parts of the subjects after it. Those that blend go farthest first, but for what one draw holds of others between.
 *
 * <p>Left to {@link IrisDrawCall}, one by one: depth-sorted indices (the whole subject, as its sort covers every
 * section), morphs, a mesh with no triangles, a subject the deformation pool or this batch's own pool had no room for,
 * a graph's surface where the driver draws no instances from an indirect table or past the rows a buffer texture holds,
 * and anything drawn outside those two windows (the first-person layer, a body drawn after {@code AFTER_ENTITIES}, an
 * editor's viewport).
 */
public final class IrisBatch {

    private static final IrisPosedPool POOL = new IrisPosedPool();

    /** What a pack reads as "which entity is this" — ours say "not one of vanilla's", as {@link IrisMeshData}'s do. */
    private static final int ENTITY_ID_NONE = 0;

    /** The most sections of a skinned mesh drawn as authored the posing dispatch takes; more and the mesh is not batched. */
    private static final int MAX_RIGID_RANGES = 8;

    private static final String[] RIGID_STARTS = new String[MAX_RIGID_RANGES];
    private static final String[] RIGID_COUNTS = new String[MAX_RIGID_RANGES];

    static {
        for (int r = 0; r < MAX_RIGID_RANGES; r++) {
            RIGID_STARTS[r] = "RigidStarts[" + r + "]";
            RIGID_COUNTS[r] = "RigidCounts[" + r + "]";
        }
    }

    /** The posing kernel's storage buffers take points 0..7 (es_iris_pose.comp). */
    private static final int STORAGE_BINDINGS = 8;

    /** GL's guaranteed minimum for GL_MAX_COMPUTE_WORK_GROUP_COUNT[0]. */
    private static final int MAX_GROUPS = 65535;

    /**
     * Those drawn as authored first; then by mesh, which is all a skinned mesh's dispatch needs of the order; then those
     * with nothing left to pose.
     */
    private static final Comparator<Subject> POSING_ORDER = (x, y) -> {
        if (x.posed != y.posed) {
            return x.posed ? 1 : -1;
        }
        boolean xAuthored = x.deformedBase < 0;
        boolean yAuthored = y.deformedBase < 0;
        if (xAuthored != yAuthored) {
            return xAuthored ? -1 : 1;
        }
        return xAuthored ? 0 : Integer.compare(System.identityHashCode(x.mesh), System.identityHashCode(y.mesh));
    };

    private static final RenderType SHADOW_HOOK =
            ESRenderTypes.submitHook("es_iris_batch_shadow", IrisBatch::flushShadow);

    @Nullable
    private static ComputeProgram poseProgram;

    private static boolean poseAttempted;

    /** From the start of the frame until the level's batch goes out at {@code AFTER_ENTITIES}. */
    private static boolean levelOpen;

    /** What a renderer is kept under for what it draws with a sprite's UVs, whose vertices are a second copy of its own. */
    private record WithSprite(Object owner, SpriteRect sprite) {}

    /** One renderer, in one pass, with its own UVs or a sprite's. */
    private static final class Subject {
        /** The renderer, or that and the {@linkplain WithSprite sprite}. */
        final Object owner;

        final MeshRenderData mesh;
        final IrisPosedPool.Slot slot;
        /** Where its skinned vertices are in the deformation pool; -1 for a subject drawn as authored. */
        final int deformedBase;

        final Matrix4f placed = new Matrix4f();
        final Matrix3f normal = new Matrix3f();
        final int light;
        final int overlay;
        /**
         * What the pack was told this entity is while its renderer ran ({@link IrisCompat#currentEntityId}), put back
         * for its draw: by then another entity's, or a shadow's, is captured, and packs choose materials by it.
         */
        final int entityId;
        /** The pose as the pass gave it, to tell a second draw of the same renderer apart. */
        final Matrix4f given = new Matrix4f();
        /** Its custom primitive data as it was queued, once one of its passes reads any. */
        @Nullable
        float[] customData;
        /** Its row in {@link #ROWS}, once the pass is posed. */
        int row;
        /** Whether its stretch holds it as this pass draws it already, from another pass of this frame. */
        boolean posed;

        Subject(
                Object owner,
                MeshRenderData mesh,
                IrisPosedPool.Slot slot,
                int deformedBase,
                int light,
                int overlay,
                int entityId) {
            this.owner = owner;
            this.mesh = mesh;
            this.slot = slot;
            this.deformedBase = deformedBase;
            this.light = light;
            this.overlay = overlay;
            this.entityId = entityId;
        }

        boolean posedAs(Subject other) {
            return slot == other.slot
                    && deformedBase == other.deformedBase
                    && light == other.light
                    && overlay == other.overlay
                    && given.equals(other.given);
        }
    }

    /**
     * What may share a draw: one program, one material as it batches, one tint, item and entity, which winding is the
     * front ({@link Winding}), and how it lies over passes drawn before (by its {@link PackStage}, and whether their
     * depth was drawn for it). Any mesh and section, as every pooled mesh's indices are in one buffer ({@link
     * IrisPosedPool#indexBuffer}).
     */
    private record GroupKey(
            ShaderInstance shader,
            PackStage stage,
            Object material,
            float r,
            float g,
            float b,
            float a,
            @Nullable ResourceLocation item,
            int entityId,
            int order,
            boolean exact,
            boolean mirrored) {}

    private record Entry(Subject subject, MeshSection section, PackPass pass) {

        DrawMaterial material() {
            return pass.material();
        }

        /** How far its subject stands from the eye, squared: the level pass's poses are camera-relative. */
        float fromEye() {
            Matrix4f placed = subject.placed;
            return placed.m30() * placed.m30() + placed.m31() * placed.m31() + placed.m32() * placed.m32();
        }
    }

    /** The subjects of a group that blends, as its multi-draw draws them (doc 77 §8.15.2). */
    private static final Comparator<Entry> FARTHEST_FIRST = (x, y) -> Float.compare(y.fromEye(), x.fromEye());

    private static final Comparator<Map.Entry<GroupKey, List<Entry>>> BY_ORDER =
            Comparator.comparingInt(group -> group.getKey().order());

    /**
     * Within an order, what does not blend first, then what blends by its farthest subject, as the batcher without a
     * pack orders it; a group is one multi-draw and is not split around the others.
     */
    private static final Comparator<Map.Entry<GroupKey, List<Entry>>> BY_ORDER_FARTHEST_FIRST =
            BY_ORDER.thenComparingDouble(group -> {
                Entry farthest = group.getValue().get(0);
                return farthest.material().blends() ? -farthest.fromEye() : Double.NEGATIVE_INFINITY;
            });

    /** One pass's queue: the level's, what waits in it for the pack to have lit the rest, or the shadow map's. */
    private static final class Pass {
        final boolean shadow;
        final Map<Object, Subject> subjects = new HashMap<>();
        final List<Subject> order = new ArrayList<>();
        final Map<GroupKey, List<Entry>> groups = new LinkedHashMap<>();
        /** The pass's view, which its poses carry (identity for the level), and its inverse. */
        final Matrix4f view = new Matrix4f();

        final Matrix4f viewInverse = new Matrix4f();
        /** ModelViewMat and ProjMat as the pass drew entities: what a batch is drawn with, the view put back. */
        final Matrix4f modelView = new Matrix4f();

        final Matrix4f projection = new Matrix4f();
        /** The most texels of custom primitive data any of its passes reads. */
        int customTexels;
        /** Whether a graph's surface is among them, which reads its subject's row and so bounds how many there may be. */
        boolean readsRows;

        boolean begun;
        boolean hooked;

        Pass(boolean shadow) {
            this.shadow = shadow;
        }

        boolean isEmpty() {
            return groups.isEmpty();
        }

        void clear() {
            subjects.clear();
            order.clear();
            groups.clear();
            customTexels = 0;
            readsRows = false;
            begun = false;
            hooked = false;
        }
    }

    private static final Pass LEVEL = new Pass(false);
    private static final Pass WAITING = new Pass(false);
    private static final Pass SHADOW = new Pass(true);

    /** Sections of each skinned mesh drawn as authored, as (first vertex, count) pairs; null for too many. */
    private static final Map<MeshRenderData, int[]> RIGID_RANGES = new WeakHashMap<>();

    /** The posed layout's vertex array per program, rebuilt when the pool's buffers or Iris's programs change. */
    private static final Map<Integer, Integer> ARRAYS = new HashMap<>();

    private static int arraysPoolGeneration = -1;
    private static int arraysPipelineGeneration = -1;

    /** Subjects a pass's tables hold room for, on the GPU and here; let go once no pass needs them. */
    private static final ScratchCapacity SUBJECT_ROOM = new ScratchCapacity(1024);

    /** Chunks of 64 vertices the posing dispatch's table holds room for. */
    private static final ScratchCapacity CHUNK_ROOM = new ScratchCapacity(4096);

    private static final ScratchCapacity ENTRY_ROOM = new ScratchCapacity(256);

    private static final IrisSubjectRows ROWS = new IrisSubjectRows();

    @Nullable
    private static ShaderSSBO subjectsBuffer;

    @Nullable
    private static ShaderSSBO chunksBuffer;

    private static int subjectsCapacity;
    private static int chunksCapacity;

    private static int[] subjectTable = new int[0];
    private static int[] chunkTable = new int[0];

    @Nullable
    private static IntBuffer counts;

    @Nullable
    private static PointerBuffer offsets;

    @Nullable
    private static IntBuffer baseVertices;

    private static final Matrix4f MODEL_VIEW = new Matrix4f();

    private static boolean warnedUnsubmitted;

    private IrisBatch() {}

    private static boolean canPose() {
        if (!poseAttempted) {
            poseAttempted = true;
            poseProgram = ComputeProgram.load(
                    ResourceLocation.fromNamespaceAndPath(EntityStudio.MODID, "shaders/es_iris_pose.comp"));
        }
        return poseProgram != null;
    }

    /**
     * Takes one section of one subject to be drawn with the rest of the pass's, if it can be.
     *
     * @param owner        the renderer: what the subject's stretch of the pool is kept for across frames
     * @param deformSlot   the subject's skinned vertices, or null for one drawn as authored
     * @param passes       those of the section's material passes drawn at that {@code stage}, base first
     * @param customData   the renderer's custom primitive data, or null for none; copied when a pass reads it
     * @param stage        when they are drawn
     * @param bufferSource the pass's buffer source, which a shadow pass's submission is heard through
     * @return false when it cannot, and the caller draws it the other way
     */
    public static boolean queue(
            Object owner,
            Mesh mesh,
            MeshRenderData data,
            MeshSection section,
            @Nullable DeformPool.Slot deformSlot,
            boolean skinnedMesh,
            PoseStack.Pose pose,
            List<DrawMaterial> passes,
            int packedLight,
            int packedOverlay,
            @Nullable float[] customData,
            PackStage stage,
            MultiBufferSource bufferSource) {
        if (passes.isEmpty() || !IrisCompat.drawsLevel() || !canPose()) {
            return false;
        }
        boolean shadow = IrisCompat.isShadowPass();
        boolean waits = stage.waits();
        if (!shadow && !waits && !levelOpen) {
            return false;
        }
        // all of them or none: one drawn on its own now would be under one the batch draws later
        PackPass[] drawn = new PackPass[passes.size()];
        boolean readsRows = false;
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial material = passes.get(p);
            if (shadow && !material.castsShadow()) {
                continue;
            }
            drawn[p] = PackPass.of(passes, p, shadow, stage);
            if (drawn[p] == null || drawn[p].variant() != null && !GlCaps.indirectInstances()) {
                return false;
            }
            readsRows |= drawn[p].variant() != null;
        }
        if (skinnedMesh && deformSlot == null) {
            return false;
        }
        int[] rigid = skinnedMesh ? rigidRanges(data) : null;
        if (skinnedMesh && rigid == null) {
            return false;
        }
        Pass pass = shadow ? SHADOW : waits ? WAITING : LEVEL;
        begin(pass);
        Subject[] subjects = new Subject[drawn.length];
        List<Subject> made = null;
        for (int p = 0; p < drawn.length; p++) {
            if (drawn[p] == null) {
                continue;
            }
            SpriteRect sprite = drawn[p].sprite();
            Object key = sprite == null ? owner : new WithSprite(owner, sprite);
            Subject subject = pass.subjects.get(key);
            if (subject == null && made != null) {
                for (Subject each : made) {
                    if (each.owner.equals(key)) {
                        subject = each;
                    }
                }
            }
            if (subject == null) {
                Subject other = shadow ? null : (waits ? LEVEL : WAITING).subjects.get(key);
                if (other != null && (other.mesh != data || !other.given.equals(pose.pose()))) {
                    return false; // as below, the other half of the level's draws holding its stretch
                }
                // the meshes' vertex arrays for a reloaded pack's deleted programs go now, not at the next lookup,
                // which only a new subject makes
                IrisMeshCache.noticePipeline();
                IrisPosedPool.Slot slot = POOL.acquire(key, data, mesh, sprite);
                if (slot == null) {
                    return false;
                }
                subject = new Subject(
                        key,
                        data,
                        slot,
                        deformSlot != null ? deformSlot.offset() : -1,
                        packedLight,
                        packedOverlay,
                        IrisCompat.currentEntityId());
                subject.given.set(pose.pose());
                if (made == null) {
                    made = new ArrayList<>(1);
                }
                made.add(subject);
            } else if (!subject.given.equals(pose.pose()) || subject.mesh != data) {
                return false; // the same renderer drawn twice in one pass, somewhere else: one stretch cannot hold both
            }
            subjects[p] = subject;
        }
        if ((readsRows || pass.readsRows)
                && pass.order.size() + (made == null ? 0 : made.size()) > IrisSubjectRows.maxSubjects()) {
            return false;
        }
        if (made != null) {
            for (Subject subject : made) {
                // the pose as it stands in the level, camera-relative: the pass's own view taken out
                pass.viewInverse.mul(pose.pose(), subject.placed);
                // the inverse transpose but for its length, which the kernel does not keep; a flattened object has this
                // one
                subject.placed.cofactor3x3(subject.normal);
                if (subject.placed.determinant3x3() < 0f) {
                    subject.normal.scale(-1f);
                }
                pass.subjects.put(subject.owner, subject);
                pass.order.add(subject);
            }
        }
        pass.readsRows |= readsRows;
        boolean mirrored = Winding.mirrored(pose.pose());
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial material = passes.get(p);
            if (drawn[p] == null) {
                continue;
            }
            Subject subject = subjects[p];
            if (drawn[p].variant() != null && material.customDataTexels() > 0) {
                pass.customTexels = Math.max(pass.customTexels, material.customDataTexels());
                if (subject.customData == null && customData != null) {
                    subject.customData = customData.clone();
                }
            }
            GroupKey key = new GroupKey(
                    drawn[p].shader(),
                    stage,
                    material.batchKey(),
                    material.r(),
                    material.g(),
                    material.b(),
                    material.a(),
                    material.packItem(),
                    subject.entityId,
                    drawn[p].order(),
                    drawn[p].exact(),
                    mirrored);
            pass.groups.computeIfAbsent(key, k -> new ArrayList<>()).add(new Entry(subject, section, drawn[p]));
        }
        IrisDrawCall.countBatchedEntry(shadow);
        if (shadow && !pass.hooked) {
            pass.hooked = true;
            // one triangle that draws nothing: its submission is when the shadow pass's batch goes out
            VertexConsumer hook = bufferSource.getBuffer(SHADOW_HOOK);
            for (int i = 0; i < 3; i++) {
                hook.addVertex(0f, 0f, 0f).setColor(0, 0, 0, 0);
            }
        }
        return true;
    }

    private static void begin(Pass pass) {
        if (pass.begun) {
            return;
        }
        pass.begun = true;
        IrisCompat.poseView(pass.view);
        pass.view.invert(pass.viewInverse);
        pass.modelView.set(RenderSystem.getModelViewMatrix()).mul(pass.view);
        pass.projection.set(RenderSystem.getProjectionMatrix());
    }

    /**
     * The sections of a skinned mesh that are drawn as authored, which the posing reads from the bind pose instead of
     * the skinning's output (the skinning pins their vertices to the root bone).
     */
    @Nullable
    private static int[] rigidRanges(MeshRenderData data) {
        return RIGID_RANGES.computeIfAbsent(data, mesh -> {
            List<int[]> ranges = new ArrayList<>();
            for (int s = 0; s < mesh.streams().submeshCount(); s++) {
                MeshSection section = mesh.streams().section(s);
                if (!section.skinned()) {
                    ranges.add(new int[] {section.baseVertex(), section.vertexCount()});
                }
            }
            if (ranges.size() > MAX_RIGID_RANGES) {
                return null;
            }
            int[] flat = new int[ranges.size() * 2];
            for (int i = 0; i < ranges.size(); i++) {
                flat[i * 2] = ranges.get(i)[0];
                flat[i * 2 + 1] = ranges.get(i)[1];
            }
            return flat;
        });
    }

    /** The level's batch, from {@code AFTER_ENTITIES}, after the frame's skinning has run. */
    public static void flushLevel() {
        levelOpen = false;
        flushQueued();
    }

    /** What the level's batch holds so far, with more to come: what is drawn next is told apart from it by its depth. */
    public static void flushQueued() {
        flush(LEVEL);
    }

    /**
     * What waited for the pack to start on what is see-through, from {@code PackTranslucentsEvent}: the batch, and among
     * it what {@link IrisDrawCall} kept.
     */
    public static void flushWaiting() {
        if (WAITING.isEmpty() && !IrisDrawCall.anyWaiting()) {
            return;
        }
        IrisDrawCall.sortWaiting();
        try {
            flush(WAITING);
        } finally {
            IrisDrawCall.clearWaiting();
            // as Iris leaves it for the terrain it draws next
            RenderSystem.enableBlend();
        }
    }

    /** Opens the level's window for the frame. From {@code RenderFrameEvent.Pre}, before anything is drawn. */
    public static void beginFrame() {
        levelOpen = true;
        dropUnsubmitted(WAITING, "see-through");
        IrisDrawCall.clearWaiting();
    }

    private static void flushShadow() {
        flush(SHADOW);
    }

    private static void flush(Pass pass) {
        if (pass.isEmpty() && (pass != WAITING || !IrisDrawCall.anyWaiting())) {
            pass.clear();
            return;
        }
        RenderSystem.assertOnRenderThread();
        ShaderInstance previous = RenderSystem.getShader();
        int previousEntity = IrisCompat.currentEntityId();
        StudioProfiler.beginSubmit();
        try {
            // everything the pass asked to have skinned, in one dispatch per mesh and one barrier
            DeformScheduler.runQueuedWork();
            if (!pass.isEmpty()) {
                pose(pass);
                ComputeProgram.barrierBeforeDrawing();
            }
            draw(pass);
            if (pass == LEVEL) {
                for (Subject waiting : WAITING.order) {
                    Subject posed = LEVEL.subjects.get(waiting.owner);
                    waiting.posed |= posed != null && posed.posedAs(waiting);
                }
            }
        } finally {
            pass.clear();
            RenderSystem.setShader(() -> previous);
            IrisCompat.setCurrentEntityId(previousEntity);
            StudioProfiler.endSubmit();
        }
    }

    // ------------------------------------------------------------------ posing

    private static void pose(Pass pass) {
        ComputeProgram compute = poseProgram;
        if (compute == null) {
            return;
        }
        // those drawn as authored first, every mesh of them in one dispatch; then the skinned, a dispatch per mesh,
        // because a skinned mesh's rigid ranges are that mesh's uniforms
        List<Subject> subjects = new ArrayList<>(pass.order);
        subjects.sort(POSING_ORDER);
        int n = subjects.size();
        if (SUBJECT_ROOM.request(n) || subjectTable.length < n * 8) {
            subjectTable = new int[SUBJECT_ROOM.capacity() * 8];
        }
        ROWS.begin(n, pass.customTexels);
        int authored = 0;
        int unposed = 0;
        int chunks = 0;
        for (int i = 0; i < n; i++) {
            Subject subject = subjects.get(i);
            int vertices = subject.slot.vertices();
            if (!subject.posed) {
                unposed++;
            }
            subjectTable[i * 8] = subject.deformedBase;
            subjectTable[i * 8 + 1] = subject.slot.offset();
            subjectTable[i * 8 + 2] = subject.overlay;
            subjectTable[i * 8 + 3] = subject.light;
            subjectTable[i * 8 + 4] = subject.slot.sourceBase();
            subjectTable[i * 8 + 5] = vertices;
            subject.row = i;
            ROWS.put(i, subject.placed, subject.normal, subject.customData);
            if (subject.deformedBase < 0 && !subject.posed) {
                authored++;
                int groups = (vertices + ComputeProgram.GROUP_SIZE - 1) / ComputeProgram.GROUP_SIZE;
                if (CHUNK_ROOM.request(chunks + groups) || chunkTable.length < (chunks + groups) * 2) {
                    chunkTable = Arrays.copyOf(chunkTable, CHUNK_ROOM.capacity() * 2);
                }
                for (int g = 0; g < groups; g++, chunks++) {
                    chunkTable[chunks * 2] = i;
                    chunkTable[chunks * 2 + 1] = g * ComputeProgram.GROUP_SIZE;
                }
            }
        }
        if (subjectsBuffer == null || subjectsCapacity != SUBJECT_ROOM.capacity() * 8 * Integer.BYTES) {
            subjectsCapacity = SUBJECT_ROOM.capacity() * 8 * Integer.BYTES;
            subjectsBuffer = replace(subjectsBuffer, subjectsCapacity);
        }
        if (chunks > 0 && (chunksBuffer == null || chunksCapacity != CHUNK_ROOM.capacity() * 2 * Integer.BYTES)) {
            chunksCapacity = CHUNK_ROOM.capacity() * 2 * Integer.BYTES;
            chunksBuffer = replace(chunksBuffer, chunksCapacity);
        }
        // orphaned first: the other pass's dispatch may still be reading them, and writing over that waits for it
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, subjectsBuffer.id);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, subjectsCapacity, GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, Arrays.copyOf(subjectTable, n * 8));
        if (chunks > 0) {
            GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, chunksBuffer.id);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, chunksCapacity, GL15.GL_STREAM_DRAW);
            GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, Arrays.copyOf(chunkTable, chunks * 2));
        }
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);
        ROWS.upload();

        compute.use();
        int pool = DeformScheduler.poolBufferId();
        // the pack keeps its own buffers on these for the whole frame (StorageBindings)
        int[] bindings = StorageBindings.save(STORAGE_BINDINGS);
        // the level's light for a subject lit where its vertices are (doc 82), its units handed back after
        LevelLightVolume.bindCompute(compute);
        try {
            bind(0, POOL.sourceBuffer());
            // never read for a subject drawn as authored, but a binding with no buffer is not left for a driver to
            // judge
            bind(1, pool != 0 ? pool : POOL.sourceBuffer());
            bind(2, POOL.extraBuffer());
            bind(3, POOL.posedBuffer());
            bind(4, POOL.frameBuffer());
            bind(5, subjectsBuffer.id);
            bind(6, ROWS.buffer());
            // likewise unread when nothing is drawn as authored, when there may be no chunk table
            bind(7, chunksBuffer != null ? chunksBuffer.id : subjectsBuffer.id);
            compute.setInt("PoseStride", ROWS.stride());
            compute.setInt("Chunked", 1);
            compute.setInt("RigidRangeCount", 0);
            for (int start = 0; start < chunks; start += MAX_GROUPS) {
                compute.setInt("ChunkBase", start);
                GL43.glDispatchCompute(Math.min(MAX_GROUPS, chunks - start), 1, 1);
            }
            compute.setInt("Chunked", 0);
            for (int start = authored; start < unposed; ) {
                MeshRenderData mesh = subjects.get(start).mesh;
                int end = start + 1;
                while (end < unposed && subjects.get(end).mesh == mesh) {
                    end++;
                }
                compute.setInt("SubjectBase", start);
                int[] rigid = RIGID_RANGES.get(mesh);
                int ranges = rigid == null ? 0 : rigid.length / 2;
                compute.setInt("RigidRangeCount", ranges);
                for (int r = 0; r < ranges; r++) {
                    compute.setInt(RIGID_STARTS[r], rigid[r * 2]);
                    compute.setInt(RIGID_COUNTS[r], rigid[r * 2 + 1]);
                }
                compute.dispatch(mesh.streams().vertexCount(), end - start);
                start = end;
            }
        } finally {
            LevelLightVolume.unbindCompute();
            StorageBindings.restore(bindings);
            compute.release();
        }
    }

    private static ShaderSSBO replace(@Nullable ShaderSSBO buffer, int bytes) {
        if (buffer != null) {
            buffer.close();
        }
        ShaderSSBO grown = new ShaderSSBO();
        grown.createBufferData(bytes, GL15.GL_STREAM_DRAW);
        return grown;
    }

    private static void bind(int index, int buffer) {
        GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, index, buffer);
    }

    // ------------------------------------------------------------------ drawing

    private static void draw(Pass pass) {
        List<Map.Entry<GroupKey, List<Entry>>> groups = new ArrayList<>(pass.groups.entrySet());
        if (!pass.shadow) {
            for (Map.Entry<GroupKey, List<Entry>> group : groups) {
                if (group.getValue().get(0).material().blends()) {
                    group.getValue().sort(FARTHEST_FIRST);
                }
            }
        }
        // base passes before what goes over them (a glint tests against the depth its base wrote)
        groups.sort(pass.shadow ? BY_ORDER : BY_ORDER_FARTHEST_FIRST);
        addRowDraws(groups);
        int rowDraws = 0;
        for (Map.Entry<GroupKey, List<Entry>> group : groups) {
            List<Entry> entries = group.getValue();
            PackPass drawn = entries.get(0).pass();
            if (pass == WAITING) {
                IrisDrawCall.drawWaiting(group.getKey().order(), entries.get(0).fromEye());
            }
            // read by the program as it is applied: the entity these were drawn for, not whatever was drawn last
            IrisCompat.setCurrentEntityId(group.getKey().entityId());
            try {
                drawn.begin(MODEL_VIEW.set(pass.modelView), pass.projection);
                drawGroup(drawn, entries, rowDraws, group.getKey().mirrored());
            } finally {
                GlStateManager._glBindVertexArray(0);
                // vanilla's immediate draws skip binding the array they bound last, which is no longer bound: the
                // shadow pass's own buffers go out right after this (MeshRenderData.unbind)
                BufferUploader.invalidate();
                drawn.end();
            }
            if (drawn.variant() != null) {
                rowDraws += entries.size();
            }
        }
        if (pass == WAITING) {
            IrisDrawCall.drawWaiting(Integer.MAX_VALUE, 0f);
        }
    }

    /** Draws a group with its pass begun; {@code rowDraws} is where its draws start among those that say their row. */
    private static void drawGroup(PackPass drawn, List<Entry> entries, int rowDraws, boolean mirrored) {
        DrawMaterial material = drawn.material();
        GraphSurfaceUniforms surface = drawn.surface();
        if (surface != null) {
            surface.batched(ROWS.stride());
            drawn.variant().bindBufferTexture(ESShaderCompiler.PACK_SUBJECT_DATA, ROWS.texture());
        }
        IrisMeshData.Locations locations = bindArray(drawn.shader().getId());
        if (locations.position < 0) {
            return;
        }
        GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, POOL.indexBuffer());
        IrisMeshData.constant(locations.entityId, ENTITY_ID_NONE, 0, IrisCompat.itemId(material.packItem()));
        boolean overrideLight = drawn.fullBright() && !drawn.shadow() && locations.uv2 >= 0;
        if (overrideLight) {
            GL20.glDisableVertexAttribArray(locations.uv2);
            IrisMeshData.constant(locations.uv2, 240, 240, 0);
        }
        Winding.begin(mirrored);
        PackBackFaces split = PackBackFaces.back(material, drawn.shader(), surface, drawn.shadow(), false, mirrored);
        // what blends writes depth as well: a back face of a near one would hide the front of one behind it
        int together = split != null && material.blends() ? 1 : entries.size();
        for (int from = 0; from < entries.size(); from += together) {
            if (from > 0) {
                split.next();
            }
            for (int side = split == null ? 1 : 0; side < 2; side++) {
                if (split != null && side == 1) {
                    split.front();
                }
                if (locations.subject >= 0) {
                    ROWS.multiDraw(rowDraws + from, together);
                } else {
                    multiDraw(entries.subList(from, from + together));
                }
                RenderPaths.countDrawCall();
            }
        }
        Winding.end(mirrored);
        if (overrideLight) {
            GL20.glEnableVertexAttribArray(locations.uv2);
        }
        IrisDrawCall.countBatchedDraws(drawn, entries.size());
    }

    /** Uploads the draws of every group a graph's surface is drawn in, in order: they say which row is whose. */
    private static void addRowDraws(List<Map.Entry<GroupKey, List<Entry>>> groups) {
        int draws = 0;
        for (Map.Entry<GroupKey, List<Entry>> group : groups) {
            if (group.getValue().get(0).pass().variant() != null) {
                draws += group.getValue().size();
            }
        }
        if (draws == 0) {
            return;
        }
        ROWS.beginDraws(draws);
        for (Map.Entry<GroupKey, List<Entry>> group : groups) {
            if (group.getValue().get(0).pass().variant() == null) {
                continue;
            }
            for (Entry entry : group.getValue()) {
                MeshSection section = entry.section();
                IrisPosedPool.Slot slot = entry.subject().slot;
                ROWS.addDraw(
                        section.indexCount(),
                        slot.indexByteBase() + section.indexByteOffset(),
                        slot.offset() + section.baseVertex(),
                        entry.subject().row);
            }
        }
        ROWS.uploadDraws();
    }

    private static void multiDraw(List<Entry> entries) {
        int n = entries.size();
        if (ENTRY_ROOM.request(n) || counts == null) {
            freeDrawArguments();
            int capacity = ENTRY_ROOM.capacity();
            counts = MemoryUtil.memAllocInt(capacity);
            offsets = MemoryUtil.memAllocPointer(capacity);
            baseVertices = MemoryUtil.memAllocInt(capacity);
        }
        counts.clear();
        offsets.clear();
        baseVertices.clear();
        for (Entry entry : entries) {
            MeshSection section = entry.section();
            IrisPosedPool.Slot slot = entry.subject().slot;
            counts.put(section.indexCount());
            offsets.put(slot.indexByteBase() + section.indexByteOffset());
            baseVertices.put(slot.offset() + section.baseVertex());
        }
        counts.flip();
        offsets.flip();
        baseVertices.flip();
        GL32.glMultiDrawElementsBaseVertex(GL15.GL_TRIANGLES, counts, GL15.GL_UNSIGNED_INT, offsets, baseVertices);
    }

    private static void freeDrawArguments() {
        if (counts != null) {
            MemoryUtil.memFree(counts);
            MemoryUtil.memFree(offsets);
            MemoryUtil.memFree(baseVertices);
            counts = null;
            offsets = null;
            baseVertices = null;
        }
    }

    private static void freeSubjectTables() {
        if (subjectsBuffer != null) {
            subjectsBuffer.close();
            subjectsBuffer = null;
        }
        subjectsCapacity = 0;
        subjectTable = new int[0];
    }

    private static void freeChunkTable() {
        if (chunksBuffer != null) {
            chunksBuffer.close();
            chunksBuffer = null;
        }
        chunksCapacity = 0;
        chunkTable = new int[0];
    }

    private static void freeArrays() {
        ARRAYS.values().forEach(GlStateManager::_glDeleteVertexArrays);
        ARRAYS.clear();
        LOCATIONS.clear();
    }

    /**
     * The posed layout described for {@code program}: every attribute from the pool's buffers, from their start, so a
     * subject is its base vertex.
     */
    private static IrisMeshData.Locations bindArray(int program) {
        int pipeline = IrisCompat.pipelineGeneration();
        if (arraysPoolGeneration != POOL.generation() || arraysPipelineGeneration != pipeline) {
            freeArrays();
            arraysPoolGeneration = POOL.generation();
            arraysPipelineGeneration = pipeline;
        }
        Integer array = ARRAYS.get(program);
        IrisMeshData.Locations locations = LOCATIONS.get(program);
        if (array == null) {
            locations = new IrisMeshData.Locations(program);
            array = describe(locations);
            ARRAYS.put(program, array);
            LOCATIONS.put(program, locations);
        }
        GlStateManager._glBindVertexArray(array);
        return locations;
    }

    private static final Map<Integer, IrisMeshData.Locations> LOCATIONS = new HashMap<>();

    private static int describe(IrisMeshData.Locations locations) {
        int array = GlStateManager._glGenVertexArrays();
        GlStateManager._glBindVertexArray(array);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, POOL.posedBuffer());
        IrisMeshData.pointer(locations.position, VertexFormatElement.POSITION, 0, IrisPosedPool.POSED_STRIDE);
        IrisMeshData.pointer(locations.normal, VertexFormatElement.NORMAL, 12, IrisPosedPool.POSED_STRIDE);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, POOL.frameBuffer());
        IrisMeshData.pointer(
                locations.uv1, VertexFormatElement.UV1, IrisPosedPool.FRAME_OVERLAY_OFFSET, IrisPosedPool.FRAME_STRIDE);
        IrisMeshData.pointer(
                locations.uv2, VertexFormatElement.UV2, IrisPosedPool.FRAME_LIGHT_OFFSET, IrisPosedPool.FRAME_STRIDE);
        if (locations.tangent >= 0) {
            GlStateManager._enableVertexAttribArray(locations.tangent);
            GL20.glVertexAttribPointer(
                    locations.tangent,
                    4,
                    GL20.GL_BYTE,
                    false,
                    IrisPosedPool.FRAME_STRIDE,
                    IrisPosedPool.FRAME_TANGENT_OFFSET);
        }
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, POOL.staticBuffer());
        IrisMeshData.pointer(locations.uv0, VertexFormatElement.UV0, 0, IrisPosedPool.STATIC_STRIDE);
        IrisMeshData.pointer(locations.color, VertexFormatElement.COLOR, 8, IrisPosedPool.STATIC_STRIDE);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, POOL.extraBuffer());
        if (locations.midTex >= 0) {
            GlStateManager._enableVertexAttribArray(locations.midTex);
            GL20.glVertexAttribPointer(
                    locations.midTex,
                    2,
                    GL20.GL_FLOAT,
                    false,
                    IrisPosedPool.EXTRA_STRIDE,
                    IrisExtraStream.MID_TEX_OFFSET);
        }
        if (locations.subject >= 0) {
            ROWS.rowAttribute(locations.subject);
        }
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
        return array;
    }

    // ------------------------------------------------------------------ upkeep

    /**
     * Ends the frame at {@code AFTER_ENTITIES}: a batch never submitted is dropped (and said so), stretches nobody asked
     * for are let go, and what is held for the passes shrinks to what they have needed lately, all of it once nothing is
     * batched. What waits is still to be drawn, and keeps its stretches, asked for in this frame.
     */
    public static void endFrame() {
        dropUnsubmitted(LEVEL, "level");
        dropUnsubmitted(SHADOW, "shadow pass");
        POOL.endFrame();
        ROWS.endFrame();
        if (SUBJECT_ROOM.endFrame()) {
            freeSubjectTables();
        }
        if (CHUNK_ROOM.endFrame()) {
            freeChunkTable();
        }
        if (ENTRY_ROOM.endFrame()) {
            freeDrawArguments();
        }
        if (POOL.bytes() == 0 && !ARRAYS.isEmpty()) {
            freeArrays(); // they name the pool's buffers, which are gone
        }
    }

    private static void dropUnsubmitted(Pass pass, String name) {
        if (!pass.isEmpty() && !warnedUnsubmitted) {
            warnedUnsubmitted = true;
            IrisCompat.degrade(
                    "batch_not_submitted",
                    "a batch of subjects queued under the shader pack was never submitted (" + name
                            + ") and was not drawn");
        }
        pass.clear();
    }

    public static long gpuBytes() {
        return POOL.bytes() + ROWS.gpuBytes() + subjectsCapacity + chunksCapacity;
    }

    public static int residentSubjects() {
        return POOL.slotCount();
    }

    /** Frees everything, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        LEVEL.clear();
        WAITING.clear();
        SHADOW.clear();
        IrisDrawCall.clearWaiting();
        freeArrays();
        RIGID_RANGES.clear();
        POOL.close();
        ROWS.close();
        freeSubjectTables();
        freeChunkTable();
        freeDrawArguments();
        SUBJECT_ROOM.reset();
        CHUNK_ROOM.reset();
        ENTRY_ROOM.reset();
        if (poseProgram != null) {
            poseProgram.close();
            poseProgram = null;
        }
        poseAttempted = false;
    }
}
