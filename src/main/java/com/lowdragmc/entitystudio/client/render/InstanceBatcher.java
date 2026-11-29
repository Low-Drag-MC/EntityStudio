package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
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
 * <p>Only the world path enqueues here. The editor draws through {@link MeshDrawCall} one submesh at a time (the same
 * shader and palette, not batched), because a GUI scene never reaches the per-frame flush this needs (see
 * {@code PrefabRenderContext}). Left that way on purpose (doc 17): one subject does not need batching, and sharing the
 * shader is what stops a preview from disagreeing with the game.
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
        private int floats;
        private int paletteTexels = -1;
        /** The first instance's material: everything but its tint is the whole group's, by the key. */
        private DrawMaterial material;

        /** {@link #paletteTexels} is only meaningful once something has been written. */
        int instanceCount() {
            return floats == 0 ? 0 : floats / ((HEADER_TEXELS + paletteTexels) * FLOATS_PER_TEXEL);
        }
    }

    private static final Map<GroupKey, Group> GROUPS = new LinkedHashMap<>();

    /**
     * Groups from previous frames, kept for their arrays. {@link #GROUPS} is still cleared every frame: a key holds a
     * {@link MeshRenderData} a reload may have closed, so only the storage, which has no identity, survives.
     */
    private static final List<Group> GROUP_POOL = new ArrayList<>();

    private static int groupsUsed;
    /** The pass order of each group the last flush drew, in drawing order ({@link #drawnOrdersLastFlush()}). */
    private static final IntArrayList DRAWN_ORDERS = new IntArrayList();

    private static FloatBuffer uploadBuffer;
    private static int instanceBuffer = -1;
    private static int instanceTexture = -1;
    private static int strideLocation = -1;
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
        // straight into the group's own storage, growing it by doubling; no per-instance array
        int needed = (HEADER_TEXELS + paletteTexels) * FLOATS_PER_TEXEL;
        if (group.data.length < group.floats + needed) {
            group.data =
                    Arrays.copyOf(group.data, Math.max(group.floats + needed, Math.max(group.data.length * 2, 1024)));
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
        return group;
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
        if (GROUPS.isEmpty()) {
            return;
        }
        if (!isAvailable()) {
            releaseGroups();
            return;
        }
        DRAWN_ORDERS.clear();
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();

        // By pass, then by queueing. Groups are keyed in the order they were first queued, and a
        // subject's overlay can join a group an earlier subject opened before this subject's own base
        // group was; drawn in that order, the glint lands before the armor under it and is painted
        // over. Every first pass of the frame goes out before any second one (doc 48 §5.4).
        int lastOrder = 0;
        for (Group group : GROUPS.values()) {
            lastOrder = Math.max(lastOrder, group.material.order());
        }
        for (int order = 0; order <= lastOrder; order++) {
            for (var entry : GROUPS.entrySet()) {
                Group group = entry.getValue();
                if (group.material.order() != order) {
                    continue;
                }
                // the program follows the group, not the frame: a batch of static props and a batch
                // of characters are queued side by side and go out one after the other
                ShaderPrograms.Variant variant =
                        ShaderPrograms.Variant.of(entry.getKey().binding(), true);
                DrawMaterial material = group.material;
                ShaderInstance shader = material.resolveShader(variant);
                if (shader == null) {
                    material = material.asLit(MaterialDrawContext.NONE);
                    shader = material.resolveShader(variant);
                }
                if (shader != null) {
                    drawGroup(shader, entry.getKey(), group, material, minecraft);
                    DRAWN_ORDERS.add(order);
                }
            }
        }

        releaseGroups();
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.enableCull();
        RenderSystem.enableBlend();
        RenderSystem.activeTexture(GL15.GL_TEXTURE0);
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
        GROUPS.clear();
        groupsUsed = 0;
    }

    /**
     * Frees everything this class holds, through {@code ESRenderCaches} (logging out, re-import). The pooled arrays
     * are bounded by the busiest frame.
     */
    public static void releaseAll() {
        RenderSystem.assertOnRenderThread();
        releaseGroups();
        GROUP_POOL.clear();
        if (uploadBuffer != null) {
            MemoryUtil.memFree(uploadBuffer);
            uploadBuffer = null;
        }
        if (instanceBuffer >= 0) {
            GlStateManager._glDeleteBuffers(instanceBuffer);
            instanceBuffer = -1;
        }
        if (instanceTexture >= 0) {
            GlStateManager._deleteTexture(instanceTexture);
            instanceTexture = -1;
        }
        invalidateProgramCache();
    }

    private static void drawGroup(
            ShaderInstance shader, GroupKey key, Group group, DrawMaterial material, Minecraft minecraft) {
        MeshRenderData mesh = key.mesh();
        if (group.floats == 0) {
            return;
        }
        int strideTexels = HEADER_TEXELS + group.paletteTexels;
        int floats = group.floats;
        if (uploadBuffer == null || uploadBuffer.capacity() < floats) {
            if (uploadBuffer != null) {
                MemoryUtil.memFree(uploadBuffer);
            }
            uploadBuffer = MemoryUtil.memAllocFloat(Math.max(floats, 4096));
        }
        uploadBuffer.clear();
        uploadBuffer.put(group.data, 0, floats);
        uploadBuffer.flip();

        ensureBuffers();
        GlStateManager._glBindBuffer(GL31.GL_TEXTURE_BUFFER, instanceBuffer);
        // orphan then refill: the driver hands back fresh storage instead of stalling on the
        // previous frame's draw still reading the old contents
        GL15.glBufferData(GL31.GL_TEXTURE_BUFFER, (long) floats * Float.BYTES, GL15.GL_STREAM_DRAW);
        GL15.glBufferSubData(GL31.GL_TEXTURE_BUFFER, 0, uploadBuffer);

        // the group's state and values, from the material every instance in it shares (the key made
        // sure of that, as this is set once for all of them); the tint is per instance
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
        if (IrisCompat.isUsingShaderPack()) {
            // Iris's MixinShaderInstance locks depth/color on non-Iris shaders; unlock after apply()
            // so IrisCustomPass instanced batches actually write to the offscreen HDR FBO + shared depth.
            IrisCompat.unlockDepthColorIfLocked();
            material.applyState();
        }

        bindInstanceData(shader, strideTexels);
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
        shader.clear();
        material.clearState();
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
        samplerLocation = -1;
    }

    /** Looks up the two uniforms this class owns, remembering them for the next group. */
    private static void bindInstanceData(ShaderInstance shader, int strideTexels) {
        int program = shader.getId();
        if (program != boundProgram) {
            boundProgram = program;
            strideLocation = GL20.glGetUniformLocation(program, "InstanceStride");
            samplerLocation = GL20.glGetUniformLocation(program, "InstanceData");
        }
        if (strideLocation >= 0) {
            GL20.glUniform1i(strideLocation, strideTexels);
        }
        if (samplerLocation >= 0) {
            RenderSystem.activeTexture(GL15.GL_TEXTURE0 + INSTANCE_TEXTURE_UNIT);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, instanceTexture);
            GL31.glTexBuffer(GL31.GL_TEXTURE_BUFFER, GL30.GL_RGBA32F, instanceBuffer);
            GL20.glUniform1i(samplerLocation, INSTANCE_TEXTURE_UNIT);
            RenderSystem.activeTexture(GL15.GL_TEXTURE0);
        }
    }
}
