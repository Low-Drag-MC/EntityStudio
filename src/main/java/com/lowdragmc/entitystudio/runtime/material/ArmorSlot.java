package com.lowdragmc.entitystudio.runtime.material;

import net.minecraft.world.entity.EquipmentSlot;

/** The four slots vanilla draws armor in — what an {@link EquippedArmorMaterial} reads. */
public enum ArmorSlot {
    HEAD(EquipmentSlot.HEAD),
    CHEST(EquipmentSlot.CHEST),
    LEGS(EquipmentSlot.LEGS),
    FEET(EquipmentSlot.FEET);

    private final EquipmentSlot equipment;

    ArmorSlot(EquipmentSlot equipment) {
        this.equipment = equipment;
    }

    public EquipmentSlot equipment() {
        return equipment;
    }

    /** Vanilla draws the leggings, and only them, with the inner model and its {@code _layer_2} texture. */
    public boolean innerModel() {
        return this == LEGS;
    }
}
