package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;

/**
 * A source of a kind this build has not registered — an add-on that is not installed. It keeps the
 * settings it was read with and writes them back unchanged, so opening and saving a material does not
 * strip a binding another installation understands; the client draws it white and says so once.
 */
public final class UnknownTextureSource extends TextureSource {

    private final TextureSourceType<UnknownTextureSource> type;
    private CompoundTag data = new CompoundTag();

    public UnknownTextureSource(String typeId) {
        this.type = TextureSourceType.unknown(typeId);
    }

    @Override
    public TextureSourceType<?> type() {
        return type;
    }

    @Override
    public CompoundTag save() {
        return data.copy();
    }

    @Override
    public void load(CompoundTag tag) {
        data = tag == null ? new CompoundTag() : tag.copy();
    }
}
