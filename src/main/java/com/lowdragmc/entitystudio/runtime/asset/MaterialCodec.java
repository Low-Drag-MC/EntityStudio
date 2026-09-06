package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialParamType;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * NBT codec for {@link MaterialData} — the payload of an {@code .es_material} asset (design doc 03
 * §4, 26 §C).
 *
 * <h2>Version 2</h2>
 * <pre>
 * { version: 2, name, shader: "es:lit",
 *   params: { BaseColor: { type: "TEXTURE", value: "hf_murasama" }, Tint: { type: "COLOR", value: [packed floats] }, ... },
 *   state:  { blend?: "TRANSLUCENT", twoSided?: true, cutoff?: 0.4 } }
 * </pre>
 * Only what the material overrides is written, which is what {@link MaterialData} holds.
 *
 * <h2>Version 1, read and never written again</h2>
 *
 * <p>The first codec wrote a flat record — {@code baseColorTex, baseColor, emissiveTex, emissive,
 * alphaMode, alphaCutoff, doubleSided} — and no version field. Every material an import wrote
 * before 2026-09-06 is one, and so is every material a user made in the editor. They read back as
 * {@link BuiltinShaders#LIT} materials with exactly the overrides the old fields amount to: a
 * texture name becomes the {@code BaseColor} binding (the {@code es:player_skin} sentinel becomes
 * the engine source of the same id), a colour other than white becomes {@code Tint}, the glTF alpha
 * mode becomes a blend override where it differs from the shader's CUTOUT default — so the
 * material draws as it did, and gains a shader.
 */
public final class MaterialCodec {

    public static final int VERSION = 2;

    private MaterialCodec() {
    }

    public static CompoundTag write(MaterialData material) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", VERSION);
        tag.putString("name", material.name());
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
        tag.put("state", state);
        return tag;
    }

    public static MaterialData read(CompoundTag tag) {
        if (!tag.contains("version", Tag.TAG_INT)) {
            return readV1(tag);
        }
        int version = tag.getInt("version");
        if (version > VERSION) {
            EntityStudio.LOGGER.warn("material '{}' was written by a newer version ({}); reading what this one knows",
                    tag.getString("name"), version);
        }
        Map<String, MaterialValue> params = new LinkedHashMap<>();
        CompoundTag paramTags = tag.getCompound("params");
        for (String key : paramTags.getAllKeys()) {
            MaterialValue value = readValue(paramTags.getCompound(key));
            if (value != null) {
                params.put(key, value);
            } else {
                EntityStudio.LOGGER.warn("material '{}': parameter '{}' has a value this version cannot read; dropped",
                        tag.getString("name"), key);
            }
        }
        CompoundTag state = tag.getCompound("state");
        return new MaterialData(tag.getString("name"), tag.getString("shader"), params,
                new RenderStateOverrides(
                        state.contains("blend", Tag.TAG_STRING) ? blendOf(state.getString("blend")) : null,
                        state.contains("twoSided", Tag.TAG_BYTE) ? state.getBoolean("twoSided") : null,
                        state.contains("cutoff", Tag.TAG_FLOAT) ? state.getFloat("cutoff") : null));
    }

    static CompoundTag writeValue(MaterialValue value) {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", value.type().name());
        switch (value.type()) {
            case TEXTURE -> tag.putString("value", value.asTexture().ref());
            case INT -> tag.putInt("value", value.asInt());
            case BOOL -> tag.putBoolean("value", value.asBool());
            default -> tag.putIntArray("value", FloatPacking.pack(value.floats()));
        }
        return tag;
    }

    @Nullable
    static MaterialValue readValue(CompoundTag tag) {
        MaterialParamType type;
        try {
            type = MaterialParamType.valueOf(tag.getString("type"));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
        return switch (type) {
            case TEXTURE -> MaterialValue.texture(TextureBinding.of(tag.getString("value")));
            case INT -> MaterialValue.integer(tag.getInt("value"));
            case BOOL -> MaterialValue.bool(tag.getBoolean("value"));
            default -> {
                float[] floats = FloatPacking.unpack(tag.getIntArray("value"));
                yield floats.length == type.floats() ? MaterialValue.numeric(type, floats) : null;
            }
        };
    }

    @Nullable
    private static BlendMode blendOf(String name) {
        try {
            return BlendMode.valueOf(name);
        } catch (IllegalArgumentException unknown) {
            EntityStudio.LOGGER.warn("material: unknown blend mode '{}'; following the shader", name);
            return null;
        }
    }

    // ---- version 1

    /** A version-1 record as a lit material with the overrides its fields amount to. */
    static MaterialData readV1(CompoundTag tag) {
        MaterialData material = MaterialData.defaultMaterial(tag.getString("name"));
        String baseColorTex = tag.getString("baseColorTex");
        if (!baseColorTex.isEmpty()) {
            material = material.withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.of(baseColorTex)));
        }
        float[] baseColor = FloatPacking.unpack(tag.getIntArray("baseColor"));
        if (baseColor.length == 4) {
            material = material.withParam(BuiltinShaders.TINT, MaterialValue.color(baseColor));
        }
        String emissiveTex = tag.getString("emissiveTex");
        if (!emissiveTex.isEmpty()) {
            material = material.withParam(BuiltinShaders.EMISSION, MaterialValue.texture(TextureBinding.of(emissiveTex)));
        }
        float[] emissive = FloatPacking.unpack(tag.getIntArray("emissive"));
        if (emissive.length == 3) {
            material = material.withParam(BuiltinShaders.EMISSION_COLOR,
                    MaterialValue.color(emissive[0], emissive[1], emissive[2], 1f));
        }
        material = material.withBlend(switch (tag.getString("alphaMode")) {
            case "BLEND" -> BlendMode.TRANSLUCENT;
            case "MASK" -> BlendMode.CUTOUT;
            case "OPAQUE" -> BlendMode.OPAQUE;
            default -> null;
        });
        if (tag.contains("alphaCutoff", Tag.TAG_FLOAT)) {
            material = material.withCutoff(tag.getFloat("alphaCutoff"));
        }
        if (tag.contains("doubleSided", Tag.TAG_BYTE)) {
            material = material.withTwoSided(tag.getBoolean("doubleSided"));
        }
        return material;
    }
}
