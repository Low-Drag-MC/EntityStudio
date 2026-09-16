package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.jetbrains.annotations.Nullable;

/**
 * <b>Which of a host entity's item slots a renderer reads.</b>
 *
 * <p>Two addressing schemes in one list, because an entity has two and an author should not have to
 * know which one their entity keeps a sword in:
 *
 * <ul>
 *   <li>the seven <b>equipment</b> slots, read through {@link LivingEntity#getItemBySlot} — what a
 *       zombie's sword, a player's helmet and a horse's armour are;</li>
 *   <li>{@link #CONTAINER}, an index into whatever inventory the entity exposes as a NeoForge
 *       {@code ItemHandler} capability — a player's 41 slots, a chest minecart's 27, a horse's
 *       saddle bags, or whatever a modded entity registered.</li>
 * </ul>
 *
 * <p>⚠️⚠️ <b>The index means a different thing on every kind of entity</b>, which is the whole
 * reason the named slots are on this list rather than left to it. A player's 0 is the first hotbar
 * slot; a zombie's 0 is its main hand, because NeoForge gives every living entity a fallback handler
 * of six slots — hands then armour — when it has no inventory of its own. The same prefab on two
 * bodies therefore draws two different things, and only the named slots mean the same thing
 * everywhere.
 *
 * <p>⚠️⚠️ <b>And a client only knows the equipment of somebody else's entity.</b> Minecraft
 * replicates the six worn and held slots and nothing else, so on the machine that is drawing,
 * another player's hotbar and backpack are empty. What {@link #CONTAINER} reaches beyond those six
 * is therefore reliable for your own player and for entities whose mod replicates an inventory, and
 * empty for everybody else — a fact about Minecraft rather than about this renderer.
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

    /**
     * ⚠️ <b>What is written to disk.</b> LDLib2 keys a persisted enum off {@code getSerializedName()},
     * so renaming one of these orphans the setting in every saved prefab.
     */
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
     * What is in this slot right now — {@link ItemStack#EMPTY} when nothing is, when the host cannot
     * hold items, or when there is no host at all.
     *
     * @param containerSlot read only by {@link #CONTAINER}; out of range is empty rather than an error,
     *                      because the range depends on an entity the author may not have in hand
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
