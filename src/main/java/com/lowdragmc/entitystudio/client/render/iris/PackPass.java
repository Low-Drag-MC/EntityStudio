package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * A material's pass drawn with one of the shader pack's programs: which one, and the state it is drawn in. What a
 * section drawn alone ({@link IrisDrawCall}) and a batch ({@link IrisBatch}) have in common; they differ in where the
 * vertices come from.
 *
 * @param shader  the program: the pack's own, or its with the material's shader graph in it
 * @param variant the latter, or null for the former
 * @param shadow  whether it goes into the pack's shadow map
 */
record PackPass(DrawMaterial material, ShaderInstance shader, @Nullable PackSurfaceProgram variant, boolean shadow) {

    private static final Matrix4f SPRITE_MATRIX = new Matrix4f();

    /** The shaders already reported as drawn by the pack's entity program — said once, not built per draw. */
    private static final Set<String> DEGRADED_SHADERS = ConcurrentHashMap.newKeySet();

    /**
     * The pass with the program that draws it now, or null when the pack has none for it. A pass of a program of ours,
     * and a graph's while its own is being built, has one for its shadow alone: the pack's, a silhouette.
     */
    @Nullable
    static PackPass of(DrawMaterial material, boolean shadow) {
        PackSurfaceProgram variant = material.packProgram();
        ShaderInstance shader =
                switch (material.packKind()) {
                    case GLINT -> IrisCompat.glintShader();
                    case UNLIT -> IrisCompat.unlitShader();
                    case ENTITIES -> IrisCompat.entityShader(material.blends());
                    case SURFACE, OWN ->
                        variant != null ? variant.shader() : shadow ? IrisCompat.entityShader(material.blends()) : null;
                };
        return shader == null ? null : new PackPass(material, shader, variant, shadow);
    }

    boolean glint() {
        return material.packKind() == ShaderProgram.PackProgram.GLINT;
    }

    /** Whether the pack is handed full light for it. A graph's surface it is not lighting asks for that itself. */
    boolean fullBright() {
        return material.packKind() == ShaderProgram.PackProgram.UNLIT;
    }

    /** What the graph's surface reads of the draw, or null for a program of the pack's own. */
    @Nullable
    GraphSurfaceUniforms surface() {
        return variant == null ? null : GraphSurfaceUniforms.of(variant);
    }

    /**
     * Sets the pass up and applies its program, which for one of Iris's binds the framebuffer holding every render
     * target the pack's program declares, the reason these paths exist. {@link #end} after the draws.
     */
    void begin(Matrix4f modelView, Matrix4f projection) {
        reportDegraded();
        // Iris masks colour and depth while a shader it does not manage is applied; if that lock is
        // still held, every draw below silently writes nothing.
        IrisCompat.unlockDepthColorIfLocked();
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.gameRenderer.lightTexture().turnOnLightLayer();
        minecraft.gameRenderer.overlayTexture().setupOverlayColor();
        material.applyState();
        if (lift() > 0) {
            // as vanilla draws a decal over the block under it
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(-1f, -10f * lift());
            RenderSystem.depthMask(material.ownDepthUnderPack());
        } else if (variant != null && material.litByPack()) {
            // whatever the graph says: many packs find by its depth what they light, and paint the sky over what has
            // none
            RenderSystem.depthMask(true);
        }
        ResolvedTexture texture = material.packTexture();
        if (spriteMatrix()) {
            // A pack samples the mesh's own UVs with no rectangle to map them into, so an atlas sprite
            // (an armor trim) reaches it as a texture matrix, which a pack's
            // `gl_TextureMatrix[0] * gl_MultiTexCoord0` reads (Iris fills it from this). A pack that
            // samples the bare UVs shows the whole atlas there; vanilla's trims avoid it by writing
            // remapped UVs into the vertices, which a shared vertex buffer cannot.
            RenderSystem.setTextureMatrix(SPRITE_MATRIX
                    .translation(texture.u0(), texture.v0(), 0f)
                    .scale(texture.u1() - texture.u0(), texture.v1() - texture.v0(), 1f));
        }
        boolean pbr = material.packKind() == ShaderProgram.PackProgram.ENTITIES && !shadow;
        int normalTexId = pbr ? IrisPbrBindings.prepare(material.packNormal(), minecraft.getTextureManager()) : 0;
        int specularTexId = pbr ? IrisPbrBindings.prepare(material.packSpecular(), minecraft.getTextureManager()) : 0;
        int textureId = texture.prepare(minecraft.getTextureManager()).getId();
        RenderSystem.setShaderTexture(0, textureId);
        RenderSystem.setShader(() -> shader);
        if (variant != null) {
            variant.bind(material.packValues());
            GraphSurfaceUniforms.of(variant).material(material);
        }
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, modelView, projection, minecraft.getWindow());
        RenderSystem.setupShaderLights(shader);
        shader.setSampler("Sampler0", textureId);
        var colorModulator = shader.getUniform("ColorModulator");
        if (colorModulator != null) {
            colorModulator.set(material.r(), material.g(), material.b(), material.a());
        }
        shader.apply();
        if (fullBright() && !shadow && !material.isPackGlow()) {
            // a glow keeps the pack's blend for glowing eyes, additive unless the pack names another
            IrisCompat.releaseProgramBlend();
        }
        IrisPbrBindings.apply(shader.getId(), normalTexId, specularTexId);
    }

    void end() {
        Minecraft minecraft = Minecraft.getInstance();
        IrisPbrBindings.restore();
        shader.clear();
        if (spriteMatrix()) {
            RenderSystem.resetTextureMatrix();
        }
        if (lift() > 0) {
            RenderSystem.polygonOffset(0f, 0f);
            RenderSystem.disablePolygonOffset();
        }
        minecraft.gameRenderer.overlayTexture().teardownOverlayColor();
        minecraft.gameRenderer.lightTexture().turnOffLightLayer();
        material.clearState();
    }

    private int lift() {
        return variant == null ? 0 : material.liftUnderPack();
    }

    /** Not for a graph's surface, which reads its textures by its own uv as our program for it does. */
    private boolean spriteMatrix() {
        return variant == null && !glint() && !material.packTexture().isWhole();
    }

    private void reportDegraded() {
        ShaderProgram.PackProgram kind = material.packKind();
        if ((kind == ShaderProgram.PackProgram.ENTITIES || kind == ShaderProgram.PackProgram.UNLIT)
                && !material.program().wholeUnderPack()
                && DEGRADED_SHADERS.add(material.shader().id())) {
            IrisCompat.degrade(
                    "shader_" + material.shader().id(),
                    "the shader '" + material.shader().id()
                            + "' is drawn by the pack's entity program — its own GLSL does not run under a pack, only "
                            + "its main texture and tint reach the screen");
        }
    }
}
