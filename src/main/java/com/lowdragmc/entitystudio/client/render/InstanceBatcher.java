package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Collects every draw of a frame and issues one call per (mesh section, material) group
 * (design doc 08 §4).
 *
 * <p>Rigid and deformed geometry are grouped the same way: a crowd of props and a crowd of characters differ only in
 * whether a bone palette rides along in the per-instance data and which program reads it.
 *
 * <p>The non-instanced path got the per-entity cost down to ~3µs, all of it per-draw overhead rather than geometry:
 * binding a shader, re-uploading its whole uniform set and issuing a draw, N times over. Instancing removes the N, in
 * exchange for per-entity data no longer being uniforms; hence the buffer texture, the one place per-instance data can
 * live and still be reachable from a vertex shader on Minecraft's GL baseline.
 *
 * <p>Instancing only merges copies of one mesh, as Unreal's dynamic instancing does. A level built of many different
 * meshes is still a draw per section, and what keeps that affordable is what each draw costs (doc 79): the whole
 * frame's instance data goes up in one buffer, and the draws are ordered so that a program and a material are set up
 * once for every draw that follows with the same, the way Unreal sorts its mesh draw commands and skips the state a
 * command shares with the one before it.
 *
 * <p>The level flushes once a frame at {@code AFTER_ENTITIES}; an editor's viewport flushes what it queued when it has
 * drawn its prefab ({@code PrefabSceneAdapter.drawContent}), so a scene shows as fast there as in the level, through
 * the same programs.
 */
public final class InstanceBatcher {

    /** Texels of per-instance data before the palette: 3 model rows + tint + light/overlay. */
    private static final int HEADER_TEXELS = 5;

    private static final int FLOATS_PER_TEXEL = 4;
    /**
     * Texture unit for the instance buffer: the last of the sixteen GL guarantees. A program binds its samplers to
     * units 0, 1, 2… in the order its description lists them, and a shader with two texture parameters already reaches
     * unit 3 (doc 48 §5.3).
     */
    private static final int INSTANCE_TEXTURE_UNIT = 15;
    /** Storage buffer binding for the deformation pool, matching es_deformed_instanced.vsh. */
    private static final int POOL_BINDING = 4;

    /**
     * What can go out in one call: one section of one mesh's buffers, under one material's state.
     *
     * <p>The mesh is part of the key, not just the section, because a morphed renderer draws a private copy of the same
     * section (same geometry by value, different buffers), and merging the two would draw the crowd with one entity's
     * face.
     *
     * <p>The whole material is in the key, not only its texture: its shader, every texture as resolved, every
     * parameter but the tint, its state and its place among the section's passes ({@link DrawMaterial#batchKey()}).
     * They are set once per call, so batching two instances that disagree about any of them would silently give the
     * whole group the first one's answer.
     */
    private record GroupKey(MeshRenderData mesh, int section, Object material, MeshRenderData.Binding binding) {

        static GroupKey of(
                MeshRenderData mesh, MeshSection section, DrawMaterial material, MeshRenderData.Binding binding) {
            return new GroupKey(mesh, section.index(), material.batchKey(), binding);
        }
    }

    /**
     * One group's per-instance data, packed end to end. Growable, and the Group is recycled ({@link #takeGroup()}), so
     * a steady scene allocates nothing here rather than a {@code float[]} per instance per frame.
     */
    private static final class Group {
        private float[] data = new float[0];
        /** How much of {@link #data} the groups drawn from this one lately have needed. */
        private final ScratchCapacity room = new ScratchCapacity(1024);

        private int floats;
        private int paletteTexels = -1;
        /** The first instance's material: everything but its tint is the whole group's, by the key. */
        private DrawMaterial material;

        // what the flush works out for the frame it draws the group in (resolve)
        private GroupKey key;
        private ShaderInstance shader;
        /** {@link #material}, or the plain lit pass it is drawn as when its own shader's program could not be built. */
        private DrawMaterial drawnAs;
        /**
         * Its place in the queue, among the groups and the loose sections, which is its place in the drawing order when
         * the order is not free.
         */
        private int queued;
        /** Whether it can be drawn before or after any other group of its phase and the picture is the same. */
        private boolean orderFree;

