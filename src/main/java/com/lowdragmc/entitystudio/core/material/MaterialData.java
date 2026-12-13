package com.lowdragmc.entitystudio.core.material;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * The {@code es:shader} kind of {@link Material}: a shader, the parameters this material sets on it, and the render state
 * it overrides — Unreal's material instance over its parent, Unity's material over its shader (design doc 26 §C, doc 48
 * §5.2).
 *
 * <p>Sparse on purpose. {@link #params} holds only what this material said; everything it did not
 * say is read from the shader's declaration at the moment of asking, so a shader whose author
 * changes a default changes every material that never overrode it — which is the propagation a
 * material instance exists to give. {@link #withParam} keeps it that way: a value equal to the
 * shader's default is agreement, not an override, and is not stored.
 *
 * <p>Parameters by name rather than fixed fields (it replaced a record of a texture name, a colour and a glTF alpha mode)
 * because a shader an author writes declares its own parameters (doc 26's P1), and a material has to hold whatever they
 * are without this class learning their names.
 *
 * <p>Pure data, {@code core}: no Minecraft, no client. The server holds prefab trees whose
 * renderers name materials and never draws them; the client turns one of these into textures and
 * uniforms ({@code client/prefab/MeshDrawing}), the editor into rows ({@code MaterialDocument}).
 *
 * @param name      the asset's own name — also the key the drawer's texture recording uses
 * @param shaderRef the shader by id; empty or unknown resolves to {@link BuiltinShaders#LIT}
 * @param params    the parameters this material overrides, by the shader's parameter name
 * @param state     the render state this material overrides
 */
public record MaterialData(String name, String shaderRef, Map<String, MaterialValue> params, RenderStateOverrides state)
        implements Material {

    /**
     * The built-in material that dresses a body in the wearer's own skin: a player's own
     * on a player, the local player's on anything else — so a remote player shows their skin, and
     * the same prefab on a mob or in the editor shows the person looking. Its name and, as a
     * built-in, its reference.
     */
    public static final String PLAYER = "es_player";

    /**
     * The built-in material that shows the World UI on the renderer's own object — a screen,
     * a page, any mesh as the interface's surface. On the unlit shader, as Unreal's widget material
     * is — so the interface is drawn at its own brightness, not lit by the world.
     */
    public static final String WORLD_UI = "es_world_ui";

    public MaterialData {
        name = name == null ? "" : name;
        shaderRef = shaderRef == null || shaderRef.isEmpty() ? BuiltinShaders.LIT_ID : shaderRef;
        params = Collections.unmodifiableMap(new LinkedHashMap<>(params == null ? Map.of() : params));
        state = state == null ? RenderStateOverrides.NONE : state;
    }

    /** {@link BuiltinShaders#LIT} with nothing overridden: an untextured, white entity material. */
    public static MaterialData defaultMaterial(String name) {
        return new MaterialData(name, BuiltinShaders.LIT_ID, Map.of(), RenderStateOverrides.NONE);
    }

    /** The {@link #PLAYER} material: lit, base color bound to the wearer's skin. */
    public static MaterialData player() {
        return defaultMaterial(PLAYER)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.PLAYER_SKIN));
    }

    /** The {@link #WORLD_UI} material: unlit, base color bound to the object's World UI. */
    public static MaterialData worldUi() {
        return new MaterialData(WORLD_UI, BuiltinShaders.UNLIT_ID, Map.of(), RenderStateOverrides.NONE)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WORLD_UI));
    }

    @Override
    public MaterialType<?> materialType() {
        return MaterialTypes.SHADER;
    }

    // ---- reading, resolved against the shader

    /** The shader this material runs on — never null, see {@link Shaders#resolve}. */
    public ShaderDescription shader() {
        return Shaders.resolve(shaderRef);
    }

    /**
     * A parameter's effective value: this material's override, else the shader's default, else
     * null for a name the shader does not declare and this material never set.
     */
    @Nullable
    public MaterialValue param(String parameter) {
        MaterialValue own = params.get(parameter);
        return own != null ? own : shader().defaultOf(parameter);
    }

    /** Whether this material says something about the parameter, rather than following the shader. */
    public boolean overrides(String parameter) {
        return params.containsKey(parameter);
    }

    /** A texture parameter's binding; {@link TextureBinding#NONE} when unset or not a texture. */
    public TextureBinding texture(String parameter) {
        MaterialValue value = param(parameter);
        return value == null || value.type() != MaterialParamType.TEXTURE ? TextureBinding.NONE : value.asTexture();
    }

    /**
     * A colour parameter as RGBA; white for a name that is not a colour, so a drawer that
     * multiplies by it draws the texture as it is rather than not at all.
     */
    public float[] color(String parameter) {
        MaterialValue value = param(parameter);
        if (value == null || value.type() != MaterialParamType.COLOR) {
            return new float[] {1f, 1f, 1f, 1f};
        }
        return value.floats();
    }

    /** A scalar parameter, or 0 when unset. */
    public float scalar(String parameter) {
        MaterialValue value = param(parameter);
        return value == null || value.type() != MaterialParamType.FLOAT ? 0f : value.asFloat();
    }

    /** The render state a draw runs with: the shader's defaults under this material's overrides. */
    public RenderState renderState() {
        return state.apply(shader().defaults());
    }

    public BlendMode blend() {
        return renderState().blend();
    }

    public boolean twoSided() {
        return renderState().twoSided();
    }

    public float cutoff() {
        return renderState().cutoff();
    }

    public boolean backThenFront() {
        return renderState().backThenFront();
    }

    // ---- the built-in parameters, by name

    public TextureBinding baseColor() {
        return texture(BuiltinShaders.BASE_COLOR);
    }

    public float[] tint() {
        return color(BuiltinShaders.TINT);
    }

    public TextureBinding emission() {
        return texture(BuiltinShaders.EMISSION);
    }

    public float[] emissionColor() {
        return color(BuiltinShaders.EMISSION_COLOR);
    }

    /** Whether the base color is the wearer's own skin — see {@link #PLAYER}. */
    public boolean usesPlayerSkin() {
        return baseColor().isSourceOf(BuiltinTextureSources.PLAYER_SKIN);
    }

    // ---- writing: every change is a new value

    public MaterialData withName(String newName) {
        return new MaterialData(newName, shaderRef, params, state);
    }

    /**
     * On another shader. The overrides are kept as they are — a parameter the new shader does not
     * declare stays recorded and inert, and comes back if the material returns to a shader that
     * has it, which is what Unreal does when an instance is re-parented.
     */
    public MaterialData withShader(String newShaderRef) {
        return new MaterialData(name, newShaderRef, params, state);
    }

    /**
     * With a parameter set, or cleared when {@code value} is null or equals the shader's default
     * — see the class comment for why agreement is not stored.
     *
     * @throws IllegalArgumentException when the shader declares the parameter with another type
     */
    public MaterialData withParam(String parameter, @Nullable MaterialValue value) {
        MaterialParam declared = shader().param(parameter);
        if (value != null && declared != null && declared.type() != value.type()) {
            throw new IllegalArgumentException("parameter '" + parameter + "' of " + shader().id() + " is "
                    + declared.type() + ", not " + value.type());
        }
        Map<String, MaterialValue> next = new LinkedHashMap<>(params);
        if (value == null || (declared != null && declared.defaultValue().equals(value))) {
            next.remove(parameter);
        } else {
            next.put(parameter, value);
        }
        return new MaterialData(name, shaderRef, next, state);
    }

    public MaterialData withBlend(@Nullable BlendMode blend) {
        return new MaterialData(name, shaderRef, params, state.withBlend(blend, shader().defaults()));
    }

    public MaterialData withTwoSided(@Nullable Boolean twoSided) {
        return new MaterialData(name, shaderRef, params, state.withTwoSided(twoSided, shader().defaults()));
    }

    public MaterialData withCutoff(@Nullable Float cutoff) {
        return new MaterialData(name, shaderRef, params, state.withCutoff(cutoff, shader().defaults()));
    }

    public MaterialData withBackThenFront(@Nullable Boolean backThenFront) {
        return new MaterialData(name, shaderRef, params, state.withBackThenFront(backThenFront, shader().defaults()));
    }

    /**
     * Whether two materials draw the same — everything but the name. What a batch may fold two
     * slots on, and what two separately loaded copies of one asset agree on.
     */
    public boolean sameLook(MaterialData other) {
        return other != null
                && shaderRef.equals(other.shaderRef)
                && params.equals(other.params)
                && state.equals(other.state);
    }
}
