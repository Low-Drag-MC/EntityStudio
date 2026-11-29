package com.lowdragmc.entitystudio.core.material;

import java.util.List;

/**
 * The shaders every installation has — what a material means when it names no other. Registered
 * with {@link Shaders} like an add-on's; nothing in the renderer names them (design doc 48 §5.3).
 *
 * <p>{@link #LIT} is Minecraft's entity look — the texture, tinted, under the world's light, the
 * lightmap and the fog, with {@code Emission} added on top unlit. {@link #UNLIT} skips the light and
 * the lightmap and keeps the fog. {@link #LIT_DECAL} is lit drawn only where geometry already is at
 * the same depth — what a decal armor trim is. The parameter names are the ones an author would type
 * in Unity ({@code BaseColor}, {@code Tint}, {@code Emission}); a shader's GLSL reads them as uniforms
 * of the same names.
 *
 * <p>The render-state defaults are an entity's: alpha under the cutoff is discarded and the back
 * faces are culled, so {@link BlendMode#CUTOUT} and two-sided off.
 */
public final class BuiltinShaders {

    private BuiltinShaders() {}

    public static final String LIT_ID = "es:lit";
    public static final String UNLIT_ID = "es:unlit";
    public static final String LIT_DECAL_ID = "es:lit_decal";
    /**
     * Minecraft's enchantment glint, drawn over a mesh as an overlay. Registered by
     * {@code runtime/material} rather than here, because its default texture is a resource-pack
     * texture — a kind of source {@code core} does not know.
     */
    public static final String GLINT_ID = "es:glint";

    /** The base color texture — the one every material has. */
    public static final String BASE_COLOR = "BaseColor";
    /** Multiplied into the base color, alpha included. */
    public static final String TINT = "Tint";
    /** Added on top, unlit; white while unbound, so the colour below alone is a glow. */
    public static final String EMISSION = "Emission";
    /** Multiplied into the emission texture, or the glow's colour when there is no texture. */
    public static final String EMISSION_COLOR = "EmissionColor";
    /** LabPBR 1.3 normal map ({@code _n}: RG = tangent-space normal XY, B = AO, A = height/POM). */
    public static final String NORMAL = "Normal";
    /** LabPBR 1.3 specular map ({@code _s}: R = smoothness, G = F0/metalness, B = porosity/SSS, A = emissive). */
    public static final String SPECULAR = "Specular";

    private static final RenderState ENTITY_DEFAULTS = new RenderState(BlendMode.CUTOUT, false, 0.5f);

    private static final List<MaterialParam> LIT_PARAMS = List.of(
            MaterialParam.texture(BASE_COLOR),
            MaterialParam.color(TINT, 1f, 1f, 1f, 1f),
            MaterialParam.texture(EMISSION, MaterialParam.UnboundTexture.WHITE),
            MaterialParam.color(EMISSION_COLOR, 0f, 0f, 0f, 1f),
            MaterialParam.texture(NORMAL, MaterialParam.UnboundTexture.BLACK),
            MaterialParam.texture(SPECULAR, MaterialParam.UnboundTexture.BLACK));

    public static final ShaderDescription LIT =
            Shaders.register(new ShaderDescription(LIT_ID, LIT_PARAMS, ENTITY_DEFAULTS));

    public static final ShaderDescription UNLIT = Shaders.register(new ShaderDescription(
            UNLIT_ID,
            List.of(MaterialParam.texture(BASE_COLOR), MaterialParam.color(TINT, 1f, 1f, 1f, 1f)),
            ENTITY_DEFAULTS));

    public static final ShaderDescription LIT_DECAL = Shaders.register(new ShaderDescription(
            LIT_DECAL_ID, LIT_PARAMS, ENTITY_DEFAULTS, ShaderDescription.DepthTest.EQUAL, true, TINT));

    /** Touches this class, so the built-ins are registered before the first lookup. */
    public static void bootstrap() {}
}
