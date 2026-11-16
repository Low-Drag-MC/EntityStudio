package com.lowdragmc.entitystudio.runtime.entity;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * How an arm holds what is in its hand, by Minecraft's own rules for a player's model ({@code PlayerRenderer} and
 * {@code HumanoidModel.ArmPose}, which are client-only): what a body animates its arms to so that held items look
 * held the way they do on a player (doc 67 §6.5).
 */
public enum ItemArmPose {
    /** Nothing in the hand. */
    EMPTY(false),
    /** Something held, not in use. */
    ITEM(false),
    /** A shield raised. */
    BLOCK(false),
    /** A bow drawn: both arms. */
    BOW_AND_ARROW(true),
    /** A trident drawn back to throw. */
    THROW_SPEAR(false),
    /** A crossbow being loaded: both arms. */
    CROSSBOW_CHARGE(true),
    /** A loaded crossbow held up: both arms. */
    CROSSBOW_HOLD(true),
    SPYGLASS(false),
    TOOT_HORN(false),
    BRUSH(false),
    /** Another mod's item that poses the arm its own way, with one arm. */
    OTHER(false),
    /** Another mod's item that poses the arms its own way, with both — a two-handed weapon. */
    OTHER_TWO_HANDED(true);

    private final boolean twoHanded;

    ItemArmPose(boolean twoHanded) {
        this.twoHanded = twoHanded;
    }

    /** Whether it takes both arms, so the other one only holds (or does not) what is in its own hand. */
    public boolean twoHanded() {
        return twoHanded;
    }

    /**
     * What a client knows that common code cannot ask: how an item poses arms by its own client-side extension
     * ({@code IClientItemExtensions.getArmPose}), the way another mod's two-handed weapon does. The client installs
     * one; a dedicated server has none, and every such item reads as held there.
     */
    @FunctionalInterface
    public interface ClientPoses {
        /** The item's own pose in {@code hand}, or null when it leaves the arm to Minecraft's rules. */
        @Nullable
        ItemArmPose poseOf(LivingEntity body, InteractionHand hand, ItemStack held);
    }

    @Nullable
    private static ClientPoses clientPoses;

    /** Installed once by the client; null clears it. */
    public static void install(@Nullable ClientPoses poses) {
        clientPoses = poses;
    }

    /** The installed client's answer, or null with none installed or on a server's copy of a body. */
    @Nullable
    static ItemArmPose clientPoseOf(LivingEntity body, InteractionHand hand, ItemStack held) {
        ClientPoses poses = clientPoses;
        return poses == null || !body.level().isClientSide() ? null : poses.poseOf(body, hand, held);
    }
}
