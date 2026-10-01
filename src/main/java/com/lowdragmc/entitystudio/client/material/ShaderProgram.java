package com.lowdragmc.entitystudio.client.material;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiFunction;

/**
 * The GLSL side of a registered shader: <b>only the fragment stage</b>, plus how the shader is drawn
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
 */
public final class ShaderProgram {

    private final ResourceLocation fragment;
    @Nullable
    private final Runnable setup;
    @Nullable
    private final Runnable clear;
    private final PackProgram pack;
    @Nullable
    private final String packTexture;
    private final boolean wholeUnderPack;
    private final BiFunction<ResourceLocation, Boolean, RenderType> cpuFallback;

    private ShaderProgram(Builder builder) {
        this.fragment = builder.fragment;
        this.setup = builder.setup;
        this.clear = builder.clear;
        this.pack = builder.pack;
        this.packTexture = builder.packTexture;
        this.wholeUnderPack = builder.wholeUnderPack;
        this.cpuFallback = builder.cpuFallback;
    }

    /**
     * @param fragment the fragment shader as vanilla names one: {@code modid:path} for
     *                 {@code assets/modid/shaders/core/path.fsh}
     */
    public static Builder builder(ResourceLocation fragment) {
        return new Builder(fragment);
    }

    public ResourceLocation fragment() {
        return fragment;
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
     * Whether a pack's program loses nothing of this shader: all it does is its main texture × tint, lit as
     * an entity, so drawing it with the pack's entity program is not a degradation worth telling anyone.
     */
    public boolean wholeUnderPack() {
        return wholeUnderPack;
    }

    /** The vanilla render type the CPU fallback draws through, for a texture and whether it blends. */
    public RenderType cpuFallback(ResourceLocation texture, boolean blends) {
        return cpuFallback.apply(texture, blends);
    }

    /** Which pack program a shader maps to. */
    public enum PackProgram {
        /** The pack's entity program — cutout or translucent by the material's blend. */
        ENTITIES,
        /** The pack's armor glint program ({@code gbuffers_armor_glint}). */
        GLINT
    }

    public static final class Builder {
        private final ResourceLocation fragment;
        @Nullable
        private Runnable setup;
        @Nullable
        private Runnable clear;
        private PackProgram pack = PackProgram.ENTITIES;
        @Nullable
        private String packTexture;
        private boolean wholeUnderPack;
        private BiFunction<ResourceLocation, Boolean, RenderType> cpuFallback = (texture, blends) -> blends
                ? RenderType.entityTranslucentCull(texture)
                : RenderType.entityCutoutNoCull(texture);

        private Builder(ResourceLocation fragment) {
            this.fragment = fragment;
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

        public Builder cpuFallback(BiFunction<ResourceLocation, Boolean, RenderType> fallback) {
            this.cpuFallback = fallback;
            return this;
        }

        public ShaderProgram build() {
            return new ShaderProgram(this);
        }
    }
}
