package com.lowdragmc.entitystudio.core.material;

import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a shader is to a material: an identity, the parameters it takes with their defaults, and
 * the render state it runs with unless the material says otherwise. Unreal's {@code UMaterial} as
 * seen from a {@code UMaterialInstance}; Unity's {@code Shader} as seen from a {@code Material}.
 *
 * <p>This is the <b>contract</b>, not the program. The GLSL — hand-written in P1, generated from a
 * graph in P2 (design doc 26 §C) — hangs off the same id on the client; nothing in {@code core}
 * needs it, and a server holding a prefab tree resolves materials without ever seeing a line of
 * shader. In P0 the two built-ins ({@link BuiltinShaders}) are described here and drawn by the
 * fixed programs the client already had.
 */
public final class ShaderDescription {

    private final String id;
    private final List<MaterialParam> params;
    private final Map<String, MaterialParam> byName;
    private final RenderState defaults;

    public ShaderDescription(String id, List<MaterialParam> params, RenderState defaults) {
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
    }

    /** Namespaced and stable — {@code "es:lit"}; what a material stores. */
    public String id() {
        return id;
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

    @Override
    public String toString() {
        return "ShaderDescription(" + id + ")";
    }
}
