package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Draws one section of one subject <b>with the shader pack's own entity program</b>.
 *
 * <p>The whole point of the compatibility layer, and the thing that separates it from compositing
 * afterwards: our meshes go into the pack's gbuffer pass as ordinary scene geometry, so they land in
 * every render target the pack writes — albedo, normals, the material mask — and are lit by its
 * deferred stage rather than beside it. The alternative, drawing our own program into a framebuffer
 * whose other attachments the pack expects it to fill, leaves those attachments undefined for
 * exactly the pixels a character covers.
 *
 * <p>⚠️ <b>A subject at a time.</b> The pack's program knows nothing of {@code gl_InstanceID} or of
 * our instance texture, so batching is off here. That is a real cost and it is still the cheaper
 * side of the trade: the comparable case, Flywheel, disables its GPU backends entirely under a pack
 * and falls all the way back to immediate mode.
 */
public final class IrisDrawCall {

    private static final Matrix4f MODEL_VIEW = new Matrix4f();
    private static final Matrix4f SPRITE_MATRIX = new Matrix4f();
    /** The shaders already reported as drawn by the pack's entity program — said once, not built per draw. */
    private static final Set<String> DEGRADED_SHADERS = ConcurrentHashMap.newKeySet();

    /**
     * Draws that went out while Iris was building the shadow map, this frame and last.
     *
     * <p>⚠️ Counted rather than inferred: inferring it from "Iris fires no event in the shadow pass"
     * produced a wrong answer that reached doc 37, which §2.3.1 now corrects. Pixels cannot settle it
     * either — a shadow lands on ground the subject may also cover, in a colour the pack chooses.
     */
    private static int shadowDraws;

    private static int shadowDrawsLastFrame;
    /** Times this method was ENTERED during the shadow pass, whether or not a draw came out of it. */
    private static int shadowEntries;

    private static int shadowEntriesLastFrame;
    /** Passes drawn with the pack's glint program — an enchantment glint over a mesh (doc 48 §5.7). */
    private static int glintDraws;

    private static int glintDrawsLastFrame;

    private IrisDrawCall() {}

    /** How many of our draws went into the shadow map last frame. */
    public static int shadowDrawsLastFrame() {
        return shadowDrawsLastFrame;
    }

    /**
     * How many times the shadow pass reached this method last frame.
     *
     * <p>⚠️ Separate from {@link #shadowDrawsLastFrame()} because the two failures are different
     * problems with the same symptom. Zero entries means Iris never asked us — its entity list, its
     * shadow frustum, or the pack's {@code shadowEntities}. Entries without draws means we were
     * asked and declined, which is ours.
     */
    public static int shadowEntriesLastFrame() {
        return shadowEntriesLastFrame;
    }

    /** How many passes went out through the pack's glint program last frame. */
    public static int glintDrawsLastFrame() {
        return glintDrawsLastFrame;
    }

    /** Rolls the counters, from the same place {@code RenderPaths} rolls its own. */
    public static void endFrame() {
        shadowDrawsLastFrame = shadowDraws;
        shadowEntriesLastFrame = shadowEntries;
        glintDrawsLastFrame = glintDraws;
        shadowDraws = 0;
        shadowEntries = 0;
        glintDraws = 0;
    }

