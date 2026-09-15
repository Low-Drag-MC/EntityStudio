package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.runtime.StudioProfiler;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collects every draw of a frame and issues one call per (mesh section, material) group
 * (design doc 08 §4).
 *
 * <p>Rigid and deformed geometry both come through here and are grouped the same way — a crowd of
 * props and a crowd of characters differ only in whether a bone palette rides along in the
 * per-instance data and which program reads it.
 *
 * <p>The non-instanced path already got the per-entity cost down to ~3µs, all of it per-draw
 * overhead rather than geometry: binding a shader, re-uploading its whole uniform set, and issuing
 * a draw, N times over. Instancing removes the N. What it needs in exchange is that per-entity data
 * stop being uniforms — hence the buffer texture, which is the one place per-instance data can live
 * and still be reachable from a vertex shader on Minecraft's GL baseline.
 *
 * <p><b>Only the world path enqueues here.</b> The editor draws through {@link MeshDrawCall}
 * one submesh at a time — the same GPU shader and the same palette, just not batched, because a GUI
 * scene never reaches the per-frame flush this needs (see {@code PrefabRenderContext}). Design doc
 * 17 left that alone deliberately: one subject does not need batching, and both hosts already share
 * the shader, which is what stops a preview from disagreeing with the game.
 */
public final class InstanceBatcher {

    /** Texels of per-instance data before the palette: 3 model rows + tint + light/overlay. */
    private static final int HEADER_TEXELS = 5;
    private static final int FLOATS_PER_TEXEL = 4;
    /** Texture unit for the instance buffer; vanilla owns 0, 1 and 2. */
    private static final int INSTANCE_TEXTURE_UNIT = 3;
    /** Storage buffer binding for the deformation pool, matching es_deformed_instanced.vsh. */
    private static final int POOL_BINDING = 4;

    /**
     * What can go out in one call: one section of one mesh's buffers, under one material's state.
     *
     * <p>⚠️ The <b>mesh</b> is part of the key and not just the section, because a morphed renderer
     * draws a private copy of the same section — same geometry by value, different buffers — and
     * merging those two would draw the crowd with one entity's face.
     *
     * <p>⚠️ And the material's <b>state</b> is in the key, not only its texture. Blending, culling
     * and the alpha cutoff are set once per call, so two instances that disagree about any of them
     * cannot share one — batching them would silently give the whole group the first one's answer.
     */
    private record GroupKey(MeshRenderData mesh, int section, ResourceLocation texture,
                            BlendMode blend, boolean twoSided, float cutoff,
                            MeshRenderData.Binding binding) {

        static GroupKey of(MeshRenderData mesh, MeshSection section, DrawMaterial material,
                           MeshRenderData.Binding binding) {
            return new GroupKey(mesh, section.index(), material.texture(), material.blend(),
                    material.twoSided(), material.cutoff(), binding);
        }
    }

    /**
     * One group's per-instance data, packed end to end.
     *
     * <p>⚠️ A growable array rather than a list of per-instance arrays, and the Group itself is
     * recycled ({@link #takeGroup()}), so a steady scene allocates <b>nothing</b> here after the
     * first few frames. It used to be a {@code float[]} per instance per frame: a 24-bone character
     * is 77 texels, so 1497 of them made 1.8 MB of garbage every frame, at 100 fps.
     */
    private static final class Group {
        private float[] data = new float[0];
        private int floats;
        private int paletteTexels = -1;

        int instanceCount() {
            int stride = (HEADER_TEXELS + paletteTexels) * FLOATS_PER_TEXEL;
            return stride <= 0 ? 0 : floats / stride;
        }
    }

    private static final Map<GroupKey, Group> GROUPS = new LinkedHashMap<>();

    /**
     * Groups from previous frames, kept for their arrays.
     *
     * <p>⚠️ {@link #GROUPS} is still cleared every frame — the <b>keys</b> must not survive, because
     * one of them holds a {@link MeshRenderData} that a resource reload may have closed. What
     * survives is the storage, which has no identity and nothing to go stale.
     */
    private static final List<Group> GROUP_POOL = new ArrayList<>();
    private static int groupsUsed;

