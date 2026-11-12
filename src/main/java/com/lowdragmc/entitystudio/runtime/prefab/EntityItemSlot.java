package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which of a host entity's item slots a renderer reads</b> — the seven equipment slots
 * ({@link LivingEntity#getItemBySlot}), or {@link #CONTAINER}, an index into whatever inventory the
 * entity exposes as a NeoForge {@code ItemHandler}.
 *
 * <p>⚠️⚠️ <b>The index means a different thing on every kind of entity</b>, which is why the named
 * slots are on this list rather than left to it: a player's 0 is the first hotbar slot, a zombie's 0
 * is its main hand — NeoForge gives every living entity a six-slot fallback (hands then armour) when
 * it has no inventory of its own, so the same prefab on two bodies draws two different things.
 *
 * <p>⚠️⚠️ <b>A client only knows the equipment of somebody else's entity.</b> Minecraft replicates
 * the six worn and held slots and nothing else, so anything {@link #CONTAINER} reaches beyond those
 * is reliable for your own player and empty for everybody else. A fact about Minecraft, not about
 * this renderer.
 */
public enum EntityItemSlot implements StringRepresentable {
    MAIN_HAND("mainhand", EquipmentSlot.MAINHAND),
    OFF_HAND("offhand", EquipmentSlot.OFFHAND),
    HEAD("head", EquipmentSlot.HEAD),
    CHEST("chest", EquipmentSlot.CHEST),
    LEGS("legs", EquipmentSlot.LEGS),
    FEET("feet", EquipmentSlot.FEET),
    /** Animal armour — a horse's barding, a wolf's armour. Nothing on a humanoid. */
    BODY("body", EquipmentSlot.BODY),
    /** An index into the entity's inventory, which the renderer carries beside this. */
    CONTAINER("container", null);

    private final String id;

    @Nullable
    private final EquipmentSlot equipment;

    EntityItemSlot(String id, @Nullable EquipmentSlot equipment) {
        this.id = id;
        this.equipment = equipment;
    }

    /** ⚠️ What is written to disk — renaming one orphans the setting in every saved prefab. */
    @Override
    public String getSerializedName() {
        return id;
    }

    /** The vanilla slot this names, or null for {@link #CONTAINER}. */
    @Nullable
    public EquipmentSlot equipment() {
        return equipment;
    }

    /**
     * What is in this slot right now, or {@link ItemStack#EMPTY}.
     *
     * @param containerSlot read only by {@link #CONTAINER}. ⚠️ Out of range is empty rather than an
     *                      error — the range belongs to an entity the author may never have had in
     *                      hand, and {@code InvWrapper} indexes a list, so it really does throw
     */
    public ItemStack from(@Nullable Entity host, int containerSlot) {
        if (host == null) {
            return ItemStack.EMPTY;
        }
        if (equipment != null) {
            return host instanceof LivingEntity living ? living.getItemBySlot(equipment) : ItemStack.EMPTY;
        }
        var handler = host.getCapability(Capabilities.ItemHandler.ENTITY);
        if (handler == null || containerSlot < 0 || containerSlot >= handler.getSlots()) {
            return ItemStack.EMPTY;
        }
        return handler.getStackInSlot(containerSlot);
    }
}