    /**
     * @param slot the subject's deformed vertices, or null for rigid geometry. ⚠️ A skinned subject
     *             with no slot cannot be drawn here at all — see the return.
     * @return false when this subject cannot go through the pack's program, and the caller must take
     *         another path. The caller must honour it: drawing nothing is the one outcome that looks
     *         like a bug in somebody else's mod.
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
        // asked once: the two counters have to agree about which pass this was, or "entries >= draws"
        // stops being an invariant and the two stop being comparable
        boolean shadowPass = IrisCompat.isShadowPass();
        if (shadowPass) {
            shadowEntries++;
        }
        // A skinned mesh reaches a pack's program as final vertices or not at all: its vertex shader
        // has no palette, no joints and no idea the geometry moves. DeformPolicy forces caching on
        // under a pack precisely so this is reachable, but the pool can still be full.
        if (skinned && slot == null) {
            IrisCompat.degrade(
                    "skinned_without_slot",
                    "a skinned mesh could not get a deformation "
                            + "pool slot, so it is drawn without the pack's shading — raise "
                            + "rendering.deformPoolBudgetMiB in entitystudio-client.toml");
            return false;
        }
        // ⚠️ The pack's program, not the material's: a pack takes over every program it draws with,
        // vanilla's own included, so what our shader declares here is only which of the pack's
        // programs it means and which of its textures and colours that program gets (doc 48 §5.3)
        boolean glint = material.program().pack() == ShaderProgram.PackProgram.GLINT;
        if (glint && shadowPass) {
            // a glint lights a surface; it casts nothing — vanilla's never reaches the shadow map, and Iris
            // has no shadow key for one. Drawn, as far as the caller is concerned: there is nothing to draw.
            return true;
        }
        ShaderInstance shader = glint ? IrisCompat.glintShader() : IrisCompat.entityShader(material.blends());
        if (shader == null) {
            return false;
        }
        if (!glint
                && !material.program().wholeUnderPack()
                && DEGRADED_SHADERS.add(material.shader().id())) {
            IrisCompat.degrade(
                    "shader_" + material.shader().id(),
                    "the shader '" + material.shader().id()
                            + "' is drawn by the pack's entity program — its own GLSL does not run under a pack, only "
                            + "its main texture and tint reach the screen");
        }
        // ⚠️ Iris masks colour and depth while a shader it does not manage is applied. If that lock
        // is still held, every draw below writes nothing at all — silently, and only under a pack.
        IrisCompat.unlockDepthColorIfLocked();

        Minecraft minecraft = Minecraft.getInstance();
        ResolvedTexture texture = material.packTexture();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();

        material.applyState();
        // ⚠️ A pack samples the mesh's own UVs, with no rectangle to map them into — so an atlas
        // sprite (an armor trim) reaches it as a texture matrix, which is what a pack's
        // `gl_TextureMatrix[0] * gl_MultiTexCoord0` reads (Iris fills it from this). A pack that
        // samples the bare UVs shows the whole atlas there; vanilla's own trims avoid it by writing
        // remapped UVs into the vertices, which a shared vertex buffer cannot.
        boolean spriteMatrix = !glint && !texture.isWhole();
        if (spriteMatrix) {
            RenderSystem.setTextureMatrix(SPRITE_MATRIX
                    .translation(texture.u0(), texture.v0(), 0f)
                    .scale(texture.u1() - texture.u0(), texture.v1() - texture.v0(), 1f));
        }
        int textureId = texture.prepare(minecraft.getTextureManager()).getId();
        RenderSystem.setShaderTexture(0, textureId);
        RenderSystem.setShader(() -> shader);

        // ⚠️⚠️⚠️ The subject's transform is folded into ModelViewMat here, which is the OPPOSITE of
        // what our own programs do (they keep it in ModelMat so the fog distance is measured in the
        // right space). It has to be: the pack's vertex shader is written against the fixed-function
        // builtins — ftransform(), gl_ModelViewMatrix, gl_NormalMatrix — and there is no second
        // matrix in that vocabulary to put a model transform in.
        //
        // ⭐ And it stays correct, which is not obvious. A pack recovers world space with
        // `gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex`, and gbufferModelViewInverse is
        // the inverse of the CAMERA matrix specifically, not of whatever we put in ModelViewMat. So
        // as long as `gl_ModelViewMatrix * gl_Vertex` is a true view-space position — and folding
        // the model in is exactly what makes it one — the round trip lands in the right place.
        // gl_NormalMatrix picks up the model rotation for the same reason, which is also correct.
        MODEL_VIEW.set(RenderSystem.getModelViewMatrix()).mul(pose.pose());
        shader.setDefaultUniforms(
                VertexFormat.Mode.TRIANGLES, MODEL_VIEW, RenderSystem.getProjectionMatrix(), minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        shader.setSampler("Sampler0", textureId);

        var colorModulator = shader.getUniform("ColorModulator");
        if (colorModulator != null) {
            colorModulator.set(material.r(), material.g(), material.b(), material.a());
        }

        // applies the program AND, for an Iris shader, binds the framebuffer holding every render
        // target the pack's entity program declares — which is the reason this path exists
        shader.apply();

        int geometrySource = slot != null ? DeformScheduler.poolBufferId() : data.geometryBuffer();
        int geometryVertex = slot != null ? slot.offset() : 0;
        boolean drawn = IrisMeshCache.get(mesh, data)
                .draw(
                        section,
                        shader.getId(),
                        geometrySource,
                        geometryVertex,
                        packedLight,
                        packedOverlay,
                        sortedIndices,
                        IrisCompat.itemId(material.packItem()));
        if (drawn && shadowPass) {
            shadowDraws++;
        }
        if (drawn && glint) {
            glintDraws++;
        }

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