    private static FloatBuffer uploadBuffer;
    private static int instanceBuffer = -1;
    private static int instanceTexture = -1;
    private static int strideLocation = -1;
    private static int samplerLocation = -1;
    private static int boundProgram = -1;
    private static boolean warnedStrideMismatch;

    private InstanceBatcher() {
    }

    /** True when instanced drawing is usable; callers fall back to the per-draw path otherwise. */
    public static boolean isAvailable() {
        return ESShaders.instanced() != null && ESShaders.meshInstanced() != null;
    }

    /**
     * Queues one instance. Nothing is drawn until {@link #flush()}.
     *
     * @param modelMatrix the model transform for this instance, camera-relative
     * @param palette     the bone matrices, or null for rigid geometry — which is what a static prop
     *                    is, and what every section of a rigged model that carries no weights is
     */
    public static void enqueue(MeshRenderData mesh, MeshSection section, DrawMaterial material,
                               Matrix4f modelMatrix,
                               @org.jetbrains.annotations.Nullable SkinPalette palette,
                               @org.jetbrains.annotations.Nullable DeformPool.Slot slot,
                               int packedLight, int packedOverlay) {
        // ⚠️ A subject already deformed into the pool carries NO palette here — the palette did its
        // work in the compute pass. For a twenty-five bone rig that is six texels an instance rather
        // than eighty, uploaded every frame, and it is the second saving of the deformation path
        // after not skinning the same vertex once per pass.
        MeshRenderData.Binding binding = slot != null ? MeshRenderData.Binding.DEFORMED
                : palette != null ? MeshRenderData.Binding.SKINNED : MeshRenderData.Binding.RIGID;
        Group group = GROUPS.computeIfAbsent(GroupKey.of(mesh, section, material, binding),
                key -> takeGroup());
        float r = material.r();
        float g = material.g();
        float b = material.b();
        float a = material.a();
        int paletteTexels = binding == MeshRenderData.Binding.SKINNED ? palette.size() * 3
                : binding == MeshRenderData.Binding.DEFORMED ? 1 : 0;
        if (group.paletteTexels < 0) {
            group.paletteTexels = paletteTexels;
        } else if (group.paletteTexels != paletteTexels) {
            // the group's stride is latched from its first instance, so a second palette of a
            // different size would be uploaded at the wrong offsets and skin the whole batch with
            // garbage. Reachable now that one submesh can be enqueued by two prefab instances
            // bound to different skeletons — drop the odd one out rather than corrupt the batch.
            if (!warnedStrideMismatch) {
                warnedStrideMismatch = true;
                EntityStudio.LOGGER.warn("[instancing] palette size {} does not match the {} this "
                        + "mesh was first queued with — instance dropped", paletteTexels, group.paletteTexels);
            }
            return;
        }
        // straight into the group's own storage, growing it by doubling — no per-instance array
        int needed = (HEADER_TEXELS + paletteTexels) * FLOATS_PER_TEXEL;
        if (group.data.length < group.floats + needed) {
            group.data = Arrays.copyOf(group.data,
                    Math.max(group.floats + needed, Math.max(group.data.length * 2, 1024)));
        }
        float[] data = group.data;
        int at = group.floats;
        // model matrix as three affine rows; JOML's mNM is column N, row M
        at = putRow(data, at, modelMatrix.m00(), modelMatrix.m10(), modelMatrix.m20(), modelMatrix.m30());
        at = putRow(data, at, modelMatrix.m01(), modelMatrix.m11(), modelMatrix.m21(), modelMatrix.m31());
        at = putRow(data, at, modelMatrix.m02(), modelMatrix.m12(), modelMatrix.m22(), modelMatrix.m32());
        at = putRow(data, at, r, g, b, a);
        at = putRow(data, at, packedLight & 0xFFFF, packedLight >> 16 & 0xFFFF,
                packedOverlay & 0xFFFF, packedOverlay >> 16 & 0xFFFF);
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
        // ⚠️ The uniform-location cache is only good within a frame — see bindInstanceData
        boundProgram = -1;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();

        for (var entry : GROUPS.entrySet()) {
            // the program follows the group, not the frame: a batch of static props and a batch of
            // characters are queued side by side and go out one after the other
            ShaderInstance shader = switch (entry.getKey().binding()) {
                case SKINNED -> ESShaders.instanced();
                case DEFORMED -> ESShaders.deformedInstanced();
                case RIGID -> ESShaders.meshInstanced();
            };
            if (shader != null) {
                drawGroup(shader, entry.getKey(), entry.getValue(), minecraft);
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
     * Forgets this frame's grouping and hands every group back to the pool.
     *
     * <p>⚠️ The keys go, the storage stays. A key holds a {@link MeshRenderData} that a resource
     * reload may close, so keeping one across a frame would be keeping a reference to a deleted
     * buffer; the arrays behind the groups have no identity and nothing to go stale.
     */
    private static void releaseGroups() {
        GROUPS.clear();
        groupsUsed = 0;
    }

    /**
     * Frees everything this class holds — through {@code ESRenderCaches}, on logout and re-import.
     *
     * <p>⚠️ Nothing used to free any of it. The instance buffer, its texture and the native upload
     * buffer were allocated on first draw and held for the life of the process; they are singletons
     * so it never grew, which is exactly why it went unnoticed. The pooled group arrays are the new
     * arrival and the reason this got written: they are bounded by the busiest frame the session
     * ever had, and a player who leaves a two-thousand-mob world should not still be holding it.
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
        boundProgram = -1;
        strideLocation = -1;
        samplerLocation = -1;
    }

    private static void drawGroup(ShaderInstance shader, GroupKey key, Group group, Minecraft minecraft) {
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

        // the group's state, from the material every instance in it shares — the key made sure of
        // that, because this is set once and applies to all of them
        new DrawMaterial(key.texture(), 1f, 1f, 1f, 1f, key.blend(), key.twoSided(), key.cutoff())
                .applyState();

        RenderSystem.setShaderTexture(0, key.texture());
        RenderSystem.setShader(() -> shader);
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES,
                RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(),
                minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        shader.setSampler("Sampler0", minecraft.getTextureManager().getTexture(key.texture()).getId());
        var alphaCutoff = shader.getUniform("AlphaCutoff");
        if (alphaCutoff != null) {
            alphaCutoff.set(key.cutoff());
        }
        shader.apply();

        bindInstanceData(shader, strideTexels);
        if (key.binding() == MeshRenderData.Binding.DEFORMED) {
            // the pool, bound as a storage buffer for the draw — the same buffer the compute pass
            // wrote through, with no copy in between
            GL30.glBindBufferBase(GL43.GL_SHADER_STORAGE_BUFFER, POOL_BINDING,
                    DeformScheduler.poolBufferId());
        }
        mesh.draw(mesh.streams().section(key.section()), key.binding(), group.instanceCount());
        StudioProfiler.countDraw();   // ONE draw call for the whole group — that is the point
        // and the always-on counter says the same thing, so a scenario can prove the batching
        // happened by comparing this against the submeshes that queued (RenderPaths.count)
        RenderPaths.countDrawCall();
        shader.clear();
    }

    private static void ensureBuffers() {
        if (instanceBuffer < 0) {
            instanceBuffer = GlStateManager._glGenBuffers();
            instanceTexture = GlStateManager._genTexture();
            GlStateManager._bindTexture(0);
        }
    }

    /**
     * Looks up the two uniforms this class owns, remembering them for the next group.
     *
     * <p>⚠️ The cache is keyed on the GL program id and <b>GL recycles program ids</b>: a resource
     * reload deletes our six programs and creates six more, and the new ones can be handed the same
     * names. So the key is only trustworthy within one frame, and {@link #flush()} clears it at the
     * start of every one. The saving that matters — not looking these up once per group — is kept;
     * what is given up is two {@code glGetUniformLocation} calls per program per frame.
     */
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
