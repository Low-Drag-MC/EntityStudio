package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.jetbrains.annotations.Nullable;

/**
 * Which of a host entity's item slots a renderer reads: the seven equipment slots
 * ({@link LivingEntity#getItemBySlot}), the two hands by arm ({@link #RIGHT_HAND}, {@link #LEFT_HAND}: main or off
 * hand as the body is handed), or {@link #CONTAINER}, an index into whatever inventory the entity exposes as a
 * NeoForge {@code ItemHandler}.
 *
 * <p>The index means a different thing on every kind of entity, which is why the named slots are on this list: a
 * player's 0 is the first hotbar slot, a zombie's its main hand (NeoForge gives every living entity without an
 * inventory a six-slot fallback, hands then armour), so one prefab on two bodies draws two different things.
 *
 * <p>A client only knows the equipment of somebody else's entity: Minecraft replicates the six worn and held slots
 * and nothing else, so anything {@link #CONTAINER} reaches beyond those is reliable for your own player and empty for
 * everybody else.
 */
public enum EntityItemSlot implements StringRepresentable {
    MAIN_HAND("mainhand", EquipmentSlot.MAINHAND, null),
    OFF_HAND("offhand", EquipmentSlot.OFFHAND, null),
    /**
     * Whatever is in the right hand: the main hand of a right-handed body, the off hand of a left-handed one. What a
     * renderer on a model's right hand wants, as Minecraft draws a left-handed player's main item in the left hand
     * ({@code ItemInHandLayer}).
     */
    RIGHT_HAND("righthand", null, HumanoidArm.RIGHT),
    /** Whatever is in the left hand — the {@link #RIGHT_HAND}'s other half. */
    LEFT_HAND("lefthand", null, HumanoidArm.LEFT),
    HEAD("head", EquipmentSlot.HEAD, null),
    CHEST("chest", EquipmentSlot.CHEST, null),
    LEGS("legs", EquipmentSlot.LEGS, null),
    FEET("feet", EquipmentSlot.FEET, null),
    /** Animal armour — a horse's barding, a wolf's armour. Nothing on a humanoid. */
    BODY("body", EquipmentSlot.BODY, null),
    /** An index into the entity's inventory, which the renderer carries beside this. */
    CONTAINER("container", null, null);

    private final String id;

    @Nullable
    private final EquipmentSlot equipment;

    @Nullable
    private final HumanoidArm arm;

    EntityItemSlot(String id, @Nullable EquipmentSlot equipment, @Nullable HumanoidArm arm) {
        this.id = id;
        this.equipment = equipment;
        this.arm = arm;
    }

    /**
     * Which hand an item read from here is held in, for this body: the main hand on its main arm, the off hand on the
     * other, the two hands by arm; null for a slot that is not a hand.
     */
    @Nullable
    public HumanoidArm armOn(@Nullable Entity host) {
        if (arm != null) {
            return arm;
        }
        HumanoidArm main = host instanceof LivingEntity living ? living.getMainArm() : HumanoidArm.RIGHT;
        return switch (this) {
            case MAIN_HAND -> main;
            case OFF_HAND -> main.getOpposite();
            default -> null;
        };
    }

    /** What is written to disk: renaming one orphans the setting in every saved prefab. */
    @Override
    public String getSerializedName() {
        return id;
    }

    /**
     * The vanilla slot this names, or null for {@link #CONTAINER} and the two hands by arm, which are one slot or the
     * other by the body's handedness.
     */
    @Nullable
    public EquipmentSlot equipment() {
        return equipment;
    }

    /**
     * What is in this slot right now, or {@link ItemStack#EMPTY}.
     *
     * @param containerSlot read only by {@link #CONTAINER}. Out of range is empty rather than an error: the range
     *                      belongs to an entity the author may never have seen, and {@code InvWrapper} indexes a list,
     *                      so it would throw
     */
    public ItemStack from(@Nullable Entity host, int containerSlot) {
        if (host == null) {
            return ItemStack.EMPTY;
        }
        if (arm != null) {
            return host instanceof LivingEntity living
                    ? living.getItemBySlot(living.getMainArm() == arm ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND)
                    : ItemStack.EMPTY;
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
