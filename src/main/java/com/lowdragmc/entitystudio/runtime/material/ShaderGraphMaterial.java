package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.MaterialDataCodec;
import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.ShaderDescription;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetKinds;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssetRef;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A material driven by an EntityStudio {@code ESShaderGraph} ({@code .es_shader_graph}, design doc 75).
 *
 * <p>Client-free data: stores the graph asset reference ({@link #graphRef}), optional render-state overrides
 * ({@link #blend}, {@link #twoSided}, {@link #depthTest}, {@link #depthWrite} — {@code null} means "follow the
 * shader graph's own settings"), {@link #cutoff}, {@link #castShadow}, and sparse overrides for the graph's exposed
 * variables ({@link #overrides}, including ES {@code TextureBinding}s).
 */
public final class ShaderGraphMaterial extends ConfiguredMaterial {

    public static final MaterialType<ShaderGraphMaterial> TYPE =
            MaterialTypes.register(type("es:shader_graph", ShaderGraphMaterial.class, ShaderGraphMaterial::new));

    private static final String BLEND_KEY = "blend";
    private static final String TWO_SIDED_KEY = "twoSided";
    private static final String DEPTH_TEST_KEY = "depthTest";
    private static final String DEPTH_WRITE_KEY = "depthWrite";
    private static final String OVERRIDES_KEY = "overrides";

    @Configurable(name = "es.material.shader_graph.graph", tips = "es.material.shader_graph.graph.tip")
    @ESAssetRef(ESAssetKinds.SHADER_GRAPH_ID)
    private String graphRef = "";

    /** Optional render-state overrides; {@code null} inherits the referenced shader graph's settings. */
    @Nullable
    private BlendMode blend;

    @Nullable
    private Boolean twoSided;

    @Nullable
    private ShaderDescription.DepthTest depthTest;

    @Nullable
    private Boolean depthWrite;

    @Configurable(name = "es.material.cutoff", tips = "es.material.cutoff.tip")
    @ConfigNumber(
            range = {0f, 1f},
            wheel = 0.05f)
    private float cutoff = 0.1f;

    @Configurable(name = "es.material.cast_shadow", tips = "es.material.cast_shadow.tip")
    private boolean castShadow = true;

    /** Exposed-variable overrides by variable display name (sparse). */
    private final Map<String, MaterialValue> overrides = new LinkedHashMap<>();

    public ShaderGraphMaterial() {}

    public ShaderGraphMaterial(String graphRef) {
        this.graphRef = graphRef == null ? "" : graphRef;
    }

    @Override
    public MaterialType<?> materialType() {
        return TYPE;
    }

    public String graphRef() {
        return graphRef;
    }

    public ShaderGraphMaterial setGraphRef(String graphRef) {
        this.graphRef = graphRef == null ? "" : graphRef;
        return this;
    }

    @Nullable
    public BlendMode blend() {
        return blend;
    }

    public ShaderGraphMaterial setBlend(@Nullable BlendMode blend) {
        this.blend = blend;
        return this;
    }

    @Nullable
    public Boolean twoSided() {
        return twoSided;
    }

    public ShaderGraphMaterial setTwoSided(@Nullable Boolean twoSided) {
        this.twoSided = twoSided;
        return this;
    }

    @Nullable
    public ShaderDescription.DepthTest depthTest() {
        return depthTest;
    }

    public ShaderGraphMaterial setDepthTest(@Nullable ShaderDescription.DepthTest depthTest) {
        this.depthTest = depthTest;
        return this;
    }

    @Nullable
    public Boolean depthWrite() {
        return depthWrite;
    }

    public ShaderGraphMaterial setDepthWrite(@Nullable Boolean depthWrite) {
        this.depthWrite = depthWrite;
        return this;
    }

    public float cutoff() {
        return cutoff;
    }

    public ShaderGraphMaterial setCutoff(float cutoff) {
        this.cutoff = cutoff;
        return this;
    }

    public boolean castShadow() {
        return castShadow;
    }

    public ShaderGraphMaterial setCastShadow(boolean castShadow) {
        this.castShadow = castShadow;
        return this;
    }

    public Map<String, MaterialValue> overrides() {
        return Collections.unmodifiableMap(overrides);
    }

    public ShaderGraphMaterial setOverride(String variableName, @Nullable MaterialValue value) {
        if (value == null) {
            overrides.remove(variableName);
        } else {
            overrides.put(variableName, value);
        }
        return this;
    }

    @Override
    public CompoundTag save() {
        CompoundTag tag = super.save();
        if (blend != null) {
            tag.putString(BLEND_KEY, blend.name());
        }
        if (twoSided != null) {
            tag.putBoolean(TWO_SIDED_KEY, twoSided);
        }
        if (depthTest != null) {
            tag.putString(DEPTH_TEST_KEY, depthTest.name());
        }
        if (depthWrite != null) {
            tag.putBoolean(DEPTH_WRITE_KEY, depthWrite);
        }
        if (!overrides.isEmpty()) {
            CompoundTag map = new CompoundTag();
            for (Map.Entry<String, MaterialValue> entry : overrides.entrySet()) {
                map.put(entry.getKey(), MaterialDataCodec.writeValue(entry.getValue()));
            }
            tag.put(OVERRIDES_KEY, map);
        }
        return tag;
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        blend = null;
        twoSided = null;
        depthTest = null;
        depthWrite = null;
        overrides.clear();
        if (tag == null) {
            return;
        }
        if (tag.contains(BLEND_KEY)) {
            try {
                blend = BlendMode.valueOf(tag.getString(BLEND_KEY));
            } catch (IllegalArgumentException ignored) {
                blend = null;
            }
        }
        if (tag.contains(TWO_SIDED_KEY)) {
            twoSided = tag.getBoolean(TWO_SIDED_KEY);
        }
        if (tag.contains(DEPTH_TEST_KEY)) {
            try {
                depthTest = ShaderDescription.DepthTest.valueOf(tag.getString(DEPTH_TEST_KEY));
            } catch (IllegalArgumentException ignored) {
                depthTest = null;
            }
        }
        if (tag.contains(DEPTH_WRITE_KEY)) {
            depthWrite = tag.getBoolean(DEPTH_WRITE_KEY);
        }
        if (tag.contains(OVERRIDES_KEY)) {
            CompoundTag map = tag.getCompound(OVERRIDES_KEY);
            for (String key : map.getAllKeys()) {
                MaterialValue value = MaterialDataCodec.readValue(map.getCompound(key));
                if (value != null) {
                    overrides.put(key, value);
                }
            }
        }
    }
}
