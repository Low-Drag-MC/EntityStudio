package com.lowdragmc.entitystudio.client.material;

import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import java.util.function.BiFunction;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * The GLSL side of a registered shader: only the fragment stage, plus how the shader is drawn
 * where our programs are not the ones drawing (design doc 48 §5.3). Registered against the shader
 * with {@link ShaderPrograms#register}.
 *
 * <p>The vertex stage is the framework's — rigid, skinned and pool-deformed, one subject or a crowd —
 * as Unreal's vertex factories are the engine's and a material only writes the surface. A fragment
 * shader written for this sees:
 *
 * <pre>
 * in float vertexDistance;   // for the fog helpers
 * in vec4  vertexColor;      // vertex colour × tint, lit the way vanilla lights an entity
 * in vec4  vertexColorBack;  // the same lit as the back of the surface: for a back face, gl_FrontFacing false
 * in vec4  vertexTint;       // vertex colour × tint, unlit
 * in vec4  materialTint;     // the tint alone, without the mesh's vertex colour
 * in vec4  lightMapColor;    // the lightmap at this subject's light level
 * in vec4  overlayColor;     // the hurt / creeper-flash overlay
 * in vec2  texCoord0;        // the mesh's UVs
 * uniform sampler2D &lt;Param&gt;;     uniform vec4 &lt;Param&gt;Rect;   // per texture parameter: the part of it the UVs cover
 * uniform vec4 / vec3 / vec2 / float / int &lt;Param&gt;;            // per other parameter, the shader's tint excepted
 * uniform vec4 ColorModulator; uniform float FogStart, FogEnd; uniform vec4 FogColor; uniform float AlphaCutoff;
 * uniform mat4 TextureMat; uniform float GlintAlpha, GameTime; uniform vec2 ScreenSize;   // vanilla's, as it fills them
 * </pre>
 *
 * A texture is sampled at {@code mix(<Param>Rect.xy, <Param>Rect.zw, texCoord0)} — the whole texture
 * is {@code (0, 0, 1, 1)}, an atlas sprite its own rectangle. A uniform is declared for the program only
 * when the GLSL — with what it {@code #moj_import}s — names it.
 *
 * <p>A shader graph's program is {@link Generated} instead: its GLSL, both stages, is written by the graph's
 * compiler over the same vertex factories (design doc 77 §3.1).
 */
public final class ShaderProgram {

    @Nullable
    private final ResourceLocation fragment;

    @Nullable
    private final Generated generated;

    @Nullable
    private final Runnable setup;

    @Nullable
    private final Runnable clear;

    private final PackProgram pack;

    @Nullable
    private final String packTexture;

    @Nullable
    private final String packNormal;

    @Nullable
    private final String packSpecular;

    @Nullable
    private final String packGlowTexture;

    @Nullable
    private final String packGlowColor;

    private final boolean wholeUnderPack;
    private final BiFunction<ResourceLocation, Boolean, RenderType> cpuFallback;

    private ShaderProgram(Builder builder) {
        this.fragment = builder.fragment;
        this.generated = builder.generated;
        this.setup = builder.setup;
        this.clear = builder.clear;
        this.pack = builder.pack;
        this.packTexture = builder.packTexture;
        this.packNormal = builder.packNormal;
        this.packSpecular = builder.packSpecular;
        this.packGlowTexture = builder.packGlowTexture;
        this.packGlowColor = builder.packGlowColor;
        this.wholeUnderPack = builder.wholeUnderPack;
        this.cpuFallback = builder.cpuFallback;
    }

    /**
     * @param fragment the fragment shader as vanilla names one: {@code modid:path} for
     *                 {@code assets/modid/shaders/core/path.fsh}
     */
    public static Builder builder(ResourceLocation fragment) {
        return new Builder(fragment, null);
    }

    /**
     * A program whose GLSL the client generates — see {@link Generated}. Drawn under a pack by the pack's programs with
     * its surface in them, or by our own program when it has none for them.
     */
    public static Builder generated(Generated generated) {
        PackProgram pack = generated.packSurface() == null ? PackProgram.OWN : PackProgram.SURFACE;
        return new Builder(null, generated).pack(pack, null);
    }

    /** The fragment stage from the resources; null for a {@linkplain #generated() generated} program. */
    @Nullable
    public ResourceLocation fragment() {
        return fragment;
    }

    @Nullable
    public Generated generated() {
        return generated;
    }

    /**
     * The uniform or sampler a parameter goes up through: its own name, except in a generated program, whose GLSL
     * names it as its compiler chose.
     */
    public String uniformOf(String parameter) {
        return generated == null ? parameter : generated.uniformOf(parameter);
    }

    /**
     * Whether it samples the frame drawn so far — Unreal's Scene Color and Scene Depth — and so is drawn after
     * everything it may sample (doc 77 §3.4).
     */
    public boolean samplesScene() {
        return samplesScene(ShaderPrograms.Purpose.SURFACE);
    }

    /** {@link #samplesScene()} of the program for {@code purpose}. */
    public boolean samplesScene(ShaderPrograms.Purpose purpose) {
        return generated != null && generated.samplesScene(purpose);
    }

    /** Whether the surface's colour is made of what is behind it: Scene Color, not only Scene Depth. */
    public boolean readsSceneColor() {
        return generated != null && generated.readsSceneColor();
    }

    /** Whether it has a program that bends what is seen through the surface ({@link ShaderPrograms.Purpose#REFRACTION}). */
    public boolean refracts() {
        return generated != null && generated.refracts();
    }

    /** Which program draws part of the surface over what a shader pack's program drew of it. */
    public ShaderPrograms.Purpose besidePack() {
        return generated != null && generated.differsBesidePack()
                ? ShaderPrograms.Purpose.BESIDE_PACK
                : ShaderPrograms.Purpose.SURFACE;
    }

    /**
     * Whether it reads the drawn object's own position, normal or transform, which a static batch, drawing its parts
     * from the tree's root, would change (doc 86). Only a generated program can: the built-in ones read none.
     */
    public boolean readsObjectSpace() {
        return generated != null && generated.readsObjectSpace();
    }

    /** The surface a shader pack's programs draw, for {@link PackProgram#SURFACE}; null for any other. */
    @Nullable
    public GraphSurface packSurface() {
        return generated == null ? null : generated.packSurface();
    }

    /** Per draw, after the parameter values: what a generated program reads besides them. */
    public void bind(ShaderInstance program) {
        if (generated != null) {
            generated.bind(program);
        }
    }

    /** Whether {@link #setup()} does anything. */
    public boolean setsUp() {
        return setup != null;
    }

    /** Runs after the material's state is applied and before the uniforms are filled — a texture matrix, a blend function. */
    public void setup() {
        if (setup != null) {
            setup.run();
        }
    }

    /** Undoes {@link #setup()}. */
    public void clear() {
        if (clear != null) {
            clear.run();
        }
    }

    /** Which of a shader pack's programs draws this shader when a pack is on. */
    public PackProgram pack() {
        return pack;
    }

    /**
     * The texture parameter a pack's program samples — a pack's program takes one texture, so a shader
     * with several shows only this one under a pack. Null for the shader's {@code BaseColor}.
     */
    @Nullable
    public String packTexture() {
        return packTexture;
    }

    /**
     * The LabPBR normal-map parameter ({@code _n}) fed to a shader pack's {@code normals} sampler when bound. Null for
     * {@code Normal} (if the shader declares it).
     */
    @Nullable
    public String packNormal() {
        return packNormal;
    }

    /**
     * The LabPBR specular-map parameter ({@code _s}) fed to a shader pack's {@code specular} sampler when bound. Null
     * for {@code Specular} (if the shader declares it).
     */
    @Nullable
    public String packSpecular() {
        return packSpecular;
    }

    /**
     * The texture parameter of the glow a shader pack's entity program leaves out, which is drawn again over the pass
     * with the pack's glowing-eyes program, or after the pack with ours where that would not do ({@code
     * DrawMaterial.lateGlow}). Null for {@code Emission} (if the shader declares it).
     */
    @Nullable
    public String packGlowTexture() {
        return packGlowTexture;
    }

    /** The colour parameter multiplied into {@link #packGlowTexture()}; black is no glow. Null for {@code EmissionColor}. */
    @Nullable
    public String packGlowColor() {
        return packGlowColor;
    }

    /**
     * Whether a pack's program loses nothing of this shader: all it does is its main texture × tint, lit as an entity or
     * not at all, so drawing it with the pack's program for that is not a degradation worth telling anyone.
     */
    public boolean wholeUnderPack() {
        return wholeUnderPack;
    }

    /** The vanilla render type the CPU fallback draws through, for a texture and whether it blends. */
    public RenderType cpuFallback(ResourceLocation texture, boolean blends) {
        return cpuFallback.apply(texture, blends);
    }

    /**
     * Which pack program a shader maps to. Over a pass that waits for the pack to start on what is see-through, {@link
     * #UNLIT} and {@link #GLINT} are drawn as {@link #OWN} (doc 85 §8.8).
     */
    public enum PackProgram {
        /**
         * The pack's entity program — cutout or translucent by the material's blend, with LabPBR _n/_s. For one that
         * blends the pack's water program, in a pack whose entity program covers what is behind whatever the alpha.
         */
        ENTITIES,
        /**
         * The pack's program for vanilla's glowing eyes ({@code gbuffers_spidereyes}), full-bright, in the material's
         * own blend, and fogged and bloomed by the pack; casts a shadow all the same. What it makes of the colour is the
         * pack's to say: a few light it, or show the texture alone. {@link #OWN} shows it as it is. Also what the glow
         * of an {@link #ENTITIES} pass is drawn with.
         */
        UNLIT,
        /** The pack's armor glint program ({@code gbuffers_armor_glint}). */
        GLINT,
        /**
         * None of the pack's: our own program, drawn after the pack has lit the frame into a target laid over it, its
         * depth tested and written against the pack's (doc 77 §3.4), so not seen through the pack's water and glass, but
         * for one that does not blend and is {@linkplain #wholeUnderPack() whole} under a pack: there it is seen as
         * {@link #UNLIT} draws it. Its shadow is the pack's shadow program's.
         */
        OWN,
        /**
         * The pack's own with the shader's surface in them ({@link #packSurface()}), for a surface that is lit: its
         * entity program, chosen as for {@link #ENTITIES}, told of what the surface gives off as the pack can be, or our
         * own over it for that (doc 85). As {@link #OWN} while they are being built, where they cannot be, and for one
         * that is not lit. Its shadow program casts either.
         */
        SURFACE
    }

    /**
     * A program whose GLSL is not in the resources but written on the client — a shader graph's, compiled over our
     * vertex factories (doc 77 §3.1).
     */
    public interface Generated {

        /** The program for one way of drawing, built now; null when it does not compile or link. Render thread. */
        @Nullable
        ShaderInstance build(ShaderPrograms.Purpose purpose, ShaderPrograms.Variant variant);

        /** The uniform or sampler the GLSL reads a parameter through: the same one in the programs of every purpose. */
        String uniformOf(String parameter);

        /** Per draw, after the parameter values went up: what else the program reads — its clock, the scene. */
        void bind(ShaderInstance program);

        /** See {@link ShaderProgram#samplesScene()}. */
        boolean samplesScene(ShaderPrograms.Purpose purpose);

        /** See {@link ShaderProgram#readsSceneColor()}. */
        boolean readsSceneColor();

        /** See {@link ShaderProgram#refracts()}. */
        boolean refracts();

        /** Whether it has a {@link ShaderPrograms.Purpose#BESIDE_PACK}. */
        boolean differsBesidePack();

        /** See {@link ShaderProgram#readsObjectSpace()}. */
        boolean readsObjectSpace();

        /** What it is as a surface of a shader pack's programs, or null when only our own can draw it. */
        @Nullable
        GraphSurface packSurface();
    }

    public static final class Builder {
        @Nullable
        private final ResourceLocation fragment;

        @Nullable
        private final Generated generated;

        @Nullable
        private Runnable setup;

        @Nullable
        private Runnable clear;

        private PackProgram pack = PackProgram.ENTITIES;

        @Nullable
        private String packTexture;

        @Nullable
        private String packNormal;

        @Nullable
        private String packSpecular;

        @Nullable
        private String packGlowTexture;

        @Nullable
        private String packGlowColor;

        private boolean wholeUnderPack;
        private BiFunction<ResourceLocation, Boolean, RenderType> cpuFallback = (texture, blends) ->
                blends ? RenderType.entityTranslucentCull(texture) : RenderType.entityCutoutNoCull(texture);

        private Builder(@Nullable ResourceLocation fragment, @Nullable Generated generated) {
            this.fragment = fragment;
            this.generated = generated;
        }

        /** See {@link ShaderProgram#wholeUnderPack()}. */
        public Builder wholeUnderPack() {
            this.wholeUnderPack = true;
            return this;
        }

        public Builder setup(Runnable setup, Runnable clear) {
            this.setup = setup;
            this.clear = clear;
            return this;
        }

        public Builder pack(PackProgram pack, @Nullable String texture) {
            this.pack = pack;
            this.packTexture = texture;
            return this;
        }

        /** Declares which texture parameters feed a shader pack's LabPBR {@code normals} and {@code specular} samplers. */
        public Builder packPbr(@Nullable String normal, @Nullable String specular) {
            this.packNormal = normal;
            this.packSpecular = specular;
            return this;
        }

        /** Declares which texture and colour parameters make the glow drawn over the pass under a shader pack. */
        public Builder packGlow(@Nullable String texture, @Nullable String color) {
            this.packGlowTexture = texture;
            this.packGlowColor = color;
            return this;
        }

        public Builder cpuFallback(BiFunction<ResourceLocation, Boolean, RenderType> fallback) {
            this.cpuFallback = fallback;
            return this;
        }

        public ShaderProgram build() {
            return new ShaderProgram(this);
        }
    }
}
