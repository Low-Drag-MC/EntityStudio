package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.TextureSource;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import net.minecraft.nbt.CompoundTag;

/**
 * A {@link TextureSource} whose settings are its {@code @Configurable} fields — Unreal's
 * {@code UTexture} subclass with {@code UPROPERTY(EditAnywhere)} members. The material editor draws
 * the rows from the fields and the asset carries them, from one declaration — the arrangement every
 * notify and component already has.
 */
public abstract class ConfiguredTextureSource extends TextureSource implements IConfigurable, IPersistedSerializable {

    @Override
    public CompoundTag save() {
        return serializeNBT(ESRegistries.lookup());
    }

    @Override
    public void load(CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag == null ? new CompoundTag() : tag);
        }
    }
}
