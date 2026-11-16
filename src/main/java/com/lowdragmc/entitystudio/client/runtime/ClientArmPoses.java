package com.lowdragmc.entitystudio.client.runtime;

import com.lowdragmc.entitystudio.runtime.entity.ItemArmPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import org.jetbrains.annotations.Nullable;

/**
 * An item's own way of posing arms, as only a client can ask it: {@code IClientItemExtensions.getArmPose}, the call
 * {@code PlayerRenderer.getArmPose} makes before falling back to a plain hold (doc 67 §6.5). Installed as
 * {@link ItemArmPose.ClientPoses}.
 */
public final class ClientArmPoses implements ItemArmPose.ClientPoses {

    public static final ClientArmPoses INSTANCE = new ClientArmPoses();

    private ClientArmPoses() {}

    @Override
    @Nullable
    public ItemArmPose poseOf(LivingEntity body, InteractionHand hand, ItemStack held) {
        HumanoidModel.ArmPose pose = IClientItemExtensions.of(held).getArmPose(body, hand, held);
        if (pose == null) {
            return null;
        }
        return switch (pose.name()) {
            case "EMPTY" -> ItemArmPose.EMPTY;
            case "ITEM" -> ItemArmPose.ITEM;
            case "BLOCK" -> ItemArmPose.BLOCK;
            case "BOW_AND_ARROW" -> ItemArmPose.BOW_AND_ARROW;
            case "THROW_SPEAR" -> ItemArmPose.THROW_SPEAR;
            case "CROSSBOW_CHARGE" -> ItemArmPose.CROSSBOW_CHARGE;
            case "CROSSBOW_HOLD" -> ItemArmPose.CROSSBOW_HOLD;
            case "SPYGLASS" -> ItemArmPose.SPYGLASS;
            case "TOOT_HORN" -> ItemArmPose.TOOT_HORN;
            case "BRUSH" -> ItemArmPose.BRUSH;
            // a pose another mod added to Minecraft's list: what it is, nobody here can say; how many arms it takes,
            // Minecraft's own enum does
            default -> pose.isTwoHanded() ? ItemArmPose.OTHER_TWO_HANDED : ItemArmPose.OTHER;
        };
    }
}
