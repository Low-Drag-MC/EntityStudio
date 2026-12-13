package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.Winding;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.light.LevelLightVolume;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Draws one section of one subject with the shader pack's own entity program.
 *
 * <p>Our meshes go into the pack's gbuffer pass as ordinary scene geometry, so they land in every render target the
 * pack writes (albedo, normals, the material mask) and are lit by its deferred stage. The rejected alternative,
 * drawing our own program into a framebuffer whose other attachments the pack expects it to fill, leaves those
 * attachments undefined for exactly the pixels a character covers.
 *
 * <p>A subject at a time: the pack's program knows nothing of {@code gl_InstanceID} or our instance texture, so
 * batching is off here. A real cost, and still the cheaper side of the trade: Flywheel disables its GPU backends
 * entirely under a pack and falls back to immediate mode.
 */
public final class IrisDrawCall {

    private static final Matrix4f MODEL_VIEW = new Matrix4f();
    private static final Matrix4f SPRITE_MATRIX = new Matrix4f();
    /** The shaders already reported as drawn by the pack's entity program — said once, not built per draw. */
    private static final Set<String> DEGRADED_SHADERS = ConcurrentHashMap.newKeySet();

    /**
     * Draws that went out while Iris was building the shadow map, this frame and last.
     *
     * <p>Counted rather than inferred: inferring it from "Iris fires no event in the shadow pass" gave a wrong answer
     * (doc 37 §2.3.1). Pixels cannot settle it either: a shadow lands on ground the subject may also cover, in a
     * colour the pack chooses.
     */
    private static int shadowDraws;

    private static int shadowDrawsLastFrame;
    /** Times this method was entered during the shadow pass, whether or not a draw came out of it. */
    private static int shadowEntries;

    private static int shadowEntriesLastFrame;
    /** Passes drawn with the pack's glint program — an enchantment glint over a mesh (doc 48 §5.7). */
    private static int glintDraws;

    private static int glintDrawsLastFrame;
    /** Glows drawn over their passes with the pack's glowing-eyes program ({@link DrawMaterial#packGlow()}). */
    private static int glowDraws;

    private static int glowDrawsLastFrame;
    /** Of those, the ones {@link IrisBatch} drew. */
    private static int batchedGlowDraws;

    private static int batchedGlowDrawsLastFrame;

    private IrisDrawCall() {}

    /** How many of our draws went into the shadow map last frame. */
    public static int shadowDrawsLastFrame() {
        return shadowDrawsLastFrame;
    }

    /**
     * How many times the shadow pass reached this method last frame.
     *
     * <p>Separate from {@link #shadowDrawsLastFrame()} because the two failures have the same symptom. Zero entries
     * means Iris never asked us (its entity list, its shadow frustum, or the pack's {@code shadowEntities}); entries
     * without draws means we were asked and declined, which is ours.
     */
    public static int shadowEntriesLastFrame() {
        return shadowEntriesLastFrame;
    }

    /** How many passes went out through the pack's glint program last frame. */
    public static int glintDrawsLastFrame() {
        return glintDrawsLastFrame;
    }

    /** How many glows went out through the pack's glowing-eyes program last frame. */
    public static int glowDrawsLastFrame() {
        return glowDrawsLastFrame;
    }

    /** How many of {@link #glowDrawsLastFrame()} went out with a batch. */
    public static int batchedGlowDrawsLastFrame() {
        return batchedGlowDrawsLastFrame;
    }

    /** The same counters for what {@link IrisBatch} takes: entered when queued, drawn when it goes out. */
    static void countBatchedEntry(boolean shadowPass) {
        if (shadowPass) {
            shadowEntries++;
        }
    }

    static void countBatchedDraws(boolean shadowPass, boolean glint, boolean glow, int subjects) {
        if (shadowPass) {
            shadowDraws += subjects;
        }
        if (glint) {
            glintDraws += subjects;
        }
        if (glow) {
            glowDraws += subjects;
            batchedGlowDraws += subjects;
        }
    }

    /** Rolls the counters, from the same place {@code RenderPaths} rolls its own. */
    public static void endFrame() {
        shadowDrawsLastFrame = shadowDraws;
        shadowEntriesLastFrame = shadowEntries;
        glintDrawsLastFrame = glintDraws;
        glowDrawsLastFrame = glowDraws;
        batchedGlowDrawsLastFrame = batchedGlowDraws;
        shadowDraws = 0;
        shadowEntries = 0;
        glintDraws = 0;
        glowDraws = 0;
        batchedGlowDraws = 0;
        IrisPbrBindings.endFrame();
    }

