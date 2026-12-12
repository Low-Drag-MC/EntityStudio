package com.lowdragmc.entitystudio.core.material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * What a shader is to a material: an identity, the parameters it takes with their defaults, the
 * render state it runs with unless the material says otherwise, and the part of the pipeline only it
 * may decide. Unreal's {@code UMaterial} as seen from a {@code UMaterialInstance}; Unity's
 * {@code Shader} as seen from a {@code Material}.
 *
 * <p>This is the contract, not the program. The GLSL hangs off the same id on the client
 * ({@code client/material/ShaderPrograms}); nothing in {@code core} needs it, and a server holding a
 * prefab tree resolves materials without ever seeing a line of shader. Registered with
 * {@link Shaders} — the built-ins ({@link BuiltinShaders}) and an add-on's alike.
 *
 * <p>Two kinds of state, on purpose (design doc 26 §C.6 ruling ④, doc 48 §5.3). Blend,
 * two-sidedness and the cutoff are {@link #defaults()}: a material may override them, as Unreal's
 * {@code FMaterialInstanceBasePropertyOverrides} lets an instance. The depth test and depth write
 * belong to the shader alone — a material that could turn off depth testing would be a material that
 * draws a character through a wall — and so does which parameter is the per-draw tint. The one thing
 * a blend mode takes with it: a material that turns blending on over a shader that does not blend
 * writes no depth, whatever {@link #depthWrite()} says, save under a shader pack
 * ({@code DrawMaterial.depthWrite}).
 */
public final class ShaderDescription {

    private final String id;
    private final List<MaterialParam> params;
    private final Map<String, MaterialParam> byName;
    private final RenderState defaults;
    private final DepthTest depthTest;
    private final boolean depthWrite;

    @Nullable
    private final String tintParam;

    private final int customPrimitiveDataTexels;

    /**
     * A shader with the entity pass's depth state — less-or-equal, written — whose tint is {@code Tint} if it declares
     * one.
     */
    public ShaderDescription(String id, List<MaterialParam> params, RenderState defaults) {
        this(id, params, defaults, DepthTest.LEQUAL, true, BuiltinShaders.TINT);
    }

    /**
     * @param tintParam the COLOR parameter that is the per-draw colour — multiplied into the vertex
     *                  colour and carried per instance in a batch, so a crowd tinted one by one is still
     *                  one draw; null, or a name it does not declare as a colour, for none. One read from custom
     *                  primitive data is no tint: it is the object's, as any parameter read from there
     */
    public ShaderDescription(
            String id,
            List<MaterialParam> params,
            RenderState defaults,
            DepthTest depthTest,
            boolean depthWrite,
            @Nullable String tintParam) {
        this.id = id;
        this.params = List.copyOf(params);
        Map<String, MaterialParam> map = new LinkedHashMap<>();
        for (MaterialParam param : this.params) {
            if (map.put(param.name(), param) != null) {
                throw new IllegalArgumentException("shader '" + id + "' declares '" + param.name() + "' twice");
            }
        }
        this.byName = Map.copyOf(map);
        this.defaults = defaults;
        this.depthTest = depthTest == null ? DepthTest.LEQUAL : depthTest;
        this.depthWrite = depthWrite;
        MaterialParam tint = tintParam == null ? null : map.get(tintParam);
        this.tintParam = tint != null && tint.type() == MaterialParamType.COLOR && !tint.usesCustomPrimitiveData()
                ? tintParam
                : null;
        int floats = 0;
        for (MaterialParam param : this.params) {
            if (param.usesCustomPrimitiveData()) {
                floats = Math.max(
                        floats, param.primitiveDataIndex() + param.type().floats());
            }
        }
        this.customPrimitiveDataTexels = (Math.min(floats, MaterialParam.CUSTOM_PRIMITIVE_DATA_FLOATS) + 3) / 4;
    }

    /**
     * How many four-float texels of the drawn object's custom primitive data its program reads: enough to hold the
     * last float any parameter reads from there, so 0 for a shader with no such parameter. Each instance of a batch
     * drawn with it carries that many more, read by its own.
     */
    public int customPrimitiveDataTexels() {
        return customPrimitiveDataTexels;
    }

    /** Namespaced and stable — {@code "es:lit"}; what a material stores. */
    public String id() {
        return id;
    }

    /** The lang key of the shader's display name: {@code es.shader.<namespace>.<path>}. */
    public String langKey() {
        return "es.shader." + id.replace(':', '.');
    }

    /** In declaration order, which is the order an editor shows them. */
    public List<MaterialParam> params() {
        return params;
    }

    @Nullable
    public MaterialParam param(String name) {
        return byName.get(name);
    }

    public boolean declares(String name) {
        return byName.containsKey(name);
    }

    /** The default of a declared parameter, or null for a name this shader does not know. */
    @Nullable
    public MaterialValue defaultOf(String name) {
        MaterialParam param = byName.get(name);
        return param == null ? null : param.defaultValue();
    }

    public RenderState defaults() {
        return defaults;
    }

    public DepthTest depthTest() {
        return depthTest;
    }

    /**
     * Whether a draw writes depth. Off for a pass that only adds light on top — a glint. A material that turns
     * blending on over a shader that does not blend writes none even so, save under a shader pack: see the class
     * comment.
     */
    public boolean depthWrite() {
        return depthWrite;
    }

    /** The parameter that is the per-draw colour, or null — see the constructor. */
    @Nullable
    public String tintParam() {
        return tintParam;
    }

    @Override
    public String toString() {
        return "ShaderDescription(" + id + ")";
    }

    /** Which fragments survive the depth comparison. */
    public enum DepthTest {
        /** Nearer or at the same depth — every entity pass, and Unreal's translucent pass. */
        LEQUAL,
        /** Exactly at the depth already there — a decal on geometry drawn first. */
        EQUAL,
        /** Always — never for the world; offered because a shader is the place that may say it. */
        ALWAYS
    }
}