        private int materialRank;
        private int meshRank;
        /** Where its instances start in the frame's buffer, in texels. */
        private int base;

        /** {@link #paletteTexels} is only meaningful once something has been written. */
        int instanceCount() {
            return floats == 0 ? 0 : floats / ((HEADER_TEXELS + paletteTexels) * FLOATS_PER_TEXEL);
        }
    }

    /**
     * A section that cannot join a group (sorted, morphed, a World UI panel, instancing switched off) and whose first
     * pass is not {@linkplain #orderFree free to be drawn in any order}. Drawn there and then, it would go out before
     * every group queued around it, and the groups' opaque surfaces behind it after it: hidden where it writes depth,
     * painted over where it does not. So the flush draws it, after its phase's free groups, where it was queued among
     * the rest — the order the groups that blend keep (doc 79 §6.3).
     */
    private record Loose(
            MeshRenderData mesh,
            MeshSection section,
            @Nullable DeformPool.Slot slot,
            Matrix4f pose,
            Matrix3f normal,
            List<DrawMaterial> passes,
            int packedLight,
            int packedOverlay,
            int sortedIndices,
            int queued) {

        int order() {
            return passes.get(0).order();
        }
    }

    private static final Map<GroupKey, Group> GROUPS = new LinkedHashMap<>();
    /** The loose sections queued since the last flush, in their order. */
    private static final List<Loose> LOOSE = new ArrayList<>();
    /** The next place in the queue, shared by groups and loose sections. */
    private static int queuedSoFar;

    private static final PoseStack LOOSE_POSE = new PoseStack();

    /**
     * Groups from previous frames, kept for their arrays. {@link #GROUPS} is still cleared every frame: a key holds a
     * {@link MeshRenderData} a reload may have closed, so only the storage, which has no identity, survives. As many
     * as the flushes have needed lately ({@link #GROUP_ROOM}), each array as large as its groups have ({@link
     * Group#room}).
     */
    private static final List<Group> GROUP_POOL = new ArrayList<>();

    private static final ScratchCapacity GROUP_ROOM = new ScratchCapacity(64);

    /** Floats the frame's one upload holds room for, here and in {@link #instanceBuffer}. */
    private static final ScratchCapacity UPLOAD_ROOM = new ScratchCapacity(4096);

    private static int groupsUsed;
    /** The pass order of each group the last flush drew, in drawing order ({@link #drawnOrdersLastFlush()}). */
    private static final IntArrayList DRAWN_ORDERS = new IntArrayList();

    /** The groups of the flush under way, in the order they are drawn. */
    private static final List<Group> DRAWING = new ArrayList<>();
    /** Each material and mesh by when the flush first met it: what sorts the groups next to their own kind. */
    private static final Object2IntOpenHashMap<Object> MATERIAL_RANKS = new Object2IntOpenHashMap<>();

    private static final Reference2IntOpenHashMap<MeshRenderData> MESH_RANKS = new Reference2IntOpenHashMap<>();

    static {
        MATERIAL_RANKS.defaultReturnValue(-1);
        MESH_RANKS.defaultReturnValue(-1);
    }

