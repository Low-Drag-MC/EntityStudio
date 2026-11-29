package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.CustomShader;
import com.lowdragmc.entitystudio.client.material.MaterialDrawContext;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;

/**
 * What one pass of a material means to one draw: the shader's program, every texture parameter resolved for this
 * draw, the parameter values, the tint and the state. Resolved once per pass, with the GL state and uniforms set from
 * it, so the batched path, the single-subject path and the pack path cannot disagree about what a material said
 * (design doc 48 §5.3, §5.4). The record of one texture, a tint and three switches it replaced never read the shader
 * (an unlit material was lit) and dropped every parameter after the base colour.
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
     * <p>Unassigned renders visibly unassigned rather than silently falling back to whatever the mesh file carried
     * (Unity {@code sharedMaterials} semantics), so the point is to be seen: two-sided, because a slot wrong on one
     * side and invisible on the other is harder to notice than one that is simply wrong.
     */
    private static final MaterialData UNASSIGNED =
            MaterialData.defaultMaterial("").withTwoSided(true).withCutoff(BLEND_FLOOR);

    private static final ResolvedTexture[] NO_TEXTURES = new ResolvedTexture[0];

    /**
     * What never changes for a shader (its texture parameters and their rectangle uniforms, and the parameters that go
     * up as values), worked out once, so resolving a pass every frame is the textures and nothing else.
     */
    private record Layout(MaterialParam[] textures, String[] rects, MaterialParam[] values) {

        static Layout of(ShaderDescription shader) {
            List<MaterialParam> textures = new ArrayList<>();
            List<MaterialParam> values = new ArrayList<>();
            for (MaterialParam param : shader.params()) {
                if (param.type() == MaterialParamType.TEXTURE) {
                    textures.add(param);
                } else if (!param.name().equals(shader.tintParam())) {
                    values.add(param); // the tint goes up per draw or per instance, not as a uniform here
                }
            }
            String[] rects = new String[textures.size()];
            for (int i = 0; i < rects.length; i++) {
                rects[i] = textures.get(i).name() + "Rect";
            }
            return new Layout(textures.toArray(MaterialParam[]::new), rects, values.toArray(MaterialParam[]::new));
        }
    }

    /** By shader identity: a description is registered once and lives as long as the game. */
    private static final Map<ShaderDescription, Layout> LAYOUTS = Collections.synchronizedMap(new IdentityHashMap<>());

    private final ShaderDescription shader;
    private final ShaderProgram program;
    private final MaterialData material;
    private final Layout layout;
    private final ResolvedTexture[] textures;
    private final ResolvedTexture packTexture;

    @Nullable
    private final ResolvedTexture packNormal;

    @Nullable
    private final ResolvedTexture packSpecular;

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

    @Nullable
    private final CustomShader customShader;

    private final int order;
    private final BatchKey batchKey;

    /**
     * @param base when not null, what the {@code BaseColor} parameter samples instead of its binding (only
     *             {@link #asLit} passes one)
     */
    private DrawMaterial(
            MaterialData material,
            ShaderDescription shader,
            MaterialDrawContext context,
            boolean overlay,
            @Nullable ResourceLocation packItem,
            @Nullable CustomShader customShader,
            int order,
            @Nullable ResolvedTexture base) {
        this.material = material;
        this.shader = shader;
        this.program = ShaderPrograms.program(shader);
        this.layout = LAYOUTS.computeIfAbsent(shader, Layout::of);
        MaterialParam[] params = layout.textures();
        this.textures = params.length == 0 ? NO_TEXTURES : new ResolvedTexture[params.length];
        String packParam = program.packTexture() != null ? program.packTexture() : BuiltinShaders.BASE_COLOR;
        String normalParam = program.packNormal() != null ? program.packNormal() : BuiltinShaders.NORMAL;
        String specularParam = program.packSpecular() != null ? program.packSpecular() : BuiltinShaders.SPECULAR;
        int packIndex = -1;
        ResolvedTexture resolvedNormal = null;
        ResolvedTexture resolvedSpecular = null;
        for (int i = 0; i < params.length; i++) {
            MaterialParam param = params[i];
            var binding = material.texture(param.name());
            // whatever its binding means (a file by name, or a source the game supplies for this draw),
            // asked per draw and never cached by binding: the same one on two bodies is two
            textures[i] = base != null && param.name().equals(BuiltinShaders.BASE_COLOR)
                    ? base
                    : TextureSourceResolvers.resolve(binding, param.unbound(), context);
            if (packIndex < 0 && param.name().equals(packParam)) {
                packIndex = i;
            }
            if (resolvedNormal == null && param.name().equals(normalParam) && !binding.isEmpty()) {
                resolvedNormal = textures[i];
            }
            if (resolvedSpecular == null && param.name().equals(specularParam) && !binding.isEmpty()) {
                resolvedSpecular = textures[i];
            }
        }
        this.packTexture = packIndex >= 0
                ? textures[packIndex]
                : textures.length > 0
                        ? textures[0]
                        : TextureSourceResolvers.whole(TextureSourceResolvers.white(), ResolvedTexture.Filter.AS_IS);
        this.packNormal = resolvedNormal;
        this.packSpecular = resolvedSpecular;
        MaterialValue tint = shader.tintParam() == null ? null : material.param(shader.tintParam());
        boolean tinted = tint != null && tint.type() == MaterialParamType.COLOR;
        this.r = tinted ? tint.component(0) : 1f;
        this.g = tinted ? tint.component(1) : 1f;
        this.b = tinted ? tint.component(2) : 1f;
        this.a = tinted ? tint.component(3) : 1f;
        this.blend = material.blend();
        this.twoSided = material.twoSided();
        this.cutoff = discardBelow(blend, material.cutoff());
        this.overlay = overlay;
        this.packItem = packItem;
        this.customShader = customShader;
        this.order = order;
        this.batchKey = new BatchKey(this);
    }

    /**
     * Resolves one pass for this draw.
     *
     * @param overlay  whether it is an overlay, which the overlay rules (no shadow, a draw distance) apply to
     * @param packItem the item a shader pack is told this pass is, or null
     * @param order    the pass's place among the section's passes, the order a batch draws them in
     */
    public static DrawMaterial of(
            MaterialData material,
            boolean overlay,
            @Nullable ResourceLocation packItem,
            MaterialDrawContext context,
            int order) {
        return new DrawMaterial(material, material.shader(), context, overlay, packItem, null, order, null);
    }

    public static DrawMaterial of(
            MaterialData material,
            boolean overlay,
            @Nullable ResourceLocation packItem,
            @Nullable CustomShader customShader,
            MaterialDrawContext context,
            int order) {
        return new DrawMaterial(material, material.shader(), context, overlay, packItem, customShader, order, null);
    }

    /** An unassigned slot as a pass. */
    public static DrawMaterial ofUnassigned(MaterialDrawContext context) {
        return new DrawMaterial(UNASSIGNED, UNASSIGNED.shader(), context, false, null, null, 0, null);
    }

    /**
     * This pass as {@code es:lit} draws it (its main texture and its tint), for when its own shader's program could not
     * be built. Drawn rather than dropped: a material whose GLSL is broken should look plain, not vanish.
     */
    public DrawMaterial asLit(MaterialDrawContext context) {
        if (shader == BuiltinShaders.LIT && customShader == null) {
            return this;
        }
        MaterialData lit = MaterialData.defaultMaterial(material.name())
                .withParam(BuiltinShaders.TINT, MaterialValue.color(r, g, b, a))
                .withBlend(blend)
                .withTwoSided(twoSided)
                .withCutoff(material.cutoff());
        return new DrawMaterial(lit, BuiltinShaders.LIT, context, overlay, packItem, null, order, packTexture);
    }

    // ---- what it is

    /** The texture a shader pack's program and the CPU fallback draw with, and what a recording notes. */
    public ResourceLocation texture() {
        return packTexture.texture();
    }

    public ResolvedTexture packTexture() {
        return packTexture;
    }

    /** Explicit LabPBR normal map ({@code _n}) for a shader pack's {@code normals} sampler, or null when unbound. */
    @Nullable
    public ResolvedTexture packNormal() {
        return packNormal;
    }

    /** Explicit LabPBR specular map ({@code _s}) for a shader pack's {@code specular} sampler, or null when unbound. */
    @Nullable
    public ResolvedTexture packSpecular() {
        return packSpecular;
    }

    public ShaderDescription shader() {
        return shader;
    }

    public ShaderProgram program() {
        return program;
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

    @Nullable
    public ResourceLocation packItem() {
        return packItem;
    }

    public int order() {
        return order;
    }

    /** Whether this pass runs a custom shader (Track B under Iris, single-draw without Iris). */
    public boolean isCustomShader() {
        return customShader != null || program.pack() == ShaderProgram.PackProgram.CUSTOM;
    }

    /** Whether this pass writes to the depth buffer. */
    public boolean depthWrite() {
        return customShader != null ? customShader.depthWrite() : shader.depthWrite();
    }

    /** Whether this pass casts shadows into an Iris shader pack's shadow pass. */
    public boolean castsShadow() {
        if (overlay) {
            return false;
        }
        return customShader != null ? customShader.castsShadow() : program.pack() == ShaderProgram.PackProgram.ENTITIES;
    }

    /** Resolves the GL program for {@code variant}, delegating to {@link CustomShader} when present. */
    @Nullable
    public ShaderInstance resolveShader(ShaderPrograms.Variant variant) {
        return customShader != null ? customShader.shader(variant) : ShaderPrograms.get(shader, variant);
    }

    /** Whether this material blends with what is behind it: what a batcher and a pack program choose by. */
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
     * The alpha a pixel has to reach to survive, for a mode: Minecraft's own table.
     *
     * <p>Of the entity shaders the game ships, only the three genuinely opaque ones ({@code rendertype_entity_solid},
     * {@code _alpha}, {@code _no_outline}) keep every pixel; every cutout and every translucent one opens with
     * {@code if (color.a < 0.1) discard;}. So "it blends" does not mean "it keeps its invisible pixels" here.
     *
     * <p>Sending zero for translucent ("a mode that does not mask discards nothing") was wrong: an undiscarded pixel
     * still writes depth, so the invisible half of every quad hid whatever was drawn after it, such as the water behind
     * a character and the shadow under its own feet. It reads as a depth bug and is not one; depth writes are what the
     * game does with its own translucent entities. Six of the nine glTF sources in the dev library say
     * {@code alphaMode: BLEND}.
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
     * Sets the fixed-function state a pass runs with: the material's culling and blending, the shader's depth test and
     * depth write, then whatever the shader's program sets up beyond them (a glint's texture matrix and blend
     * function). Undone by {@link #clearState()}.
     *
     * <p>The depth state is the shader's, never the material's: a material that could turn off depth testing could
     * draw a character through a wall. Unreal draws the same line: {@code FMaterialInstanceBasePropertyOverrides}
     * covers blend mode, two-sidedness, the mask clip value and some shading options, but nothing about depth.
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
                RenderSystem.blendFuncSeparate(
                        GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE,
                        GlStateManager.SourceFactor.ZERO,
                        GlStateManager.DestFactor.ONE);
            }
            default -> RenderSystem.disableBlend();
        }
        RenderSystem.enableDepthTest();
        ShaderDescription.DepthTest depthTest = customShader != null ? customShader.depthTest() : shader.depthTest();
        RenderSystem.depthFunc(
                switch (depthTest) {
                    case LEQUAL -> GL11.GL_LEQUAL;
                    case EQUAL -> GL11.GL_EQUAL;
                    case ALWAYS -> GL11.GL_ALWAYS;
                });
        RenderSystem.depthMask(depthWrite());
        program.setup();
    }

    /** Puts back what {@link #applyState()} changed: the state every entity draw expects to find. */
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
        if (customShader != null) {
            customShader.upload(instance);
            Uniform alphaCutoff = instance.getUniform("AlphaCutoff");
            if (alphaCutoff != null) {
                alphaCutoff.set(cutoff);
            }
            return;
        }
        var textureManager = Minecraft.getInstance().getTextureManager();
        MaterialParam[] textureParams = layout.textures();
        for (int i = 0; i < textureParams.length; i++) {
            ResolvedTexture texture = textures[i];
            instance.setSampler(
                    textureParams[i].name(), texture.prepare(textureManager).getId());
            Uniform rect = instance.getUniform(layout.rects()[i]);
            if (rect != null) {
                rect.set(texture.u0(), texture.v0(), texture.u1(), texture.v1());
            }
        }
        for (MaterialParam param : layout.values()) {
            Uniform uniform = instance.getUniform(param.name());
            MaterialValue value = material.param(param.name());
            if (uniform == null || value == null) {
                continue;
            }
            // An override kept from another shader (withShader keeps them) or written by an older version
            // of this one can be of another type, and a uniform set with more components than it has
            // overflows its buffer. What the shader declares is what goes up.
            if (value.type() != param.type()) {
                value = param.defaultValue();
            }
            switch (param.type()) {
                case INT -> uniform.set(value.asInt());
                case BOOL -> uniform.set(value.asBool() ? 1 : 0);
                case FLOAT -> uniform.set(value.component(0));
                case VEC2 -> uniform.set(value.component(0), value.component(1));
                case VEC3 -> uniform.set(value.component(0), value.component(1), value.component(2));
                default -> uniform.set(value.component(0), value.component(1), value.component(2), value.component(3));
            }
        }
        Uniform alphaCutoff = instance.getUniform("AlphaCutoff");
        if (alphaCutoff != null) {
            alphaCutoff.set(cutoff);
        }
    }

    /**
     * What may share an instanced draw: the same shader, textures as resolved, state, place among the passes, and
     * parameter values except the tint, which every instance carries for itself, so a crowd one script tints one by one
     * is still one draw.
     */
    private static final class BatchKey {
        private final DrawMaterial of;
        private final int hash;

        BatchKey(DrawMaterial of) {
            this.of = of;
            // by hand rather than Objects.hash: a key is made per pass per frame, and varargs box
            int h = of.shader.id().hashCode();
            h = 31 * h + Objects.hashCode(of.customShader);
            h = 31 * h + Arrays.hashCode(of.textures);
            h = 31 * h + of.blend.hashCode();
            h = 31 * h + Boolean.hashCode(of.twoSided);
            h = 31 * h + Float.hashCode(of.cutoff);
            h = 31 * h + of.order;
            h = 31 * h + Boolean.hashCode(of.overlay);
            this.hash = h;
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
            return x.shader == y.shader
                    && Objects.equals(x.customShader, y.customShader)
                    && Arrays.equals(x.textures, y.textures)
                    && x.blend == y.blend
                    && x.twoSided == y.twoSided
                    && x.cutoff == y.cutoff
                    && x.order == y.order
                    && x.overlay == y.overlay
                    && sameValuesButTint(x, y);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        /** Textures are compared resolved and the tint is per instance, so the values left. */
        private static boolean sameValuesButTint(DrawMaterial x, DrawMaterial y) {
            if (x.material == y.material) {
                return true;
            }
            for (MaterialParam param : x.layout.values()) {
                if (!Objects.equals(x.material.param(param.name()), y.material.param(param.name()))) {
                    return false;
                }
            }
            return true;
        }
    }
}
