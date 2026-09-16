package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.deform.DeformPool;
import com.lowdragmc.entitystudio.client.render.deform.DeformScheduler;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.client.render.mesh.MeshSection;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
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

    /**
     * Draws that went out while Iris was building the shadow map, this frame and last.
     *
     * <p>⚠️⚠️⚠️ <b>Counted rather than inferred, because inferring it produced a wrong answer that
     * reached a design document.</b> Iris does not fire {@code RenderLevelStageEvent} in the shadow
     * pass on NeoForge — true, and from it the conclusion "so our meshes cast no shadow" was drawn,
     * which is false: only the batched flush lives on that event, and under a shader pack batching
     * is off, so every draw comes from the entity renderer — which {@code ShadowRenderer} calls
     * through {@code EntityRenderDispatcher}.
     *
     * <p>Pixels cannot answer this cleanly either: a shadow lands on ground the subject may also
     * cover, under a pack that decides for itself how dark it is. Whether we were <i>asked to draw
     * into the shadow map</i> is a fact about this frame, and this is it.
     */
    private static int shadowDraws;
    private static int shadowDrawsLastFrame;
    /** Times this method was ENTERED during the shadow pass, whether or not a draw came out of it. */
    private static int shadowEntries;
    private static int shadowEntriesLastFrame;

    private IrisDrawCall() {
    }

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

    /** Rolls the counters, from the same place {@code RenderPaths} rolls its own. */
    public static void endFrame() {
        shadowDrawsLastFrame = shadowDraws;
        shadowEntriesLastFrame = shadowEntries;
        shadowDraws = 0;
        shadowEntries = 0;
    }

    /**
     * @param slot the subject's deformed vertices, or null for rigid geometry. ⚠️ A skinned subject
     *             with no slot cannot be drawn here at all — see the return.
     * @return false when this subject cannot go through the pack's program, and the caller must take
     *         another path. The caller must honour it: drawing nothing is the one outcome that looks
     *         like a bug in somebody else's mod.
     */
    public static boolean draw(Mesh mesh, MeshRenderData data, MeshSection section,
                               boolean skinned, @Nullable DeformPool.Slot slot, PoseStack.Pose pose,
                               DrawMaterial material, int packedLight, int packedOverlay,
                               int sortedIndices) {
        if (IrisCompat.isShadowPass()) {
            shadowEntries++;
        }
        // A skinned mesh reaches a pack's program as final vertices or not at all: its vertex shader
        // has no palette, no joints and no idea the geometry moves. DeformPolicy forces caching on
        // under a pack precisely so this is reachable, but the pool can still be full.
        if (skinned && slot == null) {
            IrisCompat.degrade("skinned_without_slot", "a skinned mesh could not get a deformation "
                    + "pool slot, so it is drawn unshaded — raise the pool budget");
            return false;
        }
        ShaderInstance shader = IrisCompat.entityShader(material.blends());
        if (shader == null) {
            return false;
        }
        // ⚠️ Iris masks colour and depth while a shader it does not manage is applied. If that lock
        // is still held, every draw below writes nothing at all — silently, and only under a pack.
        IrisCompat.unlockDepthColorIfLocked();

        Minecraft minecraft = Minecraft.getInstance();
        ResourceLocation texture = material.texture();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();

        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        material.applyState();
        RenderSystem.setShaderTexture(0, texture);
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
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, MODEL_VIEW,
                RenderSystem.getProjectionMatrix(), minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        shader.setSampler("Sampler0", minecraft.getTextureManager().getTexture(texture).getId());

        var colorModulator = shader.getUniform("ColorModulator");
        if (colorModulator != null) {
            colorModulator.set(material.r(), material.g(), material.b(), material.a());
        }

        // applies the program AND, for an Iris shader, binds the framebuffer holding every render
        // target the pack's entity program declares — which is the reason this path exists
        shader.apply();

        int geometrySource = slot != null ? DeformScheduler.poolBufferId() : data.geometryBuffer();
        int geometryVertex = slot != null ? slot.offset() : 0;
        boolean drawn = IrisMeshCache.get(mesh, data).draw(section, shader.getId(), geometrySource,
                geometryVertex, packedLight, packedOverlay, sortedIndices);
        if (drawn && IrisCompat.isShadowPass()) {
            shadowDraws++;
        }

        shader.clear();
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        return drawn;
    }
}