    /**
     * The drawing order: by phase first, every first pass before any second one (doc 48 §5.4) — groups are keyed in
     * the order they were first queued, and a subject's overlay can join a group an earlier subject opened before
     * this subject's own base group was; drawn in that order, the glint lands before the armor under it and is painted
     * over. Within a phase, the groups whose order the depth buffer decides go first, next to the ones sharing their
     * program, then their material, then their mesh, which is what lets each be set up once (doc 79 §4.2). The rest
     * after them, as they were queued: what blends is drawn over what is behind it, and a pass tested EQUAL needs the
     * surface it lands on drawn already.
     */
    private static final Comparator<Group> DRAWING_ORDER = (a, b) -> {
        int c = Integer.compare(a.material.order(), b.material.order());
        if (c != 0) {
            return c;
        }
        if (a.orderFree != b.orderFree) {
            return a.orderFree ? -1 : 1;
        }
        if (a.orderFree) {
            c = Integer.compare(a.shader.getId(), b.shader.getId());
            if (c == 0) {
                c = Integer.compare(a.materialRank, b.materialRank);
            }
            if (c == 0) {
                c = Integer.compare(a.meshRank, b.meshRank);
            }
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(a.queued, b.queued);
    };

    private static final Comparator<Loose> BY_PHASE = Comparator.comparingInt(Loose::order);

    private static FloatBuffer uploadBuffer;
    private static int instanceBuffer = -1;
    private static int instanceTexture = -1;
    /** {@code GL_MAX_TEXTURE_BUFFER_SIZE}, asked once; 0 until then. */
    private static int maxTexels;

    private static int strideLocation = -1;
    private static int baseLocation = -1;
    private static int samplerLocation = -1;
    private static int boundProgram = -1;
    private static boolean warnedStrideMismatch;

    private InstanceBatcher() {}

    /** True when instanced drawing is usable; callers fall back to the per-draw path otherwise. */
    public static boolean isAvailable() {
        return ESShaders.instanced() != null && ESShaders.meshInstanced() != null;
    }

    /**
     * Queues one instance. Nothing is drawn until {@link #flush()}.
     *
     * @param modelMatrix the model transform for this instance, camera-relative
     * @param palette     the bone matrices, or null for rigid geometry: a static prop, or a section of a rigged model
     *                    that carries no weights
     */
    public static void enqueue(
            MeshRenderData mesh,
            MeshSection section,
            DrawMaterial material,
            Matrix4f modelMatrix,
            @Nullable SkinPalette palette,
            @Nullable DeformPool.Slot slot,
            int packedLight,
            int packedOverlay) {
        // A subject already deformed into the pool carries no palette here: the palette did its work
        // in the compute pass. For a twenty-five bone rig that is six texels an instance rather than
        // eighty, uploaded every frame; the deformation path's second saving after not skinning the
        // same vertex once per pass.
        MeshRenderData.Binding binding = slot != null
                ? MeshRenderData.Binding.DEFORMED
                : palette != null ? MeshRenderData.Binding.SKINNED : MeshRenderData.Binding.RIGID;
        Group group = GROUPS.computeIfAbsent(GroupKey.of(mesh, section, material, binding), key -> takeGroup());
        if (group.material == null) {
            group.material = material;
        }
        float r = material.r();
        float g = material.g();
        float b = material.b();
        float a = material.a();
        int paletteTexels = binding == MeshRenderData.Binding.SKINNED
                ? palette.size() * 3
                : binding == MeshRenderData.Binding.DEFORMED ? 1 : 0;
        if (group.paletteTexels < 0) {
            group.paletteTexels = paletteTexels;
        } else if (group.paletteTexels != paletteTexels) {
            // the group's stride is latched from its first instance, so a second palette of a
            // different size would be uploaded at the wrong offsets and skin the whole batch with
            // garbage. Reachable when one submesh is enqueued by two prefab instances bound to
            // different skeletons: drop the odd one out rather than corrupt the batch.
            if (!warnedStrideMismatch) {
                warnedStrideMismatch = true;
                EntityStudio.LOGGER.warn(
                        "[instancing] palette size {} does not match the {} this "
                                + "mesh was first queued with — instance dropped",
                        paletteTexels,
                        group.paletteTexels);
            }
            return;
        }
        // straight into the group's own storage, grown to a power of two; no per-instance array
        int needed = group.floats + (HEADER_TEXELS + paletteTexels) * FLOATS_PER_TEXEL;
        if (group.room.request(needed) || group.data.length < needed) {
            group.data = Arrays.copyOf(group.data, group.room.capacity());
        }
        float[] data = group.data;
        int at = group.floats;
        // model matrix as three affine rows; JOML's mNM is column N, row M
        at = putRow(data, at, modelMatrix.m00(), modelMatrix.m10(), modelMatrix.m20(), modelMatrix.m30());
        at = putRow(data, at, modelMatrix.m01(), modelMatrix.m11(), modelMatrix.m21(), modelMatrix.m31());
        at = putRow(data, at, modelMatrix.m02(), modelMatrix.m12(), modelMatrix.m22(), modelMatrix.m32());
        at = putRow(data, at, r, g, b, a);
        at = putRow(
                data,
                at,
                packedLight & 0xFFFF,
                packedLight >> 16 & 0xFFFF,
                packedOverlay & 0xFFFF,
                packedOverlay >> 16 & 0xFFFF);
        if (binding == MeshRenderData.Binding.DEFORMED) {
            at = putRow(data, at, slot.offset(), 0f, 0f, 0f);
        } else if (binding == MeshRenderData.Binding.SKINNED) {
            for (int i = 0; i < palette.size(); i++) {
                Matrix4f m = palette.matrix(i);
                at = putRow(data, at, m.m00(), m.m10(), m.m20(), m.m30());
                at = putRow(data, at, m.m01(), m.m11(), m.m21(), m.m31());
                at = putRow(data, at, m.m02(), m.m12(), m.m22(), m.m32());
            }
        }
        group.floats = at;
    }

    /** A group to fill this frame, reusing one from a previous frame when there is one. */
    private static Group takeGroup() {
        if (groupsUsed == GROUP_POOL.size()) {
            GROUP_POOL.add(new Group());
        }
        Group group = GROUP_POOL.get(groupsUsed++);
        group.floats = 0;
        group.paletteTexels = -1;
        group.material = null;
        group.queued = queuedSoFar++;
        return group;
    }

    /**
     * Whether a pass may be drawn before or after any other of its phase and the picture is the same: it neither
     * blends nor reads what is under it, and the depth buffer decides which surface wins.
     */
    public static boolean orderFree(DrawMaterial pass) {
        return !pass.blends() && pass.depthWrite() && pass.depthTest() == ShaderDescription.DepthTest.LEQUAL;
    }

    /**
     * Queues a section that cannot join a group to be drawn by the next flush ({@link Loose}), its passes one after
     * the other as a draw of its own would. For a pass that is not {@link #orderFree}, where the caller would otherwise
     * draw it at once and a flush will follow under the same matrices. Not with a bone palette: the one a mesh's
     * subjects share is refilled for the next subject before the flush.
     */
    public static void defer(
            MeshRenderData mesh,
            MeshSection section,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            List<DrawMaterial> passes,
            int packedLight,
            int packedOverlay,
            int sortedIndices) {
        LOOSE.add(new Loose(
                mesh,
                section,
                slot,
                new Matrix4f(pose.pose()),
                new Matrix3f(pose.normal()),
                List.copyOf(passes),
                packedLight,
                packedOverlay,
                sortedIndices,
                queuedSoFar++));
    }

    private static int putRow(float[] out, int at, float x, float y, float z, float w) {
        out[at] = x;
        out[at + 1] = y;
        out[at + 2] = z;
        out[at + 3] = w;
        return at + 4;
    }

    /** Draws everything queued this frame and clears the queue. */
    public static void flush() {
        if (GROUPS.isEmpty() && LOOSE.isEmpty()) {
            return;
        }
        if (!isAvailable()) {
            releaseGroups();
            return;
        }
        // submitting is this as much as the queueing is: the per-draw path's draws are timed as submit too
        StudioProfiler.beginSubmit();
        DRAWN_ORDERS.clear();
        List<Group> drawing = resolve();
        drawing.sort(DRAWING_ORDER);
        // stable: within a phase they stay as they were queued
        LOOSE.sort(BY_PHASE);
        boolean uploaded = uploadAll(drawing);

        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();
        ShaderInstance program = null;
        DrawMaterial state = null;
        Object stateKey = null;
        int loose = 0;
        for (Group group : drawing) {
            if (loose < LOOSE.size() && before(LOOSE.get(loose), group)) {
                if (program != null) {
                    program.clear();
                    state.clearState();
                    program = null;
                }
                while (loose < LOOSE.size() && before(LOOSE.get(loose), group)) {
                    drawLoose(LOOSE.get(loose++), minecraft);
                }
            }
            if (group.shader != program) {
                if (program != null) {
                    program.clear();
                    state.clearState();
                }
                program = group.shader;
                state = group.drawnAs;
                stateKey = group.key.material();
                useProgram(program, state, minecraft);
            } else if (!group.key.material().equals(stateKey)) {
                state.clearState();
                state = group.drawnAs;
                stateKey = group.key.material();
                useMaterial(program, state);
            }
            if (!uploaded) {
                // too much for one buffer: the group's own, as every draw had before doc 79
                upload(group.data, group.floats);
                group.base = 0;
            }
            drawGroup(group);
            DRAWN_ORDERS.add(group.material.order());
        }
        if (program != null) {
            program.clear();
            state.clearState();
        }
        while (loose < LOOSE.size()) {
            drawLoose(LOOSE.get(loose++), minecraft);
        }

        releaseGroups();
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.enableCull();
        RenderSystem.enableBlend();
        RenderSystem.activeTexture(GL15.GL_TEXTURE0);
        StudioProfiler.endSubmit();
    }

    /**
     * The groups to draw this flush, each with its program and what decides its place: the program it is drawn with
     * (the pass's own, or {@code es:lit}'s when that could not be built, as the per-draw path falls back), whether its
     * order is free, and where its material and mesh were first met. Unsorted.
     */
    private static List<Group> resolve() {
        DRAWING.clear();
        MATERIAL_RANKS.clear();
        MESH_RANKS.clear();
        for (var entry : GROUPS.entrySet()) {
            GroupKey key = entry.getKey();
            Group group = entry.getValue();
            ShaderPrograms.Variant variant = ShaderPrograms.Variant.of(key.binding(), true);
            DrawMaterial material = group.material;
            ShaderInstance shader = ShaderPrograms.get(material.shader(), variant);
            if (shader == null) {
                material = material.asLit(MaterialDrawContext.NONE);
                shader = ShaderPrograms.get(material.shader(), variant);
            }
            if (shader == null || group.floats == 0) {
                continue;
            }
            group.key = key;
            group.shader = shader;
            group.drawnAs = material;
            group.orderFree = orderFree(material);
            group.materialRank = rank(MATERIAL_RANKS, key.material());
            group.meshRank = rank(MESH_RANKS, key.mesh());
            DRAWING.add(group);
        }
        return DRAWING;
    }

    /** Whether a loose section goes out before a group: in an earlier phase, or queued before it among the unfree. */
    private static boolean before(Loose loose, Group group) {
        int order = group.material.order();
        return loose.order() < order || loose.order() == order && !group.orderFree && loose.queued() < group.queued;
    }

    /**
     * A loose section, its passes as the draw it would have been: the rest only over a first pass that was drawn. That
     * draw turns the light map and overlay off behind it, and the groups after it need them on.
     */
    private static void drawLoose(Loose loose, Minecraft minecraft) {
        PoseStack.Pose pose = LOOSE_POSE.last();
        pose.pose().set(loose.pose());
        pose.normal().set(loose.normal());
        List<DrawMaterial> passes = loose.passes();
        boolean drawn = MeshDrawCall.draw(
                loose.mesh(),
                loose.section(),
                null,
                loose.slot(),
                pose,
                passes.get(0),
                loose.packedLight(),
                loose.packedOverlay(),
                loose.sortedIndices());
        for (int p = 1; drawn && p < passes.size(); p++) {
            if (MeshDrawCall.draw(
                    loose.mesh(),
                    loose.section(),
                    null,
                    loose.slot(),
                    pose,
                    passes.get(p),
                    loose.packedLight(),
                    loose.packedOverlay(),
                    loose.sortedIndices())) {
                RenderPaths.countDrawCall();
            }
        }
        if (drawn) {
            StudioProfiler.countDraw();
            RenderPaths.countDrawCall();
        }
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();
    }

    private static int rank(Object2IntOpenHashMap<Object> ranks, Object of) {
        int rank = ranks.getInt(of);
        if (rank < 0) {
            rank = ranks.size();
            ranks.put(of, rank);
        }
        return rank;
    }

    private static int rank(Reference2IntOpenHashMap<MeshRenderData> ranks, MeshRenderData of) {
        int rank = ranks.getInt(of);
        if (rank < 0) {
            rank = ranks.size();
            ranks.put(of, rank);
        }
        return rank;
    }

    /**
     * The whole flush's instance data in one buffer, each group's block after the one before in drawing order, and
     * where each starts. False, with nothing uploaded, when it is more than a buffer texture can address: then each
     * group goes up alone before its draw.
     */
    private static boolean uploadAll(List<Group> drawing) {
        long floats = 0;
        for (Group group : drawing) {
            floats += group.floats;
        }
        if (floats == 0) {
            return true;
        }
        if (floats / FLOATS_PER_TEXEL > maxTexels()) {
            return false;
        }
        ensureUploadBuffer((int) floats);
        int texel = 0;
        for (Group group : drawing) {
            group.base = texel;
            uploadBuffer.put(group.data, 0, group.floats);
            texel += group.floats / FLOATS_PER_TEXEL;
        }
        uploadBuffer.flip();
        upload(uploadBuffer);
        return true;
    }

    private static void upload(float[] data, int floats) {
        ensureUploadBuffer(floats);
        uploadBuffer.put(data, 0, floats);
        uploadBuffer.flip();
        upload(uploadBuffer);
    }

    private static void ensureUploadBuffer(int floats) {
        if (UPLOAD_ROOM.request(floats) || uploadBuffer == null) {
            if (uploadBuffer != null) {
                MemoryUtil.memFree(uploadBuffer);
            }
            uploadBuffer = MemoryUtil.memAllocFloat(UPLOAD_ROOM.capacity());
        }
        uploadBuffer.clear();
    }

    private static void upload(FloatBuffer data) {
        ensureBuffers();
        GlStateManager._glBindBuffer(GL31.GL_TEXTURE_BUFFER, instanceBuffer);
        // orphan then refill: the driver hands back fresh storage instead of stalling on the
        // previous frame's draw still reading the old contents
        GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, (long) data.remaining() * Float.BYTES, GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, 0, data);
        RenderSystem.activeTexture(GL15.GL_TEXTURE0 + INSTANCE_TEXTURE_UNIT);
        GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, instanceTexture);
        GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, instanceBuffer);
        RenderSystem.activeTexture(GL15.GL_TEXTURE0);
    }

    private static int maxTexels() {
        if (maxTexels == 0) {
            maxTexels = GL11.glGetInteger(GL31.GL_MAX_TEXTURE_BUFFER_SIZE);
        }
        return maxTexels;
    }

    /**
     * The pass order of each group the last flush that drew anything drew, in the order it drew them: how a scenario
     * sees that the batch drew at all, and that a frame's passes went out in phases.
     */
    public static int[] drawnOrdersLastFlush() {
        return DRAWN_ORDERS.toIntArray();
    }

    /** Forgets this frame's grouping; the pooled arrays stay ({@link #GROUP_POOL}). */
    private static void releaseGroups() {
        GROUP_ROOM.request(groupsUsed);
        // what a group was drawn with goes with the frame, as its key does: a reload may close either, and a material
        // holds the subject it was drawn for
        for (int i = 0; i < groupsUsed; i++) {
            Group group = GROUP_POOL.get(i);
            group.key = null;
            group.shader = null;
            group.material = null;
            group.drawnAs = null;
        }
        GROUPS.clear();
        DRAWING.clear();
        LOOSE.clear();
        groupsUsed = 0;
        queuedSoFar = 0;
    }

    /**
     * Ends the frame: what is held for the flushes shrinks to what they have needed lately ({@link ScratchCapacity}),
     * and goes once nothing is batched. After the level's flush; a group still queued keeps its storage.
     */
    public static void endFrame() {
        if (GROUP_ROOM.endFrame()) {
            int keep = Math.max(GROUP_ROOM.capacity(), groupsUsed);
            if (GROUP_POOL.size() > keep) {
                GROUP_POOL.subList(keep, GROUP_POOL.size()).clear();
            }
        }
        for (int i = groupsUsed; i < GROUP_POOL.size(); i++) {
            Group group = GROUP_POOL.get(i);
            if (group.room.endFrame()) {
                group.data = new float[0];
            }
        }
        if (UPLOAD_ROOM.endFrame()) {
            freeUploadBuffer();
            if (UPLOAD_ROOM.capacity() == 0) {
                freeInstanceBuffer();
            }
        }
    }

    private static void freeUploadBuffer() {
        if (uploadBuffer != null) {
            MemoryUtil.memFree(uploadBuffer);
            uploadBuffer = null;
        }
    }

    /** The GL side, sized to each upload, so let go only once nothing is uploaded any more. */
    private static void freeInstanceBuffer() {
        if (instanceBuffer >= 0) {
            GlStateManager._glDeleteBuffers(instanceBuffer);
            instanceBuffer = -1;
        }
        if (instanceTexture >= 0) {
            GlStateManager._deleteTexture(instanceTexture);
            instanceTexture = -1;
        }
    }

    /** Frees everything this class holds, through {@code ESRenderCaches} (logging out, re-import). */
    public static void releaseAll() {
        RenderSystem.assertOnRenderThread();
        releaseGroups();
        GROUP_POOL.clear();
        GROUP_ROOM.reset();
        UPLOAD_ROOM.reset();
        freeUploadBuffer();
        freeInstanceBuffer();
        invalidateProgramCache();
    }

    /**
     * Sets a program up for the groups after it that use it: the state and values of the first one's material, and
     * the uniforms vanilla fills, once rather than once a group — those are the frame's, not the group's.
     */
    private static void useProgram(ShaderInstance shader, DrawMaterial material, Minecraft minecraft) {
        material.applyState();
        RenderSystem.setShader(() -> shader);
        shader.setDefaultUniforms(
                VertexFormat.Mode.TRIANGLES,
                RenderSystem.getModelViewMatrix(),
                RenderSystem.getProjectionMatrix(),
                minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        material.upload(shader);
        shader.apply();
        LatePass.afterApply(material);
        bindInstanceData(shader);
    }

    /**
     * Another material on the program already in use: its state, textures and values. Every value goes up again
     * ({@code Uniform.set} always marks it dirty), the program's other uniforms stay as they were.
     */
    private static void useMaterial(ShaderInstance shader, DrawMaterial material) {
        material.applyState();
        material.upload(shader);
        shader.apply();
        LatePass.afterApply(material);
    }

    private static void drawGroup(Group group) {
        GroupKey key = group.key;
        MeshRenderData mesh = key.mesh();
        if (strideLocation >= 0) {
            GL20.glUniform1i(strideLocation, HEADER_TEXELS + group.paletteTexels);
        }
        if (baseLocation >= 0) {
            GL20.glUniform1i(baseLocation, group.base);
        }
        boolean fromPool = key.binding() == MeshRenderData.Binding.DEFORMED;
        int borrowed = 0;
        if (fromPool) {
            // the pool, bound as a storage buffer for the draw: the same buffer the compute pass
            // wrote through, with no copy in between
            borrowed = StorageBindings.at(POOL_BINDING);
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING, DeformScheduler.poolBufferId());
        }
        mesh.draw(mesh.streams().section(key.section()), key.binding(), group.instanceCount());
        if (fromPool) {
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING, borrowed);
        }
        StudioProfiler.countDraw(); // one draw call for the whole group, which is the point
        // and the always-on counter, so a scenario can prove the batching happened by comparing
        // this against the submeshes that queued (RenderPaths.count)
        RenderPaths.countDrawCall();
    }

    private static void ensureBuffers() {
        if (instanceBuffer < 0) {
            instanceBuffer = GlStateManager._glGenBuffers();
            instanceTexture = GlStateManager._genTexture();
            GlStateManager._bindTexture(0);
        }
    }

    /** Forgets the cached uniform locations: GL recycles program names (see {@code ShaderPrograms.close}). */
    public static void invalidateProgramCache() {
        boundProgram = -1;
        strideLocation = -1;
        baseLocation = -1;
        samplerLocation = -1;
    }

    /**
     * Looks up the three uniforms this class owns, and points the program's instance sampler at the frame's buffer.
     * Once a program, not once a group: the groups are drawn program by program.
     */
    private static void bindInstanceData(ShaderInstance shader) {
        int program = shader.getId();
        if (program != boundProgram) {
            boundProgram = program;
            strideLocation = GL20.glGetUniformLocation(program, "InstanceStride");
            baseLocation = GL20.glGetUniformLocation(program, "InstanceBase");
            samplerLocation = GL20.glGetUniformLocation(program, "InstanceData");
        }
        if (samplerLocation >= 0) {
            ensureBuffers(); // it may have been let go, and a flush too big for one upload binds it before uploading
            RenderSystem.activeTexture(GL15.GL_TEXTURE0 + INSTANCE_TEXTURE_UNIT);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, instanceTexture);
            GL20.glUniform1i(samplerLocation, INSTANCE_TEXTURE_UNIT);
            RenderSystem.activeTexture(GL15.GL_TEXTURE0);
        }
    }
}
