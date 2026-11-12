package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for a {@link Material} — the payload of an {@code .es_material} asset (design doc 03 §4,
 * 26 §C, 48 §5.2): an envelope naming the kind, and the kind's own settings inside.
 *
 * <pre>
 * { version: 3, type: "es:shader", name, settings: { shader, params, state } }   — see MaterialDataCodec
 * { version: 3, type: "es:equipped_armor", name, settings: { slot: "CHEST", ... } }
 * </pre>
 * A kind this build has not registered reads back as an {@code UnknownMaterial} that keeps its
 * settings, so saving does not strip what another installation understands.
 *
 * <p>⚠️ Only this format is read. An older file — the flat version-1 record, or version 2's shader
 * settings with no kind — reads as a default material of its name and is regenerated, not migrated:
 * the mod is unreleased, and an import's cache re-parses on its own ({@code SourceCache.LAYOUT}).
 */
public final class MaterialCodec {

    public static final int VERSION = 3;

    private MaterialCodec() {}

    public static CompoundTag write(Material material) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", VERSION);
        tag.putString("type", material.materialType().id());
        tag.putString("name", material.name());
        tag.put("settings", MaterialTypes.write(material));
        return tag;
    }

    public static Material read(CompoundTag tag) {
        String name = tag.getString("name");
        int version = tag.getInt("version");
        if (version < VERSION || !tag.contains("type", Tag.TAG_STRING)) {
            EntityStudio.LOGGER.warn(
                    "material '{}' is in an old format (version {}); it reads as a default "
                            + "material until it is regenerated",
                    name,
                    version);
            return MaterialData.defaultMaterial(name);
        }
        if (version > VERSION) {
            EntityStudio.LOGGER.warn(
                    "material '{}' was written by a newer version ({}); reading what this one knows", name, version);
        }
        return MaterialTypes.read(tag.getString("type"), name, tag.getCompound("settings"));
    }
}
