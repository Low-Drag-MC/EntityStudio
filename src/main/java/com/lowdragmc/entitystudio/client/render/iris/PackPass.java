package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.render.DrawMaterial;
import com.lowdragmc.entitystudio.client.render.LatePass;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.kilagraph.rendertype.iris.PackSurfaceProgram;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * A material's pass drawn with one of the shader pack's programs: which one, and the state it is drawn in. What a
 * section drawn alone ({@link IrisDrawCall}) and a batch ({@link IrisBatch}) have in common; they differ in where the
 * vertices come from.
 *
 * @param shader  the program: the pack's own, or its with the material's shader graph in it
 * @param variant the latter, or null for the former
 * @param shadow  whether it goes into the pack's shadow map
 * @param stage   when it is drawn: later for one that {@linkplain DrawMaterial#waitsUnderPack waits} and those after it
 * @param order   where it goes among all that are drawn together, as vanilla submits: what is opaque, then what blends,
 *                then what goes over either
 * @param exact   whether the depth it lies over was {@linkplain DrawMaterial#depthFor drawn for it}
 */
record PackPass(
        DrawMaterial material,
        ShaderInstance shader,
        @Nullable PackSurfaceProgram variant,
        boolean shadow,
        PackStage stage,
        int order,
        boolean exact) {

    private static final Matrix4f SPRITE_MATRIX = new Matrix4f();

    /** The shaders already reported as drawn by the pack's entity program — said once, not built per draw. */
    private static final Set<String> DEGRADED_SHADERS = ConcurrentHashMap.newKeySet();

    /**
     * The {@code p}th of a section's passes drawn at that {@code stage}, with the program that draws it then, or null
     * when the pack has none for it. A pass of a program of ours has one for its shadow alone, the pack's: the
     * silhouette of its mesh, or for a graph's, once that is built, of what the graph makes of it.
     */
    @Nullable
    static PackPass of(List<DrawMaterial> passes, int p, boolean shadow, PackStage stage) {
        DrawMaterial material = passes.get(p);
        boolean waits = stage.waits();
        PackSurfaceProgram variant = waits ? material.waitingPackProgram() : material.packProgram();
        ShaderInstance shader =
                switch (material.packKind()) {
                    case GLINT -> waits ? null : IrisCompat.glintShader();
                    case UNLIT ->
                        !waits
                                ? IrisCompat.unlitShader()
                                : material.isDepthOnly() ? IrisCompat.waitingEntityShader() : null;
                    case ENTITIES ->
                        waits ? IrisCompat.waitingEntityShader() : IrisCompat.entityShader(material.blends());
                    case SURFACE, OWN ->
                        variant != null ? variant.shader() : shadow ? IrisCompat.entityShader(material.blends()) : null;
                };
        if (shader == null) {
            return null;
        }
        boolean exact = p > 0 && !material.isDepthOnly() && passes.get(p - 1).isDepthOnly();
        return new PackPass(material, shader, variant, shadow, stage, order(passes, p), exact);
    }

    private static int order(List<DrawMaterial> passes, int p) {
        DrawMaterial material = passes.get(p);
        if (material.isPackGlow()) {
            // right after its pass, before what blends writes the depth it would be hidden behind
            return order(passes, p - 1) + 1;
        }
        if (material.isDepthOnly()) {
            int over = p + 1;
            while (passes.get(over).isDepthOnly()) {
                over++;
            }
            return order(passes, over) - 1;
        }
        // among those drawn then: the first that waits may lie over one that does not, and goes with the firsts of
        // others
        int place = material.order() - passes.get(0).order();
        return place * 4 + (material.blends() && place == 0 ? 2 : 0);
    }

    boolean waits() {
        return stage.waits();
    }

    boolean glint() {
        return material.packKind() == ShaderProgram.PackProgram.GLINT;
    }

    /** Whether the pack is handed full light for it. A graph's glow asks for that itself. */
    boolean fullBright() {
        return material.packKind() == ShaderProgram.PackProgram.UNLIT;
    }

    /**
     * Whether the pack's program for what glows draws a material here, which keeps its own blend and cut-out. A glow
     * takes that program's: additive, unless the pack names another.
     */
    private boolean standsIn() {
        return fullBright() && !shadow && !material.isPackGlow();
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
            RenderSystem.polygonOffset(-1f, -LatePass.STEP * lift());
            // a pack can find what is see-through by its depth, before that of what is opaque behind it
            RenderSystem.depthMask(stage.lifted() && !material.isPackGlow() || material.ownDepthUnderPack());
            if (material.depthTest() == ShaderDescription.DepthTest.EQUAL && !exact) {
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
            }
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
        if (standsIn()) {
            IrisCompat.releaseProgramBlend();
            IrisCompat.cutOutBelow(shader, material.cutoff());
        }
        IrisPbrBindings.apply(shader.getId(), normalTexId, specularTexId);
    }

    void end() {
        Minecraft minecraft = Minecraft.getInstance();
        IrisPbrBindings.restore();
        if (standsIn()) {
            IrisCompat.cutOutAsBefore(shader);
        }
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

    /**
     * How many steps ({@link LatePass#STEP}) towards the camera it is drawn where another program than its own drew what
     * it lies over: the two need not put a vertex at the same depth to the last bit. One for each pass under it, as each
     * may have written its depth a step before the last; 0 for what lies over nothing. A glow as far as its pass, where
     * it draws only where that left its depth; a graph's, over what another program drew, one more.
     */
    private int lift() {
        if (variant == null) {
            return stage.lifted() ? material.order() : 0; // the pack's own programs lie over each other as vanilla's do
        }
        return material.isPackGlow() ? material.order() + 1 : material.order();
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
