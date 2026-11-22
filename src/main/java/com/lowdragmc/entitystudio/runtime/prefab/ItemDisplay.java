package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import org.jetbrains.annotations.Nullable;

/**
 * Which of an item model's own transforms an item renderer applies first: each of Minecraft's display contexts, and
 * {@link #HELD}, the one Minecraft would use for an item held in that hand (doc 67 §6.5).
 *
 * <p>The contexts keep Minecraft's own names on disk, so a renderer saved with one reads back the same.
 */
public enum ItemDisplay implements StringRepresentable {
    /**
     * As Minecraft draws an item in a body's hand: the third-person transform of the hand it is held in, the left one
     * mirrored. The hand is the slot's ({@link EntityItemSlot#armOn}); a renderer that is not reading a hand is drawn
     * as in the right. The same in first person: on a model's hand the item follows the hand, and Minecraft's own
     * first-person transforms are made for an item placed on the screen rather than in a hand.
     */
    HELD("held", null),
    /**
     * As Minecraft draws what a body wears on its head ({@code CustomHeadLayer}): a mob head as its block, a helmet not
     * at all (it is armour, which an armour material draws), anything else (a carved pumpkin, a banner) with the head
     * transform, over the head. This object is the head: its origin where the head turns, +Y up through it, +Z out of
     * the face, at the size of a Minecraft head (eight pixels across is half a block).
     */
    WORN_ON_HEAD("worn_on_head", ItemDisplayContext.HEAD),
    /** The identity: unit size, centred, facing the way the model was made; the object's transform is the rest. */
    NONE("none", ItemDisplayContext.NONE),
    THIRD_PERSON_LEFT_HAND("thirdperson_lefthand", ItemDisplayContext.THIRD_PERSON_LEFT_HAND),
    THIRD_PERSON_RIGHT_HAND("thirdperson_righthand", ItemDisplayContext.THIRD_PERSON_RIGHT_HAND),
    FIRST_PERSON_LEFT_HAND("firstperson_lefthand", ItemDisplayContext.FIRST_PERSON_LEFT_HAND),
    FIRST_PERSON_RIGHT_HAND("firstperson_righthand", ItemDisplayContext.FIRST_PERSON_RIGHT_HAND),
    HEAD("head", ItemDisplayContext.HEAD),
    GUI("gui", ItemDisplayContext.GUI),
    GROUND("ground", ItemDisplayContext.GROUND),
    FIXED("fixed", ItemDisplayContext.FIXED);

    private final String id;

    @Nullable
    private final ItemDisplayContext context;

    ItemDisplay(String id, @Nullable ItemDisplayContext context) {
        this.id = id;
        this.context = context;
    }

    @Override
    public String getSerializedName() {
        return id;
    }

    /**
     * Minecraft's context for this, drawn in {@code arm} — read only by {@link #HELD}; null is the right hand.
     */
    public ItemDisplayContext resolve(@Nullable HumanoidArm arm) {
        if (context != null) {
            return context;
        }
        return arm == HumanoidArm.LEFT
                ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND;
    }

    /** Whether Minecraft draws an item in {@code context} mirrored, as it does every left-hand one. */
    public static boolean leftHanded(ItemDisplayContext context) {
        return context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND
                || context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
    }
}
