package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.ESRenderTypes;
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
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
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
 * <p>Queued while the pack draws the level ({@link IrisCompat#drawsLevel}) and drawn when its entities go out: for the
 * level at {@code AFTER_ENTITIES} ({@link #flushLevel}), queued only from the start of the frame until then, so nothing
 * drawn later (a mob in a spawner, the hands) waits for a submission that already happened; for the shadow pass, which
 * has no event, when its buffer source submits {@link #SHADOW_HOOK}, a type that draws nothing. Each pass poses its
 * own: the shadow pass hands an entity renderer a pose with its own view in it ({@code ShadowRenderer.MODELVIEW}), which
 * is taken out to pose and put back to draw.
 *
 * <p>A batch goes out in vanilla's order: everything opaque, then everything that blends, then what is laid over either
 * (a glint). Better than the subject-by-subject order it replaces, where a blended part was drawn before the opaque
 * parts of the subjects after it. Blended crowds are not sorted among themselves, as they were not before.
 *
 * <p>Left to {@link IrisDrawCall}, one by one: depth-sorted indices (the whole subject, as its sort covers every
 * section), morphs, a mesh with no triangles, a subject the deformation pool or this batch's own pool had no room for,
 * and anything drawn outside those two
 * windows (the first-person layer, a body drawn after {@code AFTER_ENTITIES}, an editor's viewport).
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

    /** Those drawn as authored first; then by mesh, which is all a skinned mesh's dispatch needs of the order. */
    private static final Comparator<Subject> POSING_ORDER = (x, y) -> {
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

    /** One renderer, in one pass. */
    private static final class Subject {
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
    }

    /**
     * What may share a draw: one program, one material as it batches, one tint, item and entity, and which winding is
     * the front ({@link Winding}). Any mesh and section, as every pooled mesh's indices are in one buffer
     * ({@link IrisPosedPool#indexBuffer}).
     */
    private record GroupKey(
            ShaderInstance shader,
            Object material,
            float r,
            float g,
            float b,
            float a,
            @Nullable ResourceLocation item,
            int entityId,
            int order,
            boolean mirrored) {}

    private record Entry(Subject subject, MeshSection section, DrawMaterial material, ShaderInstance shader) {

        /** How far its subject stands from the eye, squared: the level pass's poses are camera-relative. */
        float fromEye() {
            Matrix4f placed = subject.placed;
            return placed.m30() * placed.m30() + placed.m31() * placed.m31() + placed.m32() * placed.m32();
        }
    }

    /**
     * The subjects of a group that blends, farthest first: one multi-draw draws them in this order, so a near one is
     * blended over a far one (doc 77 §8.15.2).
     */
    private static final Comparator<Entry> FARTHEST_FIRST = (x, y) -> Float.compare(y.fromEye(), x.fromEye());

    private static final Comparator<Map.Entry<GroupKey, List<Entry>>> BY_ORDER =
            Comparator.comparingInt(group -> group.getKey().order());

    /**
     * Within an order, what does not blend first, then what blends by its farthest subject, farthest first, as the
     * batcher without a pack orders it. A group is one multi-draw, so a material's subjects standing among another's
     * are not split around them.
     */
    private static final Comparator<Map.Entry<GroupKey, List<Entry>>> BY_ORDER_FARTHEST_FIRST =
            BY_ORDER.thenComparingDouble(group -> {
                Entry farthest = group.getValue().get(0);
                return farthest.material().blends() ? -farthest.fromEye() : Double.NEGATIVE_INFINITY;
            });

    /** One pass's queue: the level's or the shadow map's. */
    private static final class Pass {
        final boolean shadow;
        final Map<Object, Subject> subjects = new IdentityHashMap<>();
        final List<Subject> order = new ArrayList<>();
        final Map<GroupKey, List<Entry>> groups = new LinkedHashMap<>();
        /** The pass's view, which its poses carry (identity for the level), and its inverse. */
        final Matrix4f view = new Matrix4f();

        final Matrix4f viewInverse = new Matrix4f();
        /** ModelViewMat and ProjMat as the pass drew entities: what a batch is drawn with, the view put back. */
        final Matrix4f modelView = new Matrix4f();

        final Matrix4f projection = new Matrix4f();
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
            begun = false;
            hooked = false;
        }
    }

    private static final Pass LEVEL = new Pass(false);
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

    @Nullable
    private static ShaderSSBO subjectsBuffer;

    @Nullable
    private static ShaderSSBO posesBuffer;

    @Nullable
    private static ShaderSSBO chunksBuffer;

    private static int subjectsCapacity;
    private static int posesCapacity;
    private static int chunksCapacity;

    private static int[] subjectTable = new int[0];
    private static float[] poseTable = new float[0];
    private static int[] chunkTable = new int[0];

    @Nullable
    private static IntBuffer counts;

    @Nullable
    private static PointerBuffer offsets;

    @Nullable
    private static IntBuffer baseVertices;

    private static final Matrix4f SPRITE_MATRIX = new Matrix4f();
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
     * @param passes       the section's material passes, base first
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
            MultiBufferSource bufferSource) {
        if (passes.isEmpty() || !IrisCompat.drawsLevel() || !canPose()) {
            return false;
        }
        boolean shadow = IrisCompat.isShadowPass();
        if (!shadow && !levelOpen) {
            return false;
        }
        // every pass of the section or none: a pass drawn now under one drawn later would be the wrong way round
        ShaderInstance[] shaders = new ShaderInstance[passes.size()];
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial material = passes.get(p);
            ShaderProgram.PackProgram packKind = material.packKind();
            if (packKind == ShaderProgram.PackProgram.OWN) {
                return false; // drawn after the pack has lit the frame, never in its gbuffers
            }
            if (material.isPackGlow() && shadow) {
                continue; // nor does a glow
            }
            boolean glint = packKind == ShaderProgram.PackProgram.GLINT;
            ShaderInstance shader =
                    switch (packKind) {
                        case GLINT -> IrisCompat.glintShader();
                        case UNLIT -> IrisCompat.unlitShader();
                        case ENTITIES, OWN -> IrisCompat.entityShader(material.blends());
                    };
            if (shader == null) {
                if (glint && shadow) {
                    continue; // a glint never casts, vanilla's included
                }
                return false;
            }
            shaders[p] = shader;
        }
        if (skinnedMesh && deformSlot == null) {
            return false;
        }
        int[] rigid = skinnedMesh ? rigidRanges(data) : null;
        if (skinnedMesh && rigid == null) {
            return false;
        }
        Pass pass = shadow ? SHADOW : LEVEL;
        begin(pass);
        Subject subject = pass.subjects.get(owner);
        if (subject == null) {
            // the meshes' vertex arrays for a reloaded pack's deleted programs go now, not at the next lookup, which
            // only a new subject makes
            IrisMeshCache.noticePipeline();
            IrisPosedPool.Slot slot = POOL.acquire(owner, data, mesh);
            if (slot == null) {
                return false;
            }
            subject = new Subject(
                    owner,
                    data,
                    slot,
                    deformSlot != null ? deformSlot.offset() : -1,
                    packedLight,
                    packedOverlay,
                    IrisCompat.currentEntityId());
            subject.given.set(pose.pose());
            // the pose as it stands in the level, camera-relative: the pass's own view taken out
            pass.viewInverse.mul(pose.pose(), subject.placed);
            subject.placed.normal(subject.normal);
            pass.subjects.put(owner, subject);
            pass.order.add(subject);
        } else if (!subject.given.equals(pose.pose()) || subject.mesh != data) {
            return false; // the same renderer drawn twice in one pass, somewhere else: one stretch cannot hold both
        }
        boolean mirrored = Winding.mirrored(pose.pose());
        int place = -1;
        int order = 0;
        for (int p = 0; p < passes.size(); p++) {
            DrawMaterial material = passes.get(p);
            boolean glow = material.isPackGlow();
            if (!glow) {
                place++;
            }
            if (shaders[p] == null) {
                continue;
            }
            // the order vanilla submits in: what is opaque, then what blends, then what goes over either; a glow right
            // after its pass, before what blends writes the depth it would be hidden behind
            order = glow ? order + 1 : place * 4 + (material.blends() && place == 0 ? 2 : 0);
            GroupKey key = new GroupKey(
                    shaders[p],
                    material.batchKey(),
                    material.r(),
                    material.g(),
                    material.b(),
                    material.a(),
                    material.packItem(),
                    subject.entityId,
                    order,
                    mirrored);
            pass.groups
                    .computeIfAbsent(key, k -> new ArrayList<>())
                    .add(new Entry(subject, section, material, shaders[p]));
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
        IrisCompat.shadowModelView(pass.view);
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
            for (int s = 0; s < mesh.streams().sectionCount(); s++) {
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
        flush(LEVEL);
    }

    /** Opens the level's window for the frame. From {@code RenderFrameEvent.Pre}, before anything is drawn. */
    public static void beginFrame() {
        levelOpen = true;
    }

    private static void flushShadow() {
        flush(SHADOW);
    }

    private static void flush(Pass pass) {
        if (pass.isEmpty()) {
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
            pose(pass);
            ComputeProgram.barrierBeforeDrawing();
            draw(pass);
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
            poseTable = new float[SUBJECT_ROOM.capacity() * 24];
        }
        int authored = 0;
        int chunks = 0;
        for (int i = 0; i < n; i++) {
            Subject subject = subjects.get(i);
            int vertices = subject.slot.vertices();
            subjectTable[i * 8] = subject.deformedBase;
            subjectTable[i * 8 + 1] = subject.slot.offset();
            subjectTable[i * 8 + 2] = subject.overlay;
            subjectTable[i * 8 + 3] = subject.light;
            subjectTable[i * 8 + 4] = subject.slot.sourceBase();
            subjectTable[i * 8 + 5] = vertices;
            rows(subject.placed, subject.normal, poseTable, i * 24);
            if (subject.deformedBase < 0) {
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
            posesCapacity = SUBJECT_ROOM.capacity() * 24 * Float.BYTES;
            posesBuffer = replace(posesBuffer, posesCapacity);
        }
        if (chunks > 0 && (chunksBuffer == null || chunksCapacity != CHUNK_ROOM.capacity() * 2 * Integer.BYTES)) {
            chunksCapacity = CHUNK_ROOM.capacity() * 2 * Integer.BYTES;
            chunksBuffer = replace(chunksBuffer, chunksCapacity);
        }
        // orphaned first: the other pass's dispatch may still be reading them, and writing over that waits for it
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, subjectsBuffer.id);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, subjectsCapacity, GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, Arrays.copyOf(subjectTable, n * 8));
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, posesBuffer.id);
        GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, posesCapacity, GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, Arrays.copyOf(poseTable, n * 24));
        if (chunks > 0) {
            GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, chunksBuffer.id);
            GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, chunksCapacity, GL15.GL_STREAM_DRAW);
            GL15.glBufferSubData(GL43.GL_SHADER_STORAGE_BUFFER, 0L, Arrays.copyOf(chunkTable, chunks * 2));
        }
        GlStateManager._glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, 0);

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
            bind(6, posesBuffer.id);
            // likewise unread when nothing is drawn as authored, when there may be no chunk table
            bind(7, chunksBuffer != null ? chunksBuffer.id : subjectsBuffer.id);
            compute.setInt("Chunked", 1);
            compute.setInt("RigidRangeCount", 0);
            for (int start = 0; start < chunks; start += MAX_GROUPS) {
                compute.setInt("ChunkBase", start);
                GL43.glDispatchCompute(Math.min(MAX_GROUPS, chunks - start), 1, 1);
            }
            compute.setInt("Chunked", 0);
            for (int start = authored; start < n; ) {
                MeshRenderData mesh = subjects.get(start).mesh;
                int end = start + 1;
                while (end < n && subjects.get(end).mesh == mesh) {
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

    /** The pose's rows, then the normal matrix's padded to vec4s: what the posing kernel reads per subject. */
    private static void rows(Matrix4f pose, Matrix3f normal, float[] out, int at) {
        out[at] = pose.m00();
        out[at + 1] = pose.m10();
        out[at + 2] = pose.m20();
        out[at + 3] = pose.m30();
        out[at + 4] = pose.m01();
        out[at + 5] = pose.m11();
        out[at + 6] = pose.m21();
        out[at + 7] = pose.m31();
        out[at + 8] = pose.m02();
        out[at + 9] = pose.m12();
        out[at + 10] = pose.m22();
        out[at + 11] = pose.m32();
        out[at + 12] = normal.m00();
        out[at + 13] = normal.m10();
        out[at + 14] = normal.m20();
        out[at + 15] = 0f;
        out[at + 16] = normal.m01();
        out[at + 17] = normal.m11();
        out[at + 18] = normal.m21();
        out[at + 19] = 0f;
        out[at + 20] = normal.m02();
        out[at + 21] = normal.m12();
        out[at + 22] = normal.m22();
        out[at + 23] = 0f;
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
        Minecraft minecraft = Minecraft.getInstance();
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
        for (Map.Entry<GroupKey, List<Entry>> group : groups) {
            List<Entry> entries = group.getValue();
            Entry first = entries.get(0);
            DrawMaterial material = first.material();
            ShaderInstance shader = first.shader();
            ShaderProgram.PackProgram packKind = material.packKind();
            boolean glint = packKind == ShaderProgram.PackProgram.GLINT;
            boolean unlit = packKind == ShaderProgram.PackProgram.UNLIT;

            IrisCompat.unlockDepthColorIfLocked();
            ResolvedTexture texture = material.packTexture();
            minecraft.gameRenderer.lightTexture().turnOnLightLayer();
            minecraft.gameRenderer.overlayTexture().setupOverlayColor();
            material.applyState();
            boolean spriteMatrix = !glint && !texture.isWhole();
            if (spriteMatrix) {
                RenderSystem.setTextureMatrix(SPRITE_MATRIX
                        .translation(texture.u0(), texture.v0(), 0f)
                        .scale(texture.u1() - texture.u0(), texture.v1() - texture.v0(), 1f));
            }
            int normalTexId = glint || unlit || pass.shadow
                    ? 0
                    : IrisPbrBindings.prepare(material.packNormal(), minecraft.getTextureManager());
            int specularTexId = glint || unlit || pass.shadow
                    ? 0
                    : IrisPbrBindings.prepare(material.packSpecular(), minecraft.getTextureManager());
            int textureId = texture.prepare(minecraft.getTextureManager()).getId();
            RenderSystem.setShaderTexture(0, textureId);
            RenderSystem.setShader(() -> shader);
            shader.setDefaultUniforms(
                    VertexFormat.Mode.TRIANGLES,
                    MODEL_VIEW.set(pass.modelView),
                    pass.projection,
                    minecraft.getWindow());
            RenderSystem.setupShaderLights(shader);
            shader.setSampler("Sampler0", textureId);
            var colorModulator = shader.getUniform("ColorModulator");
            if (colorModulator != null) {
                colorModulator.set(material.r(), material.g(), material.b(), material.a());
            }
            // read by the program as it is applied: the entity these were drawn for, not whatever was drawn last
            IrisCompat.setCurrentEntityId(group.getKey().entityId());
            shader.apply();
            if (unlit && !pass.shadow && !material.isPackGlow()) {
                // a glow keeps the pack's blend for glowing eyes, additive unless the pack names another
                IrisCompat.releaseProgramBlend();
            }
            IrisPbrBindings.apply(shader.getId(), normalTexId, specularTexId);

            IrisMeshData.Locations locations = bindArray(shader.getId());
            if (locations.position >= 0) {
                GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, POOL.indexBuffer());
                IrisMeshData.constant(locations.entityId, ENTITY_ID_NONE, 0, IrisCompat.itemId(material.packItem()));
                boolean overrideLight = unlit && !pass.shadow && locations.uv2 >= 0;
                if (overrideLight) {
                    GL20.glDisableVertexAttribArray(locations.uv2);
                    IrisMeshData.constant(locations.uv2, 240, 240, 0);
                }
                boolean mirrored = group.getKey().mirrored();
                Winding.begin(mirrored);
                Uniform turned = PackBackFaces.back(material, shader, pass.shadow, false, mirrored);
                multiDraw(entries);
                RenderPaths.countDrawCall();
                if (turned != null) {
                    PackBackFaces.front(turned, mirrored);
                    multiDraw(entries);
                    RenderPaths.countDrawCall();
                }
                Winding.end(mirrored);
                if (overrideLight) {
                    GL20.glEnableVertexAttribArray(locations.uv2);
                }
                IrisDrawCall.countBatchedDraws(pass.shadow, glint, material.isPackGlow(), entries.size());
            }
            GlStateManager._glBindVertexArray(0);
            // vanilla's immediate draws skip binding the array they bound last, which is no longer bound: the shadow
            // pass's own buffers go out right after this (MeshRenderData.unbind)
            BufferUploader.invalidate();

            IrisPbrBindings.restore();
            shader.clear();
            if (spriteMatrix) {
                RenderSystem.resetTextureMatrix();
            }
            minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
            minecraft.gameRenderer.lightTexture().turnOffLightLayer();
            material.clearState();
        }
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
        if (posesBuffer != null) {
            posesBuffer.close();
            posesBuffer = null;
        }
        subjectsCapacity = 0;
        posesCapacity = 0;
        subjectTable = new int[0];
        poseTable = new float[0];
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
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
        GlStateManager._glBindVertexArray(0);
        return array;
    }

    // ------------------------------------------------------------------ upkeep

    /**
     * Ends the frame: a batch never submitted is dropped (and said so), stretches nobody asked for are let go, and
     * what is held for the passes shrinks to what they have needed lately, all of it once nothing is batched.
     */
    public static void endFrame() {
        for (Pass pass : new Pass[] {LEVEL, SHADOW}) {
            if (!pass.isEmpty() && !warnedUnsubmitted) {
                warnedUnsubmitted = true;
                IrisCompat.degrade(
                        "batch_not_submitted",
                        "a batch of subjects queued under the shader pack was never submitted ("
                                + (pass.shadow ? "shadow pass" : "level") + ") and was not drawn");
            }
            pass.clear();
        }
        POOL.endFrame();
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

    public static long gpuBytes() {
        return POOL.bytes() + subjectsCapacity + posesCapacity + chunksCapacity;
    }

    public static int residentSubjects() {
        return POOL.slotCount();
    }

    /** Frees everything, through {@code ESRenderCaches}. */
    public static void releaseAll() {
        LEVEL.clear();
        SHADOW.clear();
        freeArrays();
        RIGID_RANGES.clear();
        POOL.close();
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
