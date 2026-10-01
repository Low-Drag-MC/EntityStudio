package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
import com.lowdragmc.entitystudio.client.material.MaterialPass;
import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.material.ShaderProgram;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.material.TextureSourceResolvers;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * What one pass of a material means to one draw: the shader's program, every texture parameter
 * resolved for this draw, the parameter values, the tint, and the state — resolved once per pass, and
 * the GL state and uniforms set from it, so the batched path, the single-subject path and the
 * pack path cannot disagree about what a material said (design doc 48 §5.3, §5.4).
 *
 * <p>It replaced a record of one texture, a tint and three switches, which was the whole of what a
 * material could reach the screen with: the shader was never read (an unlit material was lit) and
 * every parameter after the base colour was dropped.
 *
 * @see #discardBelow where a blend mode becomes a number, the one place the fragment stage is kept
 *      free of a mode enum
 */
public final class DrawMaterial {

    /** What every cutout and translucent entity shader in the game discards below. */
    static final float BLEND_FLOOR = 0.1f;

    /**
     * What an unassigned material slot draws as: the missing texture, untinted, two-sided.
     *
     * <p>Unassigned renders visibly unassigned rather than silently falling back to whatever the
     * mesh file happened to carry (Unity {@code sharedMaterials} semantics), so the point is to be
     * seen — which means two-sided, because a slot that is wrong on one side and invisible on the
     * other is harder to notice than one that is simply wrong.
     */
    public static MaterialData unassigned() {
        return UNASSIGNED;
    }

    private static final MaterialData UNASSIGNED = MaterialData.defaultMaterial("")
            .withTwoSided(true).withCutoff(BLEND_FLOOR);

    private final ShaderDescription shader;
    private final ShaderProgram program;
    private final MaterialData material;
    private final String[] textureParams;
    private final ResolvedTexture[] textures;
    private final ResolvedTexture packTexture;
    private final float r;
    private final float g;
    private final float b;
    private final float a;
    private final BlendMode blend;
    private final boolean twoSided;
    private final float cutoff;
    private final boolean overlay;
    @Nullable
    private final ResourceLocation packItem;
    private final int order;
    private final BatchKey batchKey;

    /**
     * @param base when not null, what the {@code BaseColor} parameter samples instead of its binding —
     *             only {@link #asLit} passes one
     */
    private DrawMaterial(MaterialData material, ShaderDescription shader, MaterialDrawContext context,
                         boolean overlay, @Nullable ResourceLocation packItem, int order, @Nullable ResolvedTexture base) {
        this.material = material;
        this.shader = shader;
        this.program = ShaderPrograms.program(shader);
        List<String> names = new ArrayList<>();
        List<ResolvedTexture> resolved = new ArrayList<>();
        for (MaterialParam param : shader.params()) {
            if (param.type() == MaterialParamType.TEXTURE) {
                names.add(param.name());
                // whatever its binding means — a file by name, or a source the game supplies for this
                // draw, asked per draw and never cached by binding: the same one on two bodies is two
                resolved.add(base != null && param.name().equals(BuiltinShaders.BASE_COLOR) ? base
                        : TextureSourceResolvers.resolve(material.texture(param.name()), param.unbound(), context));
            }
        }
        this.textureParams = names.toArray(String[]::new);
        this.textures = resolved.toArray(ResolvedTexture[]::new);
        String packParam = program.packTexture() != null ? program.packTexture() : BuiltinShaders.BASE_COLOR;
        int packIndex = names.indexOf(packParam);
        this.packTexture = packIndex >= 0 ? textures[packIndex]
                : textures.length > 0 ? textures[0] : ResolvedTexture.of(TextureSourceResolvers.white());
        float[] tint = shader.tintParam() == null ? new float[]{1f, 1f, 1f, 1f} : material.color(shader.tintParam());
        this.r = tint[0];
        this.g = tint[1];
        this.b = tint[2];
        this.a = tint[3];
        this.blend = material.blend();
        this.twoSided = material.twoSided();
        this.cutoff = discardBelow(blend, material.cutoff());
        this.overlay = overlay;
        this.packItem = packItem;
        this.order = order;
        this.batchKey = new BatchKey(this);
    }