    /**
     * @param slot the subject's deformed vertices, or null for rigid geometry. A skinned subject with no slot cannot
     *             be drawn here at all (see the return).
     * @return false when this subject cannot go through the pack's program, and the caller must then take another
     *         path: drawing nothing is the one outcome that looks like a bug in somebody else's mod.
     */
    public static boolean draw(
            Mesh mesh,
            MeshRenderData data,
            MeshSection section,
            boolean skinned,
            @Nullable DeformPool.Slot slot,
            PoseStack.Pose pose,
            DrawMaterial material,
            int packedLight,
            int packedOverlay,
            int sortedIndices) {
        // asked once: both counters must agree about which pass this was, or "entries >= draws" stops
        // being an invariant
        boolean shadowPass = IrisCompat.isShadowPass();
        if (shadowPass) {
            shadowEntries++;
        }
        // A skinned mesh reaches a pack's program as final vertices or not at all: its vertex shader
        // has no palette and no joints. DeformPolicy forces caching on under a pack so this is
        // reachable, but the pool can still be full.
        if (skinned && slot == null) {
            IrisCompat.degrade(
                    "skinned_without_slot",
                    "a skinned mesh could not get a deformation "
                            + "pool slot, so it is drawn without the pack's shading — raise "
                            + "rendering.deformPoolBudgetMiB in es-client.toml");
            return false;
        }
        // The pack's program, not the material's: a pack takes over every program it draws with,
        // vanilla's included, so our shader only declares which of the pack's programs it means and
        // which of its textures and colours that program gets (doc 48 §5.3)
        ShaderProgram.PackProgram packKind = material.packKind();
        boolean glint = packKind == ShaderProgram.PackProgram.GLINT;
        boolean unlit = packKind == ShaderProgram.PackProgram.UNLIT;
        if ((glint || material.isPackGlow()) && shadowPass) {
            // a glint never casts, vanilla's included, nor a glow
            return true;
        }
        ShaderInstance shader =
                switch (packKind) {
                    case GLINT -> IrisCompat.glintShader();
                    case UNLIT -> IrisCompat.unlitShader();
                    // a pass of our own program comes here for its shadow alone: the pack's shadow program casts it
                    case ENTITIES, OWN -> IrisCompat.entityShader(material.blends());
                };
        if (shader == null) {
            return false;
        }
        if (!glint
                && packKind != ShaderProgram.PackProgram.OWN
                && !material.program().wholeUnderPack()
                && DEGRADED_SHADERS.add(material.shader().id())) {
            IrisCompat.degrade(
                    "shader_" + material.shader().id(),
                    "the shader '" + material.shader().id()
                            + "' is drawn by the pack's entity program — its own GLSL does not run under a pack, only "
                            + "its main texture and tint reach the screen");
        }
        // Iris masks colour and depth while a shader it does not manage is applied; if that lock is
        // still held, every draw below silently writes nothing.
        IrisCompat.unlockDepthColorIfLocked();

        Minecraft minecraft = Minecraft.getInstance();
        ResolvedTexture texture = material.packTexture();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();

        material.applyState();
        // A pack samples the mesh's own UVs with no rectangle to map them into, so an atlas sprite
        // (an armor trim) reaches it as a texture matrix, which a pack's
        // `gl_TextureMatrix[0] * gl_MultiTexCoord0` reads (Iris fills it from this). A pack that
        // samples the bare UVs shows the whole atlas there; vanilla's trims avoid it by writing
        // remapped UVs into the vertices, which a shared vertex buffer cannot.
        boolean spriteMatrix = !glint && !texture.isWhole();
        if (spriteMatrix) {
            RenderSystem.setTextureMatrix(SPRITE_MATRIX
                    .translation(texture.u0(), texture.v0(), 0f)
                    .scale(texture.u1() - texture.u0(), texture.v1() - texture.v0(), 1f));
        }
        int normalTexId = glint || unlit || shadowPass
                ? 0
                : IrisPbrBindings.prepare(material.packNormal(), minecraft.getTextureManager());
        int specularTexId = glint || unlit || shadowPass
                ? 0
                : IrisPbrBindings.prepare(material.packSpecular(), minecraft.getTextureManager());
        int textureId = texture.prepare(minecraft.getTextureManager()).getId();
        RenderSystem.setShaderTexture(0, textureId);
        RenderSystem.setShader(() -> shader);

        // The subject's transform is folded into ModelViewMat here, the opposite of our own programs
        // (they keep it in ModelMat so the fog distance is measured in the right space). It has to
        // be: the pack's vertex shader is written against the fixed-function builtins (ftransform(),
        // gl_ModelViewMatrix, gl_NormalMatrix), which have no second matrix for a model transform.
        //
        // It stays correct, which is not obvious: a pack recovers world space with
        // `gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex`, and gbufferModelViewInverse is
        // the inverse of the camera matrix, not of whatever we put in ModelViewMat. Folding the model
        // in is what makes `gl_ModelViewMatrix * gl_Vertex` a true view-space position, so the round
        // trip lands in the right place; gl_NormalMatrix picks up the model rotation correctly too.
        MODEL_VIEW.set(RenderSystem.getModelViewMatrix()).mul(pose.pose());
        shader.setDefaultUniforms(
                VertexFormat.Mode.TRIANGLES, MODEL_VIEW, RenderSystem.getProjectionMatrix(), minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        shader.setSampler("Sampler0", textureId);

        var colorModulator = shader.getUniform("ColorModulator");
        if (colorModulator != null) {
            colorModulator.set(material.r(), material.g(), material.b(), material.a());
        }

        int geometrySource = slot != null ? DeformScheduler.poolBufferId() : data.geometryBuffer();
        int geometryVertex = slot != null ? slot.offset() : 0;
        int light = unlit ? LightTexture.FULL_BRIGHT : packedLight & ~LevelLightVolume.PER_VERTEX;
        // lit where its vertices are (doc 82): their light written now, a dispatch having a program of its own
        long lightOffset = -1;
        if (!unlit && !shadowPass && (packedLight & LevelLightVolume.PER_VERTEX) != 0) {
            lightOffset = IrisVertexLight.write(
                    geometrySource,
                    geometryVertex,
                    data.streams().vertexCount(),
                    pose.pose(),
                    pose.normal(),
                    packedLight);
        }
        int lightBuffer = lightOffset >= 0 ? IrisVertexLight.buffer() : 0;

        // applies the program and, for an Iris shader, binds the framebuffer holding every render
        // target the pack's entity program declares, which is the reason this path exists
        shader.apply();
        if (unlit && !shadowPass && !material.isPackGlow()) {
            // a glow keeps the pack's blend for glowing eyes, additive unless the pack names another
            IrisCompat.releaseProgramBlend();
        }
        IrisPbrBindings.apply(shader.getId(), normalTexId, specularTexId);

        // a morphed subject's own copy gives only its deformed positions and normals; the rest is the mesh's, held by
        // the shared data, which outlives a copy released frames after its weights go back to zero
        MeshRenderData shared = MeshRenderCache.get(mesh);
        IrisMeshData irisMesh = IrisMeshCache.get(mesh, shared != null ? shared : data);
        int item = IrisCompat.itemId(material.packItem());
        boolean mirrored = Winding.mirrored(pose.pose());
        Winding.begin(mirrored);
        Uniform turned = PackBackFaces.back(material, shader, shadowPass, sortedIndices >= 0, mirrored);
        boolean drawn = irisMesh.draw(
                section,
                shader.getId(),
                geometrySource,
                geometryVertex,
                light,
                lightBuffer,
                lightOffset,
                packedOverlay,
                sortedIndices,
                item);
        if (turned != null) {
            PackBackFaces.front(turned, mirrored);
            irisMesh.draw(
                    section,
                    shader.getId(),
                    geometrySource,
                    geometryVertex,
                    light,
                    lightBuffer,
                    lightOffset,
                    packedOverlay,
                    sortedIndices,
                    item);
        }
        Winding.end(mirrored);
        if (drawn && shadowPass) {
            shadowDraws++;
        }
        if (drawn && glint) {
            glintDraws++;
        }
        if (drawn && material.isPackGlow()) {
            glowDraws++;
        }

        IrisPbrBindings.restore();
        shader.clear();
        if (spriteMatrix) {
            RenderSystem.resetTextureMatrix();
        }
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        material.clearState();
        return drawn;
    }
}
