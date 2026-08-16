package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.core.material.AlphaMode;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import net.minecraft.nbt.CompoundTag;

/** NBT codec for {@link MaterialData} — the payload of an .esmat asset (03 §4). */
public final class MaterialCodec {
    private MaterialCodec() {
    }

    public static CompoundTag write(MaterialData material) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", material.name());
        tag.putString("baseColorTex", material.baseColorTex());
        tag.putIntArray("baseColor", FloatPacking.pack(material.baseColor()));
        tag.putString("emissiveTex", material.emissiveTex());
        tag.putIntArray("emissive", FloatPacking.pack(material.emissive()));
        tag.putString("alphaMode", material.alphaMode().name());
        tag.putFloat("alphaCutoff", material.alphaCutoff());
        tag.putBoolean("doubleSided", material.doubleSided());
        return tag;
    }

    public static MaterialData read(CompoundTag tag) {
        return new MaterialData(
                tag.getString("name"),
                tag.getString("baseColorTex"),
                FloatPacking.unpack(tag.getIntArray("baseColor")),
                tag.getString("emissiveTex"),
                FloatPacking.unpack(tag.getIntArray("emissive")),
                AlphaMode.valueOf(tag.getString("alphaMode")),
                tag.getFloat("alphaCutoff"),
                tag.getBoolean("doubleSided"));
    }
}
