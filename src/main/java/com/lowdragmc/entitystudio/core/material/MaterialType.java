package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;

import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * A kind of {@link Material}: its id, how its settings are written and read, and its display name.
 * Registered with {@link MaterialTypes}; what it draws is said on the client
 * ({@code client/material/MaterialPassProviders}).
 *
 * @param <M> the material class
 */
public final class MaterialType<M extends Material> {

    private final String id;
    private final Class<M> materialClass;
    private final BiFunction<String, CompoundTag, M> read;
    private final Function<M, CompoundTag> write;

    private MaterialType(String id, Class<M> materialClass, BiFunction<String, CompoundTag, M> read,
                         Function<M, CompoundTag> write) {
        this.id = id;
        this.materialClass = materialClass;
        this.read = read;
        this.write = write;
    }

    /**
     * @param read  a material from its name and the settings {@code write} produced
     * @param write the settings, without the name — the asset file carries the name beside them
     */
    public static <M extends Material> MaterialType<M> of(String id, Class<M> materialClass,
                                                          BiFunction<String, CompoundTag, M> read,
                                                          Function<M, CompoundTag> write) {
        return new MaterialType<>(id, materialClass, read, write);
    }

    /** The registry id, {@code namespace:path} — {@code es:equipped_armor}. Also what the asset file stores. */
    public String id() {
        return id;
    }

    public Class<M> materialClass() {
        return materialClass;
    }

    public M read(String name, CompoundTag settings) {
        return read.apply(name, settings);
    }

    /** The material's settings. ⚠️ Only for a material of this kind — {@link MaterialTypes#write} checks. */
    public CompoundTag write(M material) {
        return write.apply(material);
    }

    /** The lang key of the kind's display name: {@code es.material_type.<namespace>.<path>}. */
    public String langKey() {
        return "es.material_type." + id.replace(':', '.');
    }

    @Override
    public String toString() {
        return id;
    }
}
