package com.lowdragmc.entitystudio.runtime.material;

import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.material.MaterialType;
import com.lowdragmc.entitystudio.runtime.prefab.ESRegistries;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.syncdata.IPersistedSerializable;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;

/**
 * A kind of {@link Material} whose settings are its {@code @Configurable} fields — the material
 * editor draws the rows from them and the asset file carries them, from one declaration (design doc 48
 * §5.2). What such a material draws is said on the client ({@code MaterialPassProviders}).
 *
 * <p><b>A value once loaded.</b> A material in the library is shared by every slot that references it;
 * the editor edits a {@link #copy()} and saving puts a new one in its place.
 */
public abstract class ConfiguredMaterial implements Material, IConfigurable, IPersistedSerializable {

    private String name = "";

    /** The kind for a configured material class: its settings are its persisted fields. */
    public static <M extends ConfiguredMaterial> MaterialType<M> type(
            String id, Class<M> materialClass, Supplier<M> factory) {
        return MaterialType.of(
                id,
                materialClass,
                (name, settings) -> {
                    M material = factory.get();
                    material.load(settings);
                    ((ConfiguredMaterial) material).name = name == null ? "" : name;
                    return material;
                },
                ConfiguredMaterial::save);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public Material withName(String newName) {
        ConfiguredMaterial copy = copy();
        copy.name = newName == null ? "" : newName;
        return copy;
    }

    /** An independent material with the same name and settings. */
    @SuppressWarnings("unchecked")
    public ConfiguredMaterial copy() {
        return ((MaterialType<ConfiguredMaterial>) materialType()).read(name, save());
    }

    public CompoundTag save() {
        return serializeNBT(ESRegistries.lookup());
    }

    public void load(CompoundTag tag) {
        try (var ignored = InspectorRefresh.whileLoading()) {
            deserializeNBT(ESRegistries.lookup(), tag == null ? new CompoundTag() : tag);
        }
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "(" + name + ")";
    }
}
