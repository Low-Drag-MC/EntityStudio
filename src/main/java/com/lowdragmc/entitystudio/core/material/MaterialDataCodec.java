package com.lowdragmc.entitystudio.core.material;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.mojang.logging.LogUtils;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The settings of an {@code es:shader} material — {@link MaterialData} — as NBT: its shader, the
 * parameters it overrides and the render state it overrides. The asset file's envelope (version,
 * kind, name) is {@code runtime/asset/MaterialCodec}'s.
 *
 * <pre>
 * { shader: "es:lit",
 *   params: { BaseColor: { type: "TEXTURE", value: "hf_murasama" },
 *             Overlay:   { type: "TEXTURE", source: "es:game_texture", config: { location: "..." } },
 *             Tint:      { type: "COLOR", value: [packed floats] }, ... },
 *   state:  { blend?: "TRANSLUCENT", twoSided?: true, cutoff?: 0.4, backThenFront?: true } }
 * </pre>
 */
public final class MaterialDataCodec {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MaterialDataCodec() {}

    public static CompoundTag write(MaterialData material) {
        CompoundTag tag = new CompoundTag();
        tag.putString("shader", material.shaderRef());
        CompoundTag params = new CompoundTag();
        for (Map.Entry<String, MaterialValue> entry : material.params().entrySet()) {
            params.put(entry.getKey(), writeValue(entry.getValue()));
        }
        tag.put("params", params);
        CompoundTag state = new CompoundTag();
        RenderStateOverrides overrides = material.state();
        if (overrides.blend() != null) {
            state.putString("blend", overrides.blend().name());
        }
        if (overrides.twoSided() != null) {
            state.putBoolean("twoSided", overrides.twoSided());
        }
        if (overrides.cutoff() != null) {
            state.putFloat("cutoff", overrides.cutoff());
        }
        if (overrides.backThenFront() != null) {
            state.putBoolean("backThenFront", overrides.backThenFront());
        }
        tag.put("state", state);
        return tag;
    }

    public static MaterialData read(String name, CompoundTag tag) {
        Map<String, MaterialValue> params = new LinkedHashMap<>();
        CompoundTag paramTags = tag.getCompound("params");
        for (String key : paramTags.getAllKeys()) {
            MaterialValue value = readValue(paramTags.getCompound(key));
            if (value != null) {
                params.put(key, value);
            } else {
                LOGGER.warn("material '{}': parameter '{}' has a value this version cannot read; dropped", name, key);
            }
        }
        CompoundTag state = tag.getCompound("state");
        return new MaterialData(
                name,
                tag.getString("shader"),
                params,
                new RenderStateOverrides(
                        state.contains("blend", Tag.TAG_STRING) ? blendOf(state.getString("blend")) : null,
                        state.contains("twoSided", Tag.TAG_BYTE) ? state.getBoolean("twoSided") : null,
                        state.contains("cutoff", Tag.TAG_FLOAT) ? state.getFloat("cutoff") : null,
                        state.contains("backThenFront", Tag.TAG_BYTE) ? state.getBoolean("backThenFront") : null));
    }

    public static CompoundTag writeValue(MaterialValue value) {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", value.type().name());
        switch (value.type()) {
            case TEXTURE -> writeTexture(tag, value.asTexture());
            case INT -> tag.putInt("value", value.asInt());
            case BOOL -> tag.putBoolean("value", value.asBool());
            default -> tag.putIntArray("value", FloatPacking.pack(value.floats()));
        }
        return tag;
    }

    @Nullable
    public static MaterialValue readValue(CompoundTag tag) {
        MaterialParamType type;
        try {
            type = MaterialParamType.valueOf(tag.getString("type"));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
        return switch (type) {
            case TEXTURE -> MaterialValue.texture(readTexture(tag));
            case INT -> MaterialValue.integer(tag.getInt("value"));
            case BOOL -> MaterialValue.bool(tag.getBoolean("value"));
            default -> {
                float[] floats = FloatPacking.unpack(tag.getIntArray("value"));
                yield floats.length == type.floats() ? MaterialValue.numeric(type, floats) : null;
            }
        };
    }

    /**
     * A name as {@code value}; a source as its kind's id under {@code source} and its settings under
     * {@code config} — so a source of a kind this build lacks is read back with its settings intact.
     */
    static void writeTexture(CompoundTag tag, TextureBinding binding) {
        if (binding.isSource()) {
            tag.putString("source", binding.sourceId());
            tag.put("config", binding.sourceConfig());
        } else {
            tag.putString("value", binding.ref());
        }
    }

    static TextureBinding readTexture(CompoundTag tag) {
        if (tag.contains("source", Tag.TAG_STRING)) {
            return TextureBinding.source(tag.getString("source"), tag.getCompound("config"));
        }
        return TextureBinding.named(tag.getString("value"));
    }

    @Nullable
    private static BlendMode blendOf(String name) {
        try {
            return BlendMode.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            LOGGER.warn("material: unknown blend mode '{}'; following the shader", name);
            return null;
        }
    }
}