    /**
     * Resolves one pass for this draw.
     *
     * @param order the pass's place among the section's passes — what a batch draws them in
     */
    public static DrawMaterial of(MaterialPass pass, MaterialDrawContext context, int order) {
        MaterialData material = pass.material();
        return new DrawMaterial(material, material.shader(), context, pass.overlay(), pass.packItem(), order, null);
    }

    /** {@link #unassigned()} as a pass. */
    public static DrawMaterial ofUnassigned(MaterialDrawContext context) {
        return new DrawMaterial(UNASSIGNED, UNASSIGNED.shader(), context, false, null, 0, null);
    }

    /**
     * This pass as {@code es:lit} draws it — its main texture and its tint — for when its own shader's
     * program could not be built. Drawn rather than dropped: a material whose GLSL is broken should
     * look plain, not vanish.
     */
    public DrawMaterial asLit(MaterialDrawContext context) {
        if (shader == BuiltinShaders.LIT) {
            return this;
        }
        MaterialData lit = MaterialData.defaultMaterial(material.name())
                .withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, a))
                .withBlend(blend).withTwoSided(twoSided).withCutoff(material.cutoff());
        return new DrawMaterial(lit, BuiltinShaders.LIT, context, overlay, packItem, order, packTexture);
    }

    // ---- what it is

    /** The texture a shader pack's program and the CPU fallback draw with, and what a recording notes. */
    public ResourceLocation texture() {
        return packTexture.texture();
    }

    public ResolvedTexture packTexture() {
        return packTexture;
    }

    public ShaderDescription shader() {
        return shader;
    }

    public ShaderProgram program() {
        return program;
    }

    public MaterialData material() {
        return material;
    }

    public float r() {
        return r;
    }

    public float g() {
        return g;
    }

    public float b() {
        return b;
    }

    public float a() {
        return a;
    }

    public BlendMode blend() {
        return blend;
    }

    public boolean twoSided() {
        return twoSided;
    }

    /** The alpha below which a pixel is discarded, already reduced by {@link #discardBelow}. */
    public float cutoff() {
        return cutoff;
    }

    public boolean overlay() {
        return overlay;
    }

    @Nullable
    public ResourceLocation packItem() {
        return packItem;
    }

    public int order() {
        return order;
    }

    /** Whether this material blends with what is behind it — what a batcher and a pack program choose by. */
    public boolean blends() {
        return blend == BlendMode.TRANSLUCENT || blend == BlendMode.ADDITIVE;
    }

    /** What may share an instanced draw with this: everything but the per-instance tint. */
    public Object batchKey() {
        return batchKey;
    }

    /** The vanilla render type the CPU fallback draws this pass through. */
    public RenderType cpuRenderType() {
        return program.cpuFallback(texture(), blends());
    }

    /**
     * The alpha a pixel has to reach to survive, for a mode — <b>Minecraft's own table</b>.
     *
     * <p>Of the entity shaders the game ships, only the three genuinely opaque ones
     * ({@code rendertype_entity_solid}, {@code _alpha}, {@code _no_outline}) keep every pixel; every
     * cutout <b>and every translucent</b> one opens with {@code if (color.a < 0.1) discard;}. So "it
     * blends" does not mean "it keeps its invisible pixels" here.
     *
     * <p>⚠️⚠️⚠️ This read "a mode that does not mask discards nothing", which sent zero for
     * translucent — and an undiscarded pixel still <b>writes depth</b>, so the invisible half of
     * every quad hid whatever was drawn after it: the water behind a character, and the shadow under
     * its own feet. It reads as a depth bug and is not one; depth writes are what the game does with
     * its own translucent entities. Six of the nine glTF sources in the dev library say
     * {@code alphaMode: BLEND}, the shipped example characters among them.
     */
    static float discardBelow(BlendMode blend, float cutoff) {
        return switch (blend) {
            case OPAQUE -> 0f;
            case CUTOUT -> cutoff;
            case TRANSLUCENT, ADDITIVE -> BLEND_FLOOR;
        };
    }

    // ---- what it does to GL

    /**
     * Sets the fixed-function state a pass runs with: the material's culling and blending, the shader's
     * depth test and depth write, then whatever the shader's program sets up beyond them (a glint's
     * texture matrix and blend function). Undone by {@link #clearState()}.
     *
     * <p>⚠️ The depth state is the shader's, never the material's — a material that could turn off
     * depth testing would be a material that draws a character through a wall, and Unreal draws the
     * same line ({@code FMaterialInstanceBasePropertyOverrides} is blend mode, two-sidedness and the
     * mask clip value, and nothing else about the pipeline).
     */
    public void applyState() {
        if (twoSided) {
            RenderSystem.disableCull();
        } else {
            RenderSystem.enableCull();
        }
        switch (blend) {
            case TRANSLUCENT -> {
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
            }
            case ADDITIVE -> {
                RenderSystem.enableBlend();
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
            }
            default -> RenderSystem.disableBlend();
        }
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(switch (shader.depthTest()) {
            case LEQUAL -> GL11.GL_LEQUAL;
            case EQUAL -> GL11.GL_EQUAL;
            case ALWAYS -> GL11.GL_ALWAYS;
        });
        RenderSystem.depthMask(shader.depthWrite());
        program.setup();
    }

    /** Puts back what {@link #applyState()} changed — the state every entity draw expects to find. */
    public void clearState() {
        program.clear();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
    }

    /**
     * Hands the program this pass's textures and parameter values. Every parameter, every draw:
     * programs are shared between materials, and one that only set what it changed would draw with
     * whatever the material before it left behind.
     */
    public void upload(ShaderInstance instance) {
        var textureManager = Minecraft.getInstance().getTextureManager();
        for (int i = 0; i < textureParams.length; i++) {
            ResolvedTexture texture = textures[i];
            instance.setSampler(textureParams[i], textureManager.getTexture(texture.texture()).getId());
            Uniform rect = instance.getUniform(textureParams[i] + "Rect");
            if (rect != null) {
                rect.set(texture.u0(), texture.v0(), texture.u1(), texture.v1());
            }
        }
        for (MaterialParam param : shader.params()) {
            if (param.type() == MaterialParamType.TEXTURE || param.name().equals(shader.tintParam())) {
                continue;
            }
            Uniform uniform = instance.getUniform(param.name());
            MaterialValue value = material.param(param.name());
            if (uniform == null || value == null) {
                continue;
            }
            // ⚠️ An override kept from another shader (withShader keeps them) or written by an older
            // version of this one can be of another type — and vanilla's Uniform.set(float[]) overflows
            // its buffer on a longer array. What the shader declares is what goes up.
            if (value.type() != param.type()) {
                value = param.defaultValue();
            }
            switch (param.type()) {
                case INT -> uniform.set(value.asInt());
                case BOOL -> uniform.set(value.asBool() ? 1 : 0);
                default -> uniform.set(value.floats());
            }
        }
        Uniform alphaCutoff = instance.getUniform("AlphaCutoff");
        if (alphaCutoff != null) {
            alphaCutoff.set(cutoff);
        }
    }

    /**
     * What may share an instanced draw: the same shader, the same textures as resolved, the same state,
     * the same place among the passes, and the same parameter values <b>but the tint</b>, which every
     * instance carries for itself — so a crowd one script tints one by one is still one draw.
     */
    private static final class BatchKey {
        private final DrawMaterial of;
        private final int hash;

        BatchKey(DrawMaterial of) {
            this.of = of;
            this.hash = Objects.hash(of.shader.id(), Arrays.hashCode(of.textures), of.blend, of.twoSided,
                    of.cutoff, of.order, of.overlay);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof BatchKey other) || hash != other.hash) {
                return false;
            }
            DrawMaterial x = of;
            DrawMaterial y = other.of;
            return x.shader == y.shader && Arrays.equals(x.textures, y.textures) && x.blend == y.blend
                    && x.twoSided == y.twoSided && x.cutoff == y.cutoff && x.order == y.order
                    && x.overlay == y.overlay && sameValuesButTint(x, y);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        private static boolean sameValuesButTint(DrawMaterial x, DrawMaterial y) {
            if (x.material == y.material) {
                return true;
            }
            for (MaterialParam param : x.shader.params()) {
                if (param.type() == MaterialParamType.TEXTURE || param.name().equals(x.shader.tintParam())) {
                    continue;   // textures are compared resolved, and the tint is per instance
                }
                if (!Objects.equals(x.material.param(param.name()), y.material.param(param.name()))) {
                    return false;
                }
            }
            return true;
        }
    }
}
