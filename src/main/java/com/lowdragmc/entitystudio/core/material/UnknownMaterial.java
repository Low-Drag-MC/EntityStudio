package com.lowdragmc.entitystudio.core.material;

import net.minecraft.nbt.CompoundTag;

/**
 * A material of a kind this build has not registered — an add-on that is not installed. It keeps its
 * settings and writes them back unchanged; the client draws its slot as unassigned.
 */
public final class UnknownMaterial implements Material {

    private final String name;
    private final String typeId;
    private final CompoundTag settings;
    private final MaterialType<UnknownMaterial> type;

    public UnknownMaterial(String name, String typeId, CompoundTag settings) {
        this.name = name;
        this.typeId = typeId;
        this.settings = settings == null ? new CompoundTag() : settings.copy();
        this.type = MaterialType.of(
                typeId,
                UnknownMaterial.class,
                (n, s) -> new UnknownMaterial(n, typeId, s),
                material -> material.settings.copy());
    }

    @Override
    public String name() {
        return name;
    }

    /** The kind the asset named. */
    public String typeId() {
        return typeId;
    }

    @Override
    public MaterialType<?> materialType() {
        return type;
    }

    @Override
    public Material withName(String newName) {
        return new UnknownMaterial(newName, typeId, settings);
    }

    @Override
    public String toString() {
        return "UnknownMaterial(" + name + ", " + typeId + ")";
    }
}
