package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialDataCodec;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for a {@link Material} — the payload of an {@code .es_material} asset (design doc 03 §4,
 * 26 §C, 48 §5.2): an envelope naming the kind, and the kind's own settings inside.
 *
 * <h2>Version 3</h2>
 * <pre>
 * { version: 3, type: "es:shader", name, settings: { shader, params, state } }   — see MaterialDataCodec
 * { version: 3, type: "es:equipped_armor", name, settings: { slot: "chest", ... } }
 * </pre>
 * A kind this build has not registered reads back as an {@code UnknownMaterial} that keeps its
 * settings, so saving does not strip what another installation understands.
 *
 * <p>Version 2 was the {@code es:shader} settings inline, with no kind — read as exactly that.
 *
 * <h2>Version 1, read and never written again</h2>
 *
 * <p>The first codec wrote a flat record — {@code baseColorTex, baseColor, emissiveTex, emissive,
 * alphaMode, alphaCutoff, doubleSided} — and no version field. They read back as
 * {@link BuiltinShaders#LIT} materials with exactly the overrides the old fields amount to: a
 * texture name becomes the {@code BaseColor} binding (the {@code es:player_skin} sentinel becomes the
 * player-skin source), a colour other than white becomes {@code Tint}, the glTF alpha mode becomes a
 * blend override where it differs from the shader's CUTOUT default — so the material draws as it did.
 */
public final class MaterialCodec {

    public static final int VERSION = 3;

    private MaterialCodec() {
    }

    public static CompoundTag write(Material material) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", VERSION);
        tag.putString("type", material.materialType().id());
        tag.putString("name", material.name());
        tag.put("settings", MaterialTypes.write(material));
        return tag;
    }

    public static Material read(CompoundTag tag) {
        if (!tag.contains("version", Tag.TAG_INT)) {
            return readV1(tag);
        }
        int version = tag.getInt("version");
        if (version > VERSION) {
            EntityStudio.LOGGER.warn("material '{}' was written by a newer version ({}); reading what this one knows",
                    tag.getString("name"), version);
        }
        String name = tag.getString("name");
        if (!tag.contains("type", Tag.TAG_STRING)) {
            return MaterialDataCodec.read(name, tag);
        }
        return MaterialTypes.read(tag.getString("type"), name, tag.getCompound("settings"));
    }

    /**
     * A material that has to be a shader material — an import's, a test's. Any other kind reads as
     * the default lit material of the same name.
     */
    public static MaterialData readData(CompoundTag tag) {
        return read(tag) instanceof MaterialData data ? data : MaterialData.defaultMaterial(tag.getString("name"));
    }

    // ---- version 1

    /** A version-1 record as a lit material with the overrides its fields amount to. */
    static MaterialData readV1(CompoundTag tag) {
        MaterialData material = MaterialData.defaultMaterial(tag.getString("name"));
        String baseColorTex = tag.getString("baseColorTex");
        if (!baseColorTex.isEmpty()) {
            material = material.withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(
                    "es:player_skin".equals(baseColorTex) ? TextureBinding.PLAYER_SKIN : TextureBinding.named(baseColorTex)));
        }
        float[] baseColor = FloatPacking.unpack(tag.getIntArray("baseColor"));
        if (baseColor.length == 4) {
            material = material.withParam(BuiltinShaders.TINT, MaterialValue.color(baseColor));
        }
        String emissiveTex = tag.getString("emissiveTex");
        if (!emissiveTex.isEmpty()) {
            material = material.withParam(BuiltinShaders.EMISSION, MaterialValue.texture(TextureBinding.named(emissiveTex)));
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
