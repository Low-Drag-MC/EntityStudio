package com.lowdragmc.entitystudio.client.render;

import com.lowdragmc.entitystudio.client.material.ResolvedTexture;
import com.lowdragmc.entitystudio.client.render.iris.GraphSurface;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParam;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.kilagraph.rendertype.compiler.KGSamplerGl;
import com.lowdragmc.kilagraph.rendertype.runtime.SurfaceValues;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;

/**
 * What a pass hands its graph's surface in a shader pack's programs: the material's values where it has them, the
 * graph's own for the rest. The same values {@link DrawMaterial#upload} gives our programs, worked out once a pass
 * rather than set one by one every draw.
 */
final class SurfaceMaterialValues implements SurfaceValues {

    private final SurfaceValues defaults;
    private final Map<String, float[]> values = new HashMap<>();
    private final Map<String, ResolvedTexture> textures = new HashMap<>();

    /**
     * @param textureParams the shader's texture parameters, each with what it resolved to at the same place in {@code
     *                      resolved}
     * @param valueParams   its other parameters
     */
    SurfaceMaterialValues(
            GraphSurface surface,
            MaterialData material,
            MaterialParam[] textureParams,
            ResolvedTexture[] resolved,
            MaterialParam[] valueParams) {
        this.defaults = surface.defaults();
        for (int i = 0; i < textureParams.length; i++) {
            String sampler = surface.samplerOf(textureParams[i].name());
            if (sampler != null) {
                textures.put(sampler, resolved[i]);
            }
        }
        for (MaterialParam param : valueParams) {
            String uniform = surface.uniformOf(param.name());
            MaterialValue value = uniform == null ? null : material.param(param.name());
            if (value != null) {
                values.put(uniform, components(param, DrawMaterial.asDeclared(param, value)));
            }
        }
    }

    private static float[] components(MaterialParam param, MaterialValue value) {
        return switch (param.type()) {
            case INT -> new float[] {value.asInt()};
            case BOOL -> new float[] {value.asBool() ? 1f : 0f};
            default -> {
                float[] components = new float[param.type().floats()];
                for (int i = 0; i < components.length; i++) {
                    components[i] = value.component(i);
                }
                yield components;
            }
        };
    }

    @Override
    public float[] value(String uniform) {
        float[] own = values.get(uniform);
        return own != null ? own : defaults.value(uniform);
    }

    @Override
    public int texture(String sampler) {
        ResolvedTexture own = textures.get(sampler);
        return own == null
                ? defaults.texture(sampler)
                : own.prepare(Minecraft.getInstance().getTextureManager()).getId();
    }

    @Override
    public KGSamplerGl.GlSampler sampling(String sampler) {
        // the graph's say, as for our programs: a texture a material puts there is filtered and wrapped as its own was
        return defaults.sampling(sampler);
    }
}
