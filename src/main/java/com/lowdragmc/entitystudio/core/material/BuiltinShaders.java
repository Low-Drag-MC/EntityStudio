package com.lowdragmc.entitystudio.core.material;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * The shaders every installation has — what a material means when it names no other, and what
 * every material written before shaders existed is migrated onto.
 *
 * <p>Two in P0, both drawn by the client's fixed skinned programs: they differ in contract, not
 * yet in pixels. {@link #LIT} is Minecraft's entity look — the texture, tinted, under the world's
 * light, the lightmap and the fog; {@link #UNLIT} skips the light. The parameter names are the
 * ones an author would type in Unity ({@code BaseColor}, {@code Tint}, {@code Emission}) and they
 * are what P1's surface functions will read as uniforms, so a material authored now keeps its
 * meaning when the programs become generated.
 *
 * <p>The render-state defaults say what the fixed programs actually do today: alpha under the
 * cutoff is discarded and the back faces are drawn, so {@link BlendMode#CUTOUT} and two-sided
 * <i>off</i> are the truthful defaults — the second is a statement about the contract, honoured
 * from P1; the fixed programs draw both faces regardless.
 */
public final class BuiltinShaders {

    private BuiltinShaders() {
    }

    public static final String LIT_ID = "es:lit";
    public static final String UNLIT_ID = "es:unlit";

    /** The base color texture — the one every material has. */
    public static final String BASE_COLOR = "BaseColor";
    /** Multiplied into the base color, alpha included. */
    public static final String TINT = "Tint";
    /** Added on top, unlit; empty for none. */
    public static final String EMISSION = "Emission";
    /** Multiplied into the emission texture, or the glow's colour when there is no texture. */
    public static final String EMISSION_COLOR = "EmissionColor";

    private static final RenderState ENTITY_DEFAULTS = new RenderState(BlendMode.CUTOUT, false, 0.5f);

    public static final ShaderDescription LIT = new ShaderDescription(LIT_ID, List.of(
            MaterialParam.texture(BASE_COLOR),
            MaterialParam.color(TINT, 1f, 1f, 1f, 1f),
            MaterialParam.texture(EMISSION),
            MaterialParam.color(EMISSION_COLOR, 0f, 0f, 0f, 1f)), ENTITY_DEFAULTS);

    public static final ShaderDescription UNLIT = new ShaderDescription(UNLIT_ID, List.of(
            MaterialParam.texture(BASE_COLOR),
            MaterialParam.color(TINT, 1f, 1f, 1f, 1f)), ENTITY_DEFAULTS);

    private static final Map<String, ShaderDescription> BY_ID = Map.of(LIT_ID, LIT, UNLIT_ID, UNLIT);

    /** Every built-in, in the order an editor offers them. */
    public static List<ShaderDescription> all() {
        return List.of(LIT, UNLIT);
    }

    @Nullable
    public static ShaderDescription byId(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    /**
     * The shader a material's reference means, <b>never null</b>: a reference to nothing — an
     * empty one from an old file, a shader that is not installed — reads as {@link #LIT}, so the
     * material still draws as an entity rather than not at all. What was named is kept on the
     * material; only the resolution falls back.
     */
    public static ShaderDescription resolve(String id) {
        ShaderDescription shader = byId(id);
        return shader == null ? LIT : shader;
    }
}
